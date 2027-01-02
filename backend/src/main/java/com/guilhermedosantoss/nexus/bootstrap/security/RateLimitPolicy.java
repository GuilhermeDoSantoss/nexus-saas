package com.guilhermedosantoss.nexus.bootstrap.security;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.function.LongSupplier;
import java.util.stream.Stream;
import org.springframework.http.HttpMethod;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;

/**
 * Decide contra quais limites uma requisição é contada (SEC-02, ADR-019).
 *
 * <p>Quem decide a chave é quem o chamador é, e nunca algo que ele só afirma:
 *
 * <ul>
 *   <li>um service principal (token de integração validado): o emissor e o subject dele;
 *   <li>uma pessoa (sessão do navegador com login): o emissor e o subject do ID token guardado na
 *       sessão ao entrar;
 *   <li>qualquer outro: o endereço que o container de servlets informa, que é o da conexão TCP.
 *       Nenhum cabeçalho de encaminhamento é lido aqui: confiar em {@code X-Forwarded-For} sem um
 *       proxy conhecido na frente deixaria cada cliente escolher a própria chave. Uma instalação
 *       atrás de um proxy reverso liga o suporte do container a esses cabeçalhos, com o endereço do
 *       proxy como confiável (docs/security/RATE_LIMITING.md).
 * </ul>
 *
 * <p>Os fluxos sensíveis (início de entrada, criação de organização, criação e aceite de convite,
 * contratação de um plano e autenticação de um cartão) são contados primeiro, para uma requisição
 * recusada pelo limite mais estrito não gastar também o limite geral do chamador.
 */
final class RateLimitPolicy {

  /** Momento em que as contagens são decididas; veja {@link RateLimitSettings}. */
  enum Stage {
    BEFORE_AUTHENTICATION,
    AFTER_AUTHENTICATION
  }

  /** Um limite a contar e a chave em que se conta. */
  record Charge(RateLimiter limiter, String key) {}

  // Início de uma entrada pelo navegador. Cada um guarda um pedido de autorização numa sessão nova
  // do servidor: é aqui que um cliente anônimo poderia fazer a aplicação ocupar memória.
  private static final RequestMatcher SIGN_IN_START = route(null, "/oauth2/authorization/**");
  private static final RequestMatcher ORGANIZATION_CREATION =
      route(HttpMethod.POST, "/app/api/v1/organizations");
  private static final RequestMatcher INVITATION_CREATION =
      route(HttpMethod.POST, "/app/api/v1/organizations/*/invitations");
  private static final RequestMatcher INVITATION_ACCEPTANCE =
      route(HttpMethod.POST, "/app/api/v1/invitations/accept");
  private static final RequestMatcher PAYMENT_CREATION =
      route(HttpMethod.POST, "/app/api/v1/organizations/*/payments");
  private static final RequestMatcher CARD_AUTHENTICATION =
      route(HttpMethod.POST, "/app/api/v1/organizations/*/card-authentications");

  private static final String REFUSALS_METER = "nexus.rate.limit.refused";

  private final boolean enabled;
  private final MeterRegistry meters;
  private final RateLimiter clientAddress;
  private final RateLimiter anonymous;
  private final RateLimiter signIn;
  private final RateLimiter person;
  private final RateLimiter servicePrincipal;
  private final RateLimiter organizationCreation;
  private final RateLimiter invitationCreation;
  private final RateLimiter invitationAcceptance;
  private final RateLimiter paymentCreation;
  private final RateLimiter cardAuthentication;

