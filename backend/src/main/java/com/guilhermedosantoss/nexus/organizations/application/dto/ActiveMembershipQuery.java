package com.guilhermedosantoss.nexus.organizations.application.dto;

import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.Objects;

/**
 * Pergunta se um principal autenticado tem uma membership ativa numa organização.
 *
 * <p>O principal é nomeado pelo emissor e pelo subject porque são os argumentos da consulta
 * restrita (ADR-013). Quem chama tem de tirá-los de um token que a aplicação validou, nunca de
 * dados do cliente: o banco não sabe dizer quem pergunta, então esta precondição é de quem chama
 * (ver {@code TenantAccessResolver}).
 *
 * <p>O {@link #toString()} omite o subject, que identifica uma pessoa no provedor de identidade.
 *
 * @param issuer o emissor do token validado
 * @param subject o subject do token validado
 * @param tenantId a organização que a requisição nomeia
 */
public record ActiveMembershipQuery(String issuer, String subject, TenantId tenantId) {

  /**
   * Recusa uma consulta incompleta.
   *
   * @throws NullPointerException se algum componente for nulo
   */
  public ActiveMembershipQuery {
    Objects.requireNonNull(issuer, "issuer");
    Objects.requireNonNull(subject, "subject");
    Objects.requireNonNull(tenantId, "tenantId");
  }

  @Override
  public String toString() {
    return "ActiveMembershipQuery[issuer=" + issuer + ", tenantId=" + tenantId + "]";
  }
}
