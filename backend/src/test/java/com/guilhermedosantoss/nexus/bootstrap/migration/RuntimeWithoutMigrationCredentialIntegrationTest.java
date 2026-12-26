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
 * The running application holds the runtime credential only ({@code GOV-36}): it has no migration
 * credential, runs no migration, and its only database login is the runtime role. The schema it
 * runs on was migrated by the migration job's own code before the context started, and the startup
 * check accepted it.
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
