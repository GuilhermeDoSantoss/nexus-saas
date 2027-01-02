package com.guilhermedosantoss.nexus.bootstrap.security;

import java.util.Objects;
import org.springframework.http.HttpMethod;

/**
 * Uma operação da API de integração e o único scope que ela exige.
 *
 * <p>O método faz parte da regra de propósito: um scope de leitura nunca pode abrir uma escrita no
 * mesmo caminho. O padrão tem de ficar sob {@code /api/v1/}, a única superfície cuja cadeia avalia
 * estas regras; um padrão em outro lugar não protegeria nada, em silêncio.
 *
 * @param method o método HTTP da operação
 * @param pathPattern um {@code PathPattern} do Spring (a sintaxe que o Spring Security 7 usa, como
 *     {@code /api/v1/organizations/{tenantId}/projects}) sob {@code /api/v1/}
 * @param requiredScope a capacidade que o token precisa levar
 */
public record IntegrationRoute(
    HttpMethod method, String pathPattern, IntegrationScope requiredScope) {

  static final String API_PREFIX = "/api/v1/";

  /**
   * Valida a regra.
   *
   * @throws NullPointerException se algum componente for nulo
   * @throws IllegalArgumentException se o padrão estiver fora da API de integração
   */
  public IntegrationRoute {
    Objects.requireNonNull(method, "method");
    Objects.requireNonNull(pathPattern, "pathPattern");
    Objects.requireNonNull(requiredScope, "requiredScope");
    if (!pathPattern.startsWith(API_PREFIX) || pathPattern.length() == API_PREFIX.length()) {
      throw new IllegalArgumentException("Integration routes live under " + API_PREFIX);
    }
  }
}