  /**
   * Cria a política e um limitador por limite.
   *
   * @param settings os limites configurados
   * @param clock o relógio da aplicação; os testes o adiantam para provar que um chamador limitado
   *     se recupera
   * @param meters onde as recusas são contadas, por limite
   */
  RateLimitPolicy(RateLimitSettings settings, Clock clock, MeterRegistry meters) {
    this.meters = Objects.requireNonNull(meters, "meters");
    LongSupplier nanos = () -> epochNanos(clock.instant());
    int maxKeys = settings.maxTrackedKeys();
    this.enabled = settings.enabled();
    this.clientAddress =
        new RateLimiter("client-address", settings.clientAddress(), maxKeys, nanos);
    this.anonymous = new RateLimiter("anonymous", settings.anonymous(), maxKeys, nanos);
    this.signIn = new RateLimiter("sign-in", settings.signIn(), maxKeys, nanos);
    this.person = new RateLimiter("person", settings.person(), maxKeys, nanos);
    this.servicePrincipal =
        new RateLimiter("service-principal", settings.servicePrincipal(), maxKeys, nanos);
    this.organizationCreation =
        new RateLimiter("organization-creation", settings.organizationCreation(), maxKeys, nanos);
    this.invitationCreation =
        new RateLimiter("invitation-creation", settings.invitationCreation(), maxKeys, nanos);
    this.invitationAcceptance =
        new RateLimiter("invitation-acceptance", settings.invitationAcceptance(), maxKeys, nanos);
    this.paymentCreation =
        new RateLimiter("payment-creation", settings.paymentCreation(), maxKeys, nanos);
    this.cardAuthentication =
        new RateLimiter("card-authentication", settings.cardAuthentication(), maxKeys, nanos);
    // Todo contador de recusas existe desde o início, em zero. Um que nascesse com o primeiro
    // incremento não daria ao Prometheus com o que comparar: a primeira rajada de recusas depois de
    // a aplicação subir pareceria nenhuma mudança, e o alerta de recusas ficaria calado (OBS-07).
    Stream.of(
            clientAddress,
            anonymous,
            signIn,
            person,
            servicePrincipal,
            organizationCreation,
            invitationCreation,
            invitationAcceptance,
            paymentCreation,
            cardAuthentication)
        .forEach(this::refusals);
  }

  /**
   * Os limites em que a requisição é contada em {@code stage}, do mais específico ao mais geral.
   */
  List<Charge> charges(Stage stage, HttpServletRequest request) {
    if (!enabled) {
      return List.of();
    }
    String address = request.getRemoteAddr();
    return switch (stage) {
      case BEFORE_AUTHENTICATION -> List.of(new Charge(clientAddress, address));
      case AFTER_AUTHENTICATION -> afterAuthentication(request, address);
    };
  }

  /**
   * Conta uma recusa de {@code limiter} ({@code nexus_rate_limit_refused_total}, OBS-02). O rótulo
   * é o nome do limite, um entre dez; a chave recusada (um endereço ou uma identidade) nunca é
   * rótulo, então a cardinalidade é fixa e ninguém é identificado pela métrica.
   */
  void recordRefusal(RateLimiter limiter) {
    refusals(limiter).increment();
  }

  // A única definição do nome e do rótulo do contador, usada ao registrá-lo e ao incrementá-lo.
  private Counter refusals(RateLimiter limiter) {
    return meters.counter(REFUSALS_METER, "limit", limiter.name());
  }

  private List<Charge> afterAuthentication(HttpServletRequest request, String address) {
    Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
    if (authentication instanceof JwtAuthenticationToken token && token.isAuthenticated()) {
      return List.of(new Charge(servicePrincipal, key(token.getToken())));
    }
    if (authentication != null
        && authentication.isAuthenticated()
        && authentication.getPrincipal() instanceof OidcUser user) {
      String key = user.getIssuer() + " " + user.getSubject();
      RateLimiter flow = sensitiveFlowOf(request);
      return flow == null
          ? List.of(new Charge(person, key))
          : List.of(new Charge(flow, key), new Charge(person, key));
    }
    return SIGN_IN_START.matches(request)
        ? List.of(new Charge(signIn, address), new Charge(anonymous, address))
        : List.of(new Charge(anonymous, address));
  }

  private RateLimiter sensitiveFlowOf(HttpServletRequest request) {
    if (ORGANIZATION_CREATION.matches(request)) {
      return organizationCreation;
    }
    if (INVITATION_CREATION.matches(request)) {
      return invitationCreation;
    }
    if (INVITATION_ACCEPTANCE.matches(request)) {
      return invitationAcceptance;
    }
    if (PAYMENT_CREATION.matches(request)) {
      return paymentCreation;
    }
    if (CARD_AUTHENTICATION.matches(request)) {
      return cardAuthentication;
    }
    return null;
  }

  private static String key(Jwt token) {
    return token.getIssuer() + " " + token.getSubject();
  }

  private static RequestMatcher route(HttpMethod method, String pattern) {
    return PathPatternRequestMatcher.withDefaults().matcher(method, pattern);
  }

  // Nanossegundos desde 1970; cabem em um long até o ano 2262.
  private static long epochNanos(Instant instant) {
    return instant.getEpochSecond() * 1_000_000_000L + instant.getNano();
  }
}
