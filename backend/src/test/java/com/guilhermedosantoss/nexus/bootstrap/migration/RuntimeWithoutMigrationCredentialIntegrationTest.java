package com.guilhermedosantoss.nexus.bootstrap.migration;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import javax.sql.DataSource;
import liquibase.integration.spring.SpringLiquibase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.core.env.Environment;

/**
 * A aplicação em execução só tem a credencial de runtime ({@code GOV-36}): não tem credencial de
 * migração, não roda migration nenhuma, e o único login de banco dela é a role de runtime. O schema
 * em que roda foi migrado pelo código do próprio job de migração antes de o contexto iniciar, e a
 * conferência de início o aceitou.
 */
@IntegrationTest
class RuntimeWithoutMigrationCredentialIntegrationTest {

  @Autowired private Environment environment;
  @Autowired private ApplicationContext context;
  @Autowired private DataSource dataSource;

  @Test
  void theApplicationHasNoMigrationCredentialAndRunsNoMigration() throws SQLException {
    assertThat(environment.getProperty("NEXUS_DB_MIGRATOR_PASSWORD")).isNull();
    assertThat(environment.getProperty("spring.liquibase.password")).isNull();
    assertThat(environment.getProperty("spring.liquibase.enabled")).isEqualTo("false");
    assertThat(context.getBeansOfType(SpringLiquibase.class)).isEmpty();
    assertThat(context.getBeansOfType(SchemaCurrencyCheck.class)).hasSize(1);
    try (Connection connection = dataSource.getConnection();
        Statement statement = connection.createStatement();
        ResultSet row = statement.executeQuery("select session_user")) {
      row.next();
      assertThat(row.getString(1)).isEqualTo("nexus_app");
    }
  }
}
