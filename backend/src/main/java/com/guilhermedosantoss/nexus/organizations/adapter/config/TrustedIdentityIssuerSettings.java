package com.guilhermedosantoss.nexus.organizations.adapter.config;

import com.guilhermedosantoss.nexus.organizations.application.port.TrustedIdentityIssuers;
import java.util.List;
import java.util.Objects;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * The identity providers whose principals may be registered ({@code nexus.identity}).
 *
 * <p>Bound in {@code application.yaml} to the same {@code NEXUS_OIDC_ISSUER_URI} that pins the
 * {@code iss} of every token, so token validation and registration cannot disagree. A list, because
 * the BFF client registration of {@code IAM-02} could in principle sit on another realm; today it
 * holds exactly one issuer.
 *
 * <p>Comparison is by exact string, like OpenID Connect compares issuers: a trailing slash or a
 * different case is a different issuer. An empty list is refused at startup: it would make every
 * registration fail at run time instead of failing the deployment.
 *
 * @param trustedIssuers the configured issuers, exactly as tokens carry them
 */
@ConfigurationProperties("nexus.identity")
record TrustedIdentityIssuerSettings(List<String> trustedIssuers)
    implements TrustedIdentityIssuers {

  TrustedIdentityIssuerSettings {
    Objects.requireNonNull(trustedIssuers, "nexus.identity.trusted-issuers");
    if (trustedIssuers.isEmpty() || trustedIssuers.stream().anyMatch(String::isBlank)) {
      throw new IllegalArgumentException("nexus.identity.trusted-issuers must not be empty");
    }
    trustedIssuers = List.copyOf(trustedIssuers);
  }

  @Override
  public boolean trusts(String issuer) {
    return trustedIssuers.contains(issuer);
  }
}
