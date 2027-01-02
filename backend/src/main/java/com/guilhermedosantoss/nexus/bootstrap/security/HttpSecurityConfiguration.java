package com.guilhermedosantoss.nexus.bootstrap.security;

import com.guilhermedosantoss.nexus.bootstrap.web.ApiResponseHeaders;
import com.guilhermedosantoss.nexus.bootstrap.web.PageResponseHeaders;
import com.guilhermedosantoss.nexus.bootstrap.web.StaticPage;
import com.guilhermedosantoss.nexus.shared.adapter.inbound.web.ProviderCardLibrary;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.servlet.DispatcherType;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.annotation.web.configurers.HeadersConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.client.endpoint.OAuth2AccessTokenResponseClient;
import org.springframework.security.oauth2.client.endpoint.OAuth2AuthorizationCodeGrantRequest;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserRequest;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserService;
import org.springframework.security.oauth2.client.web.HttpSessionOAuth2AuthorizedClientRepository;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.security.web.authentication.SimpleUrlAuthenticationSuccessHandler;
import org.springframework.security.web.authentication.logout.HttpStatusReturningLogoutSuccessHandler;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.security.web.header.HeaderWriterFilter;
import org.springframework.security.web.header.writers.ContentSecurityPolicyHeaderWriter;
import org.springframework.security.web.header.writers.CrossOriginResourcePolicyHeaderWriter.CrossOriginResourcePolicy;
import org.springframework.security.web.header.writers.DelegatingRequestMatcherHeaderWriter;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter.ReferrerPolicy;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.servlet.HandlerExceptionResolver;

