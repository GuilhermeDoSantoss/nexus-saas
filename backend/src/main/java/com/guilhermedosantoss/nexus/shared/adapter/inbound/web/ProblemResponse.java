package com.guilhermedosantoss.nexus.shared.adapter.inbound.web;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Repeatable;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Declares, on a method of an {@code *API} interface, the error codes the route itself can answer
 * with one HTTP status (API-03). The OpenAPI contract is generated from these declarations: each
 * status becomes one {@code application/problem+json} response listing its codes, with one example
 * per code.
 *
 * <p>Only what is particular to the route goes here. The answers every route shares are added by
 * the contract's customizer from what the route is: authentication (401), CSRF for a change (403
 * {@code auth.csrf_rejected}), the organization of the path (404 {@code tenant.not_found}, 403
 * {@code tenant.suspended}), malformed requests and an unavailable database.
 *
 * <p>Every code must exist in {@code docs/api/ERROR_CATALOG.md} with this status; the contract test
 * fails otherwise, so the published contract can never name a code the API does not have.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
@Repeatable(ProblemResponses.class)
public @interface ProblemResponse {

  /** The HTTP status, e.g. {@code 409}. */
  int status();

  /** The stable codes answered with that status, e.g. {@code organization.last_owner}. */
  String[] codes();
}
