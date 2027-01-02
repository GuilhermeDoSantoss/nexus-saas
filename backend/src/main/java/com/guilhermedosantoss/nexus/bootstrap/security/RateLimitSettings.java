package com.guilhermedosantoss.nexus.bootstrap.security;

import java.util.Objects;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Os limites de requisição das superfícies HTTP (SEC-02, ADR-019). Os valores e o motivo de cada um
 * estão em {@code application.yaml}; todos são obrigatórios, para uma instalação que esqueça um
 * falhar ao subir em vez de rodar desprotegida.
 *
 * <p>São dois momentos, porque protegem coisas diferentes:
 *
 * <ul>
 *   <li>{@code clientAddress}, antes da autenticação: limita quanto um endereço de rede faz a
 *       aplicação gastar com a própria autenticação (conferir assinaturas de token, procurar
 *       sessões). É generoso de propósito, porque muita gente pode dividir um endereço atrás de um
 *       NAT;
 *   <li>depois da autenticação, um limite por tipo de chamador: {@code anonymous} (por endereço),
 *       {@code person} (sessão do navegador, por emissor e subject) e {@code servicePrincipal}
 *       (token de integração, por emissor e subject), e limites mais estritos nos fluxos sensíveis:
 *       iniciar uma entrada (por endereço, porque cada início cria uma sessão no servidor), criar
 *       uma organização, criar um convite, aceitar um, contratar um plano e autenticar um cartão
 *       (por pessoa).
 * </ul>
 *
 * <p>A chave nunca é a organização: um limite por organização, lido do caminho, deixaria alguém de
 * fora gastar o limite de outra com requisições que seriam recusadas de qualquer jeito. Por isso
 * uma pessoa ou um service principal da organização A não atrasa a organização B.
 *
 * @param enabled se algum limite vale; {@code false} só em experimentos, nunca numa instalação
 * @param maxTrackedKeys quantos chamadores, no máximo, ficam em memória por limite (veja {@link
 *     RateLimiter})
 * @param clientAddress toda requisição, por endereço do cliente, antes da autenticação
 * @param anonymous requisições sem chamador autenticado, por endereço do cliente
 * @param signIn inícios de entrada pelo navegador, por endereço do cliente
 * @param person requisições de quem entrou, por pessoa
 * @param servicePrincipal requisições de um cliente de integração, por service principal
 * @param organizationCreation organizações criadas, por pessoa
 * @param invitationCreation convites criados, por pessoa
 * @param invitationAcceptance tentativas de aceite de convite, por pessoa
 * @param paymentCreation contratações iniciadas, por pessoa
 * @param cardAuthentication autenticações de cartão abertas no provedor de pagamento, por pessoa
 */
@ConfigurationProperties("nexus.rate-limit")
record RateLimitSettings(
    boolean enabled,
    int maxTrackedKeys,
    RateLimit clientAddress,
    RateLimit anonymous,
    RateLimit signIn,
    RateLimit person,
    RateLimit servicePrincipal,
    RateLimit organizationCreation,
    RateLimit invitationCreation,
    RateLimit invitationAcceptance,
    RateLimit paymentCreation,
    RateLimit cardAuthentication) {

  RateLimitSettings {
    if (maxTrackedKeys < 1) {
      throw new IllegalArgumentException("max-tracked-keys must be at least 1");
    }
    Objects.requireNonNull(clientAddress, "client-address");
    Objects.requireNonNull(anonymous, "anonymous");
    Objects.requireNonNull(signIn, "sign-in");
    Objects.requireNonNull(person, "person");
    Objects.requireNonNull(servicePrincipal, "service-principal");
    Objects.requireNonNull(organizationCreation, "organization-creation");
    Objects.requireNonNull(invitationCreation, "invitation-creation");
    Objects.requireNonNull(invitationAcceptance, "invitation-acceptance");
    Objects.requireNonNull(paymentCreation, "payment-creation");
    Objects.requireNonNull(cardAuthentication, "card-authentication");
  }
}
