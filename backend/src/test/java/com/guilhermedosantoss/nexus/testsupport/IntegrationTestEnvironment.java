package com.guilhermedosantoss.nexus.testsupport;

import org.springframework.boot.test.util.TestPropertyValues;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;

/**
 * Fornece o ambiente de que um contexto de teste de integração precisa, com os mesmos nomes de
 * variável que um operador define numa implantação real. Nada da configuração de produção é
 * contornado: a aplicação resolve os placeholders dela exatamente como fora dos testes. Como em
 * produção, a aplicação recebe só a credencial de runtime: o banco compartilhado foi migrado antes
 * pelo próprio código do job de migração ({@link PostgresTestDatabase}), nunca pela aplicação
 * (GOV-36).
 */
final class IntegrationTestEnvironment
    implements ApplicationContextInitializer<ConfigurableApplicationContext> {

  @Override
  public void initialize(ConfigurableApplicationContext applicationContext) {
    PostgresTestDatabase database = PostgresTestDatabase.shared();
    TestIdentityProvider identityProvider = TestIdentityProvider.shared();

    TestPropertyValues.of(
            "NEXUS_DB_URL=" + database.jdbcUrl(),
            "NEXUS_DB_APP_USERNAME=" + PostgresTestDatabase.RUNTIME_ROLE,
            "NEXUS_DB_APP_PASSWORD=" + database.runtimePassword(),
            "NEXUS_OIDC_ISSUER_URI=" + TestIdentityProvider.ISSUER,
            "NEXUS_OIDC_JWK_SET_URI=" + identityProvider.jwkSetUri(),
            "NEXUS_OIDC_TOKEN_URI=" + identityProvider.tokenUri(),
            "NEXUS_BFF_CLIENT_SECRET=" + TestIdentityProvider.BFF_CLIENT_SECRET,
            // Nunca é resolvida: o teste faz o papel do navegador e chama a aplicação diretamente.
            // A URI de redirecionamento só precisa ser a mesma nas requisições de autorização e de
            // token.
            "NEXUS_PUBLIC_BASE_URL=" + BrowserSession.PUBLIC_BASE_URL,
            // Substitui a saída do build da interface (src/test/resources/web-fixture), para as
            // suítes do backend não dependerem do Node. Como numa implantação, a aplicação lê as
            // páginas de onde esta variável apontar.
            "NEXUS_WEB_ROOT=classpath:/web-fixture/")
        .applyTo(applicationContext);
  }
}
