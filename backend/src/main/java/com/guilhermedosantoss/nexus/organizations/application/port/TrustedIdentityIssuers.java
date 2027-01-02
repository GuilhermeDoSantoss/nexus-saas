package com.guilhermedosantoss.nexus.organizations.application.port;

/**
 * Porta de saída: os provedores de identidade cujos principais podem virar identidades.
 *
 * <p>Por que o caso de uso pergunta, se o Spring Security já validou o token: é defesa em
 * profundidade na fronteira dos dados. O registro é a única forma de um principal entrar nos dados
 * da plataforma, e quem passasse um emissor do lugar errado (um cabeçalho, um segundo registro de
 * cliente, um auxiliar de teste esquecido em produção) criaria identidades de um provedor que
 * ninguém configurou. A resposta vem da mesma configuração da validação de tokens, então as duas
 * não podem se afastar.
 */
public interface TrustedIdentityIssuers {

  /** Se principais de {@code issuer}, comparado como string exata, podem ser registrados. */
  boolean trusts(String issuer);
}
