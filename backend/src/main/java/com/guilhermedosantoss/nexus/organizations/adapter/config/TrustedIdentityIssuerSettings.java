package com.guilhermedosantoss.nexus.organizations.adapter.config;

import com.guilhermedosantoss.nexus.organizations.application.port.TrustedIdentityIssuers;
import java.util.List;
import java.util.Objects;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Os provedores de identidade cujos principais podem ser registrados ({@code nexus.identity}).
 *
 * <p>Em {@code application.yaml}, é ligado à mesma {@code NEXUS_OIDC_ISSUER_URI} que fixa o {@code
 * iss} de todo token, para a validação de tokens e o registro não poderem discordar. É uma lista
 * porque o registro de cliente do BFF ({@code IAM-02}) poderia, em princípio, ficar em outro realm;
 * hoje ela tem exatamente um emissor.
 *
 * <p>A comparação é pela string exata, como o OpenID Connect compara emissores: uma barra no fim ou
 * uma letra maiúscula fazem outro emissor. Uma lista vazia é recusada na subida: ela faria todo
 * registro falhar em execução, em vez de falhar a implantação.
 *
 * @param trustedIssuers os emissores configurados, exatamente como os tokens os levam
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
