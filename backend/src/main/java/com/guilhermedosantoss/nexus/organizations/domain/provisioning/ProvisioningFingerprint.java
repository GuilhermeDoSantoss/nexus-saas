package com.guilhermedosantoss.nexus.organizations.domain.provisioning;

import com.guilhermedosantoss.nexus.organizations.domain.organization.OrganizationName;
import com.guilhermedosantoss.nexus.organizations.domain.organization.OrganizationSlug;
import com.guilhermedosantoss.nexus.shared.domain.idempotency.RequestFingerprint;
import java.util.Objects;

/**
 * A forma canônica de uma requisição de criação: o slug normalizado e o nome normalizado.
 *
 * <p>A normalização acontece antes, em {@link OrganizationName} e {@link OrganizationSlug}, então
 * duas requisições que criam a mesma organização (espaços a mais, slug em maiúsculas) têm a mesma
 * impressão digital, e duas que criariam organizações diferentes nunca têm. Mudar a forma, a ordem
 * ou a versão muda o hash de toda requisição já gravada: um cliente que repetisse uma delas ouviria
 * que reutilizou a chave.
 */
public final class ProvisioningFingerprint {

  private static final String FORM = "organization.create:v1";

  private ProvisioningFingerprint() {}

  /** A impressão digital da criação de uma organização com este nome e slug. */
  public static RequestFingerprint of(OrganizationName name, OrganizationSlug slug) {
    Objects.requireNonNull(name, "name");
    Objects.requireNonNull(slug, "slug");
    return RequestFingerprint.of(FORM, slug.value(), name.value());
  }
}
