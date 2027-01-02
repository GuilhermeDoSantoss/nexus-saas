package com.guilhermedosantoss.nexus.shared.adapter.inbound.web;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Repeatable;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Declara, num método de uma interface {@code *API}, os códigos de erro que a própria rota pode
 * responder com um status HTTP (API-03). O contrato OpenAPI é gerado destas declarações: cada
 * status vira uma resposta {@code application/problem+json} que lista os códigos dele, com um
 * exemplo por código.
 *
 * <p>Só entra aqui o que é particular da rota. As respostas comuns a todas são acrescentadas pelo
 * customizador do contrato, a partir do que a rota é: autenticação (401), CSRF numa escrita (403
 * {@code auth.csrf_rejected}), a organização do caminho (404 {@code tenant.not_found}, 403 {@code
 * tenant.suspended}), requisições malformadas e banco indisponível.
 *
 * <p>Todo código precisa existir em {@code docs/api/ERROR_CATALOG.md} com este status; do
 * contrário, o teste de contrato falha, então o contrato publicado nunca cita um código que a API
 * não tem.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
@Repeatable(ProblemResponses.class)
public @interface ProblemResponse {

  /** O status HTTP, por exemplo {@code 409}. */
  int status();

  /**
   * Os códigos estáveis respondidos com esse status, por exemplo {@code organization.last_owner}.
   */
  String[] codes();
}