/**
 * Base de segurança HTTP: toda rota é negada, a menos que uma das cadeias abaixo a permita de
 * propósito.
 *
 * <p>Uma cadeia por superfície HTTP, cada uma com {@code securityMatcher} e ordem explícitos, para
 * que uma rota nova nunca caia por acidente em uma cadeia mais permissiva:
 *
 * <ol>
 *   <li>endpoints operacionais ({@code /actuator/**}): só as sondas de saúde são públicas;
 *   <li>API de integração máquina a máquina ({@code /api/v1/**}): resource server OAuth2 (JWT),
 *       cada operação aberta por exatamente um scope e todo o resto negado;
 *   <li>superfície do navegador do backend-for-frontend ({@code /app/**} e as duas rotas de login
 *       OIDC): sessão no servidor, criada por um login OpenID Connect, com proteção de CSRF;
 *   <li>páginas da interface e os arquivos que elas carregam (o catálogo fechado de {@link
 *       StaticPage} e {@code /assets/**}): públicas, só leitura, sem sessão nem credencial;
 *   <li>a notificação do provedor de pagamento, uma operação só (PAY-05). Sem sessão nem token: a
 *       aplicação confere, na própria requisição, a prova de quem enviou;
 *   <li>todo o resto: negado.
 * </ol>
 *
 * <p>A autorização de negócio (papéis, participação na organização) NÃO é decidida aqui. Estas
 * cadeias estabelecem quem chama e, na API de integração, qual capacidade (scope) o cliente
 * recebeu; em qual organização ele pode agir, e o que uma pessoa pode fazer nela, é decidido depois
 * da cadeia.
 *
 * <p>Só a cadeia do navegador guarda estado no servidor e autentica com cookie, e só ela precisa da
 * proteção de CSRF. Nas cadeias de operação, de integração e na que nega tudo a proteção está
 * desligada: ali o filtro de CSRF só criaria uma sessão HTTP para cada requisição anônima de
 * alteração, um vetor de esgotamento de recursos sem valor de proteção. Nas outras duas o filtro
 * continua ligado, porque não custa nada: a das páginas só recebe {@code GET} e {@code HEAD}, e a
 * das notificações só recebe a operação que ele dispensa. A evidência (essas cadeias não aceitam
 * cookie, credencial Basic ou Negotiate em cache, nem token fora do cabeçalho {@code
 * Authorization}) e uma armadilha que reprova o build quando uma cadeia ganha uma credencial de
 * navegador sem proteção de CSRF estão em {@code CrossSiteRequestExposureIntegrationTest}; a
 * revisão está em {@code docs/security/HTTP_SECURITY_CHAINS.md}.
 *
 * <p>Proteção contra abuso em toda cadeia (SEC-02, ADR-019): limites de taxa por endereço antes da
 * autenticação e por quem chama depois dela ({@link RateLimitFilter}, {@code 429} com {@code
 * Retry-After}), e cabeçalhos de segurança: os de uma API JSON ({@link #apiHeaders}) em todo lugar,
 * menos nas páginas, que têm os seus ({@link #pageHeaders}). O limite do corpo vale antes de
 * qualquer cadeia ({@link RequestBodyLimitFilter}).
 *
 * <p>Uma requisição recusada por qualquer cadeia recebe o documento de erro da aplicação (RFC
 * 9457), ou uma página quando uma pessoa abriu o endereço no navegador; o status é o mesmo nos dois
 * casos. A recusa acontece antes do Spring MVC, então cada cadeia delega ao resolvedor de exceções
 * do MVC por {@link ProblemAuthenticationEntryPoint} e {@link ProblemAccessDeniedHandler} em vez de
 * escrever um corpo próprio; o formato é definido em um lugar só.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(RateLimitSettings.class)
class HttpSecurityConfiguration {

  private static final List<RateLimitPolicy.Stage> BOTH_STAGES =
      List.of(
          RateLimitPolicy.Stage.BEFORE_AUTHENTICATION, RateLimitPolicy.Stage.AFTER_AUTHENTICATION);

  private static final String[] PUBLIC_HEALTH_PROBES = {
    "/actuator/health", "/actuator/health/liveness", "/actuator/health/readiness"
  };

  /**
   * Onde um login bem-sucedido chega: a página inicial da interface. É fixo: um destino tirado da
   * requisição seria um redirecionamento aberto.
   */
  static final String AFTER_LOGIN_PATH = StaticPage.HOME.path();

  /**
   * A única requisição que o provedor de pagamento faz: {@code POST} do endereço exato em que o
   * PagBank entrega as notificações. É ao mesmo tempo o alcance da cadeia dela, o que a cadeia
   * permite e o que dispensa da conferência de CSRF; por isso está escrita uma vez só.
   */
  private static final RequestMatcher PAYMENT_NOTIFICATION =
      PathPatternRequestMatcher.withDefaults()
          .matcher(HttpMethod.POST, "/webhooks/payments/pagbank");

  /** Encerramento da sessão local; só POST, com token de CSRF. */
  static final String LOGOUT_PATH = "/app/logout";

  private final HandlerExceptionResolver exceptionResolver;
  private final String sessionCookieName;

  /**
   * Cria a configuração.
   *
   * @param exceptionResolver o resolvedor composto do MVC. O qualificador é obrigatório: vários
   *     beans implementam a interface e só este chega ao tratador global de exceções
   * @param sessionCookieName nome do cookie de sessão, apagado no logout
   */
  HttpSecurityConfiguration(
      @Qualifier("handlerExceptionResolver") HandlerExceptionResolver exceptionResolver,
      @Value("${server.servlet.session.cookie.name}") String sessionCookieName) {
    this.exceptionResolver = exceptionResolver;
    this.sessionCookieName = sessionCookieName;
  }

  /**
   * Decisões de admissão dos limites de taxa, compartilhadas por todas as cadeias para que cada um
   * que chama tenha um orçamento só, qualquer que seja a superfície (SEC-02, ADR-019).
   */
  @Bean
  RateLimitPolicy rateLimitPolicy(RateLimitSettings settings, Clock clock, MeterRegistry meters) {
    return new RateLimitPolicy(settings, clock, meters);
  }

  /**
   * Endpoints operacionais. Os orquestradores chamam as sondas sem credencial, então elas são as
   * únicas rotas públicas desta cadeia (as páginas da interface e as notificações do provedor de
   * pagamento têm cadeias próprias); qualquer outro caminho do actuator é negado, mesmo que uma
   * mudança de configuração o exponha por engano. As sondas têm limite de taxa como qualquer
   * requisição anônima: um orquestrador as chama a cada poucos segundos, muito abaixo do limite,
   * enquanto uma enxurrada de verificações de prontidão (cada uma consulta o banco) vinda de um
   * endereço é recusada.
   */
  @Bean
  @Order(1)
  SecurityFilterChain managementSecurityFilterChain(HttpSecurity http, RateLimitPolicy rateLimits)
      throws Exception {
    http.securityMatcher("/actuator/**")
        .authorizeHttpRequests(authorize ->
            authorize
                .requestMatchers(HttpMethod.GET, PUBLIC_HEALTH_PROBES)
                .permitAll()
                .anyRequest()
                .denyAll())
        .sessionManagement(
            session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .requestCache(AbstractHttpConfigurer::disable)
        // Só as sondas GET são permitidas; não há rota de alteração a proteger.
        .csrf(AbstractHttpConfigurer::disable)
        .headers(HttpSecurityConfiguration::apiHeaders)
        .addFilterAfter(rateLimitFilter(rateLimits, BOTH_STAGES), HeaderWriterFilter.class)
        .exceptionHandling(errors -> errors.authenticationEntryPoint(entryPointWithoutChallenge()));
    return http.build();
  }

  /**
   * API de integração para service principals. A assinatura, a expiração, o emissor e a audiência
   * dos tokens são validados pelo {@code JwtDecoder} que o Spring Boot monta a partir de {@code
   * spring.security.oauth2.resourceserver.jwt.*}.
   *
   * <p>A autorização é uma lista fechada ({@link IntegrationRouteCatalog}): cada operação declarada
   * exige exatamente um scope, comparado por igualdade pelas autoridades {@code SCOPE_} que o
   * resource server tira do claim {@code scope}; qualquer outra requisição é negada. Sem um token
   * válido a resposta é {@code 401}; com um token válido sem o scope da operação, ou dirigido a uma
   * operação não declarada, {@code 403} com o desafio {@code insufficient_scope}. O scope nunca
   * escolhe a organização: a produção declara as quatro leituras {@code GET} de projetos e tarefas
   * ({@code API-07}), e cada uma tira a organização do vínculo do service principal, conferido a
   * cada requisição ({@code IAM-05}; ver o catálogo).
   *
   * <p>A proteção de CSRF está desligada de propósito: esta superfície não tem estado e autentica
   * com um token que o cliente envia explicitamente, nunca com um cookie que o navegador anexa
   * sozinho, então não há credencial de que uma requisição forjada possa se aproveitar. Não
   * reutilize esta cadeia para rotas autenticadas por cookie.
   *
   * <p>As recusas levam os desafios fixos da RFC 6750 de {@link BearerChallenge} e o documento de
   * erro como corpo. O ponto de entrada do próprio Spring Security não é usado: o desafio dele
   * explica por que o token foi recusado e reflete o cabeçalho {@code Host}.
   *
   * <p>Limites de taxa: o endereço do cliente é cobrado antes de o token ser validado, então a
   * conferência de assinaturas de uma enxurrada de tokens forjados é limitada por endereço; o
   * service principal é cobrado depois que o token é aceito. Uma requisição sem token é cobrada
   * como anônima.
   */
  @Bean
  @Order(2)
  SecurityFilterChain integrationApiSecurityFilterChain(
      HttpSecurity http, IntegrationRouteCatalog catalog, RateLimitPolicy rateLimits)
      throws Exception {
    http.securityMatcher("/api/v1/**")
        .authorizeHttpRequests(authorize -> {
          for (IntegrationRoute route : catalog.routes()) {
            authorize
                .requestMatchers(route.method(), route.pathPattern())
                .hasAuthority(route.requiredScope().authority());
          }
          // Nega por padrão: uma operação que ninguém declarou está fechada para todo token.
          authorize.anyRequest().denyAll();
        })
        .oauth2ResourceServer(resourceServer ->
            resourceServer
                .jwt(Customizer.withDefaults())
                .authenticationEntryPoint(ProblemAuthenticationEntryPoint.bearer(exceptionResolver))
                .accessDeniedHandler(ProblemAccessDeniedHandler.bearer(exceptionResolver)))
        .sessionManagement(
            session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .requestCache(AbstractHttpConfigurer::disable)
        .csrf(AbstractHttpConfigurer::disable)
        .headers(HttpSecurityConfiguration::apiHeaders)
        .addFilterBefore(
            rateLimitFilter(rateLimits, List.of(RateLimitPolicy.Stage.BEFORE_AUTHENTICATION)),
            BearerTokenAuthenticationFilter.class)
        .addFilterAfter(
            rateLimitFilter(rateLimits, List.of(RateLimitPolicy.Stage.AFTER_AUTHENTICATION)),
            BearerTokenAuthenticationFilter.class);
    return http.build();
  }

  /**
   * Superfície do navegador do backend-for-frontend ({@code IAM-02}, ADR-004).
   *
   * <p>Login: {@code GET /oauth2/authorization/keycloak} guarda o pedido de autorização (state,
   * nonce, verificador do PKCE) em uma sessão nova e redireciona ao provedor de identidade; ele
   * devolve a pessoa a {@code /login/oauth2/code/keycloak}, onde o código é trocado, o ID token é
   * validado e a identidade é registrada antes de a sessão ser autenticada. O id da sessão é
   * trocado nesse momento (fixação de sessão). Qualquer falha responde {@code 401
   * auth.login_failed} (ou 503 quando o provedor está inacessível) e não deixa sessão autenticada.
   *
   * <p>Os tokens ficam no servidor, na sessão, e morrem com ela: o repositório de clientes
   * autorizados é a sessão de propósito. O padrão do Spring Boot é um mapa em memória com chave no
   * nome do usuário, que manteria os tokens depois do logout e entre sessões.
   *
   * <p>CSRF: o token é um cookie que o JavaScript lê ({@code XSRF-TOKEN}) e devolve no cabeçalho
   * {@code X-XSRF-TOKEN} em toda requisição de alteração; é o modo do framework para aplicações de
   * página única, que também mascara o token contra BREACH. O cookie de sessão continua {@code
   * HttpOnly}.
   *
   * <p>Sem redirecionamento a uma página de login: uma requisição anônima a {@code /app/**}
   * responde {@code 401} e a página decide quando iniciar o login. Também não há cache de
   * requisição, então o destino depois do login é sempre {@link #AFTER_LOGIN_PATH}, uma página
   * servida pela cadeia seguinte, e nunca uma URL escolhida por terceiros.
   *
   * <p>Limites da sessão ({@code IAM-06}): uma sessão autenticada termina depois do limite de
   * inatividade ou do limite absoluto desde o login, o que vier primeiro; a requisição seguinte
   * responde {@code 401 auth.session_expired} e a sessão é invalidada ({@link
   * BrowserSessionLifetimeFilter}).
   *
   * <p>O logout ({@code POST /app/logout}) encerra só a sessão local e responde {@code 204}. A
   * sessão do próprio provedor de identidade é encerrada pelo navegador no endereço que o endpoint
   * de sessão publica, e o provedor pode pedir confirmação à pessoa.
   *
   * <p>Limites de taxa: cobrados antes dos filtros de CSRF, de logout e de login, depois que a
   * sessão (se houver) foi lida. Assim o início de um login é limitado por endereço antes de criar
   * uma sessão, e uma pessoa autenticada é cobrada pela identidade. Uma alteração recusada não
   * gasta trabalho de CSRF. Uma sessão que só guarda um login pendente expira no limite de
   * inatividade, e não no do container ({@link PendingLoginRequestRepository}).
   */
  @Bean
  @Order(3)
  SecurityFilterChain browserSecurityFilterChain(
      HttpSecurity http,
      RateLimitPolicy rateLimits,
      ClientRegistrationRepository clientRegistrations,
      OAuth2AccessTokenResponseClient<OAuth2AuthorizationCodeGrantRequest> tokenResponseClient,
      OAuth2UserService<OidcUserRequest, OidcUser> oidcUserService,
      Clock clock,
      @Value("${nexus.session.idle-timeout}") Duration idleLimit,
      @Value("${nexus.session.absolute-timeout}") Duration absoluteLimit,
      @Value("${server.servlet.session.timeout}") Duration containerTimeout)
      throws Exception {
    SimpleUrlAuthenticationSuccessHandler landing =
        new SimpleUrlAuthenticationSuccessHandler(AFTER_LOGIN_PATH);
    landing.setAlwaysUseDefaultTargetUrl(true);
    // O id da sessão já foi trocado quando isto roda (a proteção contra fixação acontece antes do
    // tratador de sucesso), então o instante do login é escrito na sessão autenticada. A sessão
    // guardava um login pendente, com o tempo curto de PendingLoginRequestRepository; autenticada,
    // volta a ter o tempo do container, dentro do qual o filtro de duração aplica os limites de
    // inatividade e absoluto.
    int signedInTimeoutSeconds = Math.toIntExact(containerTimeout.toSeconds());
    AuthenticationSuccessHandler afterLogin =
        (request, response, authentication) -> {
          request.getSession().setMaxInactiveInterval(signedInTimeoutSeconds);
          BrowserSessionStart.mark(request.getSession(), clock.instant());
          landing.onAuthenticationSuccess(request, response, authentication);
        };
    BrowserSessionLifetime lifetime = new BrowserSessionLifetime(idleLimit, absoluteLimit);
    lifetime.requireContainerTimeoutCovers(containerTimeout);
    BrowserSessionLifetimeFilter sessionLifetime =
        new BrowserSessionLifetimeFilter(lifetime, clock, exceptionResolver, sessionCookieName);
    // Legível pelo JavaScript (é assim que o token chega ao cabeçalho), portanto não é HttpOnly; é
    // Secure como o cookie de sessão e nunca é enviado em uma requisição vinda de outro site.
    CookieCsrfTokenRepository csrfTokens = CookieCsrfTokenRepository.withHttpOnlyFalse();
    csrfTokens.setCookieCustomizer(cookie -> cookie.secure(true).sameSite("Strict").path("/"));

    http.securityMatcher("/app/**", "/oauth2/authorization/**", "/login/oauth2/code/**")
        .authorizeHttpRequests(authorize -> authorize.anyRequest().authenticated())
        .oauth2Login(login ->
            login
                .clientRegistrationRepository(clientRegistrations)
                .authorizationEndpoint(endpoint ->
                    endpoint.authorizationRequestRepository(
                        new PendingLoginRequestRepository(idleLimit)))
                .authorizedClientRepository(new HttpSessionOAuth2AuthorizedClientRepository())
                .tokenEndpoint(token -> token.accessTokenResponseClient(tokenResponseClient))
                .userInfoEndpoint(user -> user.oidcUserService(oidcUserService))
                .successHandler(afterLogin)
                .failureHandler(new BrowserLoginFailureHandler(exceptionResolver)))
        .exceptionHandling(errors ->
            errors
                .authenticationEntryPoint(entryPointWithoutChallenge())
                .accessDeniedHandler(
                    ProblemAccessDeniedHandler.withoutChallenge(exceptionResolver)))
        .requestCache(AbstractHttpConfigurer::disable)
        // Depois do escritor de cabeçalhos (e ainda antes de CSRF e logout): o 401 que este filtro
        // escreve por conta própria para uma sessão expirada leva os mesmos cabeçalhos de segurança
        // de toda outra resposta.
        .addFilterAfter(sessionLifetime, HeaderWriterFilter.class)
        .addFilterBefore(rateLimitFilter(rateLimits, BOTH_STAGES), CsrfFilter.class)
        .headers(HttpSecurityConfiguration::apiHeaders)
        .sessionManagement(session ->
            session
                .sessionCreationPolicy(SessionCreationPolicy.IF_REQUIRED)
                .sessionFixation(fixation -> fixation.changeSessionId()))
        .csrf(csrf -> csrf.spa().csrfTokenRepository(csrfTokens))
        .logout(logout ->
            logout
                .logoutUrl(LOGOUT_PATH)
                .invalidateHttpSession(true)
                .clearAuthentication(true)
                .deleteCookies(sessionCookieName)
                .logoutSuccessHandler(
                    new HttpStatusReturningLogoutSuccessHandler(HttpStatus.NO_CONTENT)));
    return http.build();
  }

  /**
   * Páginas da interface e os arquivos que elas carregam ({@code WEB-01}, ADR-010).
   *
   * <p>Públicas de propósito, como as sondas de saúde e nada mais (o que o provedor de pagamento
   * envia é permitido sem sessão, mas tem de provar de onde vem). A justificativa: uma página é o
   * mesmo documento para todo visitante e não traz dado algum; o que uma pessoa autenticada vê é
   * buscado pela página em {@code /app/api/v1}, que exige a sessão. Servir o documento a qualquer
   * um, portanto, não revela nada, e é o que permite a um visitante chegar ao login.
   *
   * <p>O que mantém a superfície pequena:
   *
   * <ul>
   *   <li>o matcher é o catálogo fechado de {@link StaticPage} mais {@code /assets/**}, e só para
   *       {@code GET} e {@code HEAD}. Qualquer outro endereço ou método nem entra nesta cadeia e é
   *       negado pela última, então um arquivo novo no build não é uma rota nova;
   *   <li>sem estado: a cadeia não lê nem cria sessão. O cookie de sessão que o navegador envia
   *       junto ao pedir uma página é ignorado, então pedir uma página não mantém uma sessão viva,
   *       e as regras de logout, expiração e fixação ficam inteiras na cadeia do navegador;
   *   <li>a política de segurança de conteúdo dos documentos ({@link PageResponseHeaders}), que
   *       deixa uma página carregar e chamar só esta origem. A única exceção é um arquivo, em uma
   *       página, e só com um provedor que peça cartão ({@link #pageHeaders}).
   * </ul>
   *
   * <p>A proteção de CSRF fica no padrão do framework (ligada). Ela nunca confere nada aqui, porque
   * nenhum método de alteração chega a esta cadeia, e com o token adiado uma leitura não cria
   * sessão; deixá-la ligada faz com que uma rota acrescentada a este matcher por engano nasça
   * protegida, e não aberta.
   *
   * <p>Limite de taxa: só o endereço do cliente. Abrir uma página são várias requisições (o
   * documento e os arquivos dele); cobrar cada uma do orçamento de anônimos, dimensionado para
   * chamadas de API, recusaria visitantes comuns atrás de um endereço compartilhado. O orçamento
   * por endereço ainda contém uma enxurrada.
   */
  @Bean
  @Order(4)
  SecurityFilterChain staticPagesSecurityFilterChain(
      HttpSecurity http, RateLimitPolicy rateLimits, ProviderCardLibrary cardLibrary)
      throws Exception {
    http.securityMatcher(pagesAndTheirFiles())
        .authorizeHttpRequests(authorize -> authorize.anyRequest().permitAll())
        .sessionManagement(
            session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .requestCache(AbstractHttpConfigurer::disable)
        .logout(AbstractHttpConfigurer::disable)
        .headers(headers -> pageHeaders(headers, cardLibrary))
        .addFilterAfter(
            rateLimitFilter(rateLimits, List.of(RateLimitPolicy.Stage.BEFORE_AUTHENTICATION)),
            HeaderWriterFilter.class)
        .exceptionHandling(errors -> errors.authenticationEntryPoint(entryPointWithoutChallenge()));
    return http.build();
  }

  /**
   * O que o provedor de pagamento envia ({@code PAY-05}, ADR-007, seção 6): uma operação, {@code
   * POST} em um caminho exato. Qualquer outra requisição abaixo de {@code /webhooks} nem entra
   * nesta cadeia e é negada pela última, então um novo tipo de mensagem tem de ser admitido aqui de
   * propósito.
   *
   * <p><b>Permitida aqui, e não aberta.</b> Quem envia não tem sessão nem token nosso; o que prova
   * quem é assina o corpo, então só pode ser conferido com o corpo na mão. O controller faz isso
   * antes de qualquer outra coisa e responde {@code 401} sem essa prova.
   *
   * <p><b>Dispensada da conferência de CSRF, e só ela.</b> Quem envia é um servidor, que não tem
   * como obter o token. E nada nesta cadeia lê cookie nem outra credencial que o navegador anexe
   * sozinho: uma requisição forjada chega tão anônima quanto uma vinda de qualquer outro lugar, e é
   * recusada por falta da prova. O filtro continua na cadeia para que uma operação acrescentada a
   * ela por engano nasça protegida e negada, e não aberta.
   *
   * <p>As duas restrições andam juntas. Se a cadeia voltasse a atender {@code /webhooks/**} com o
   * filtro ligado, cada {@code POST} anônimo a um endereço vizinho criaria uma sessão HTTP só para
   * guardar o token que ele não trouxe.
   *
   * <p>Limites de taxa: os de uma requisição anônima, por endereço. Eles limitam quantas
   * assinaturas alguém consegue fazer a aplicação conferir. Uma notificação recusada por eles pode
   * ser uma perda: um pagamento em aberto que conhece a sua cobrança é consultado de qualquer
   * forma, mas os outros dependem de o provedor enviá-la de novo. Atrás de um proxy, o endereço tem
   * de ser o de quem envia ({@code docs/security/RATE_LIMITING.md}), ou as requisições de um
   * estranho gastariam a parte do provedor.
   */
  @Bean
  @Order(5)
  SecurityFilterChain providerNotificationSecurityFilterChain(
      HttpSecurity http, RateLimitPolicy rateLimits) throws Exception {
    http.securityMatcher(PAYMENT_NOTIFICATION)
        .authorizeHttpRequests(authorize ->
            authorize.requestMatchers(PAYMENT_NOTIFICATION).permitAll().anyRequest().denyAll())
        .sessionManagement(
            session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .requestCache(AbstractHttpConfigurer::disable)
        .csrf(csrf -> csrf.ignoringRequestMatchers(PAYMENT_NOTIFICATION))
        .headers(HttpSecurityConfiguration::apiHeaders)
        .addFilterAfter(rateLimitFilter(rateLimits, BOTH_STAGES), HeaderWriterFilter.class)
        .exceptionHandling(errors -> errors.authenticationEntryPoint(entryPointWithoutChallenge()));
    return http.build();
  }

  /**
   * A última cadeia: nega por padrão.
   *
   * <p>O despacho interno de ERROR do container é permitido para que uma falha produzida por outra
   * cadeia mantenha o status verdadeiro. Um cliente não consegue provocar esse despacho
   * diretamente: uma requisição externa ao caminho de erro é um despacho REQUEST comum e é negada
   * como qualquer outra rota.
   */
  @Bean
  @Order(6)
  SecurityFilterChain defaultSecurityFilterChain(HttpSecurity http, RateLimitPolicy rateLimits)
      throws Exception {
    http.authorizeHttpRequests(authorize ->
            authorize
                .dispatcherTypeMatchers(DispatcherType.ERROR)
                .permitAll()
                .anyRequest()
                .denyAll())
        .sessionManagement(
            session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .requestCache(AbstractHttpConfigurer::disable)
        // Toda requisição é negada antes de chegar a um tratador; ver o comentário da classe sobre
        // CSRF.
        .csrf(AbstractHttpConfigurer::disable)
        .headers(HttpSecurityConfiguration::apiHeaders)
        .addFilterAfter(rateLimitFilter(rateLimits, BOTH_STAGES), HeaderWriterFilter.class)
        .exceptionHandling(errors -> errors.authenticationEntryPoint(entryPointWithoutChallenge()));
    return http.build();
  }

  /**
   * Cabeçalhos de segurança de toda resposta, somados aos padrões do framework ({@code
   * X-Content-Type-Options: nosniff}, {@code X-Frame-Options: DENY}, {@code Cache-Control:
   * no-store} e HSTS nas requisições que chegaram por HTTPS):
   *
   * <ul>
   *   <li>{@code Content-Security-Policy}: {@link ApiResponseHeaders#CONTENT_SECURITY_POLICY};
   *   <li>{@code Referrer-Policy: no-referrer}: nenhum endereço desta aplicação, que pode levar o
   *       id de uma organização ou de um projeto, vaza para outro site;
   *   <li>{@code Cross-Origin-Resource-Policy: same-origin}: outro site não consegue carregar estes
   *       documentos JSON como recurso da página dele (vazamentos de leitura entre origens, como o
   *       Spectre).
   * </ul>
   */
  private static void apiHeaders(HeadersConfigurer<HttpSecurity> headers) {
    headers
        .contentSecurityPolicy(
            csp -> csp.policyDirectives(ApiResponseHeaders.CONTENT_SECURITY_POLICY))
        .referrerPolicy(referrer -> referrer.policy(ReferrerPolicy.NO_REFERRER))
        .crossOriginResourcePolicy(
            resource -> resource.policy(CrossOriginResourcePolicy.SAME_ORIGIN));
  }

  /**
   * Cabeçalhos de segurança de uma página e dos arquivos que ela carrega: os mesmos de {@link
   * #apiHeaders}, exceto pela política de segurança de conteúdo, que aqui permite à página carregar
   * os próprios scripts, folhas de estilo, fontes e imagens e chamar o próprio backend ({@link
   * PageResponseHeaders}).
   *
   * <p><b>A página de contratação pode ter uma política própria</b> ({@code WEB-09}). A dela é
   * escrita primeiro, e a de todas só onde ainda não há nenhuma: o que não for aquela página, ou
   * for ela sem um provedor que peça cartão, cai na mais estrita sem que nada precise lembrá-lo.
   *
   * <p>O padrão {@code Cache-Control: no-store} do framework continua ligado. Ele só é escrito
   * quando a resposta não tem um cabeçalho de cache próprio, então uma página ({@code no-cache} com
   * etiqueta de entidade) e um arquivo (imutável por um ano) mantêm os seus, enquanto um erro desta
   * cadeia, como um arquivo que não existe ou uma recusa do limite de taxa, nunca é guardado.
   */
  private static void pageHeaders(
      HeadersConfigurer<HttpSecurity> headers, ProviderCardLibrary cardLibrary) {
    if (cardLibrary.needed()) {
      RequestMatcher checkout =
          PathPatternRequestMatcher.withDefaults().matcher(StaticPage.CHECKOUT.path());
      ContentSecurityPolicyHeaderWriter policy =
          new ContentSecurityPolicyHeaderWriter(
              PageResponseHeaders.CHECKOUT_CONTENT_SECURITY_POLICY);
      // Onde a página conduz a confirmação do banco, a política só relata, para se descobrir o que
      // ela abre. Uma menor continua imposta e, como o cabeçalho já está escrito, a política comum
      // às outras páginas não entra no lugar dela. É observação em ambiente de testes, nunca para
      // clientes (GOV-22).
      if (cardLibrary.authenticates()) {
        policy.setReportOnly(true);
        headers.addHeaderWriter(
            new DelegatingRequestMatcherHeaderWriter(
                checkout,
                new ContentSecurityPolicyHeaderWriter(
                    PageResponseHeaders.CHECKOUT_OBSERVATION_POLICY)));
      }
      headers.addHeaderWriter(new DelegatingRequestMatcherHeaderWriter(checkout, policy));
    }
    headers
        .addHeaderWriter(
            new ContentSecurityPolicyHeaderWriter(PageResponseHeaders.CONTENT_SECURITY_POLICY))
        .referrerPolicy(referrer -> referrer.policy(ReferrerPolicy.NO_REFERRER))
        .crossOriginResourcePolicy(
            resource -> resource.policy(CrossOriginResourcePolicy.SAME_ORIGIN));
  }

  /**
   * As requisições que a cadeia das páginas atende: {@code GET} e {@code HEAD} de cada página do
   * catálogo, pelo endereço exato, e dos arquivos abaixo de {@code /assets/}.
   */
  private static RequestMatcher pagesAndTheirFiles() {
    PathPatternRequestMatcher.Builder paths = PathPatternRequestMatcher.withDefaults();
    List<RequestMatcher> requests = new ArrayList<>();
    for (HttpMethod method : List.of(HttpMethod.GET, HttpMethod.HEAD)) {
      for (StaticPage page : StaticPage.values()) {
        requests.add(paths.matcher(method, page.path()));
      }
      requests.add(paths.matcher(method, StaticPage.ASSETS_PATH_PATTERN));
    }
    return new OrRequestMatcher(requests);
  }

  private RateLimitFilter rateLimitFilter(
      RateLimitPolicy rateLimits, List<RateLimitPolicy.Stage> stages) {
    return new RateLimitFilter(rateLimits, stages, exceptionResolver);
  }

  /**
   * Ponto de entrada das cadeias que não oferecem esquema de autenticação. Quem chama essas cadeias
   * é sempre anônimo, então elas não têm tratador de acesso negado.
   */
  private AuthenticationEntryPoint entryPointWithoutChallenge() {
    return ProblemAuthenticationEntryPoint.withoutChallenge(exceptionResolver);
  }
}
