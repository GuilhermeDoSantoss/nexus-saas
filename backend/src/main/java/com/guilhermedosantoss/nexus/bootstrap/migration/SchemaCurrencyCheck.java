package com.guilhermedosantoss.nexus.bootstrap.migration;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import liquibase.Scope;
import liquibase.changelog.ChangeLogParameters;
import liquibase.changelog.ChangeSet;
import liquibase.changelog.DatabaseChangeLog;
import liquibase.parser.ChangeLogParserFactory;
import liquibase.resource.ClassLoaderResourceAccessor;
import liquibase.resource.ResourceAccessor;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Recusa subir a aplicação sobre um schema de banco mais antigo do que o código ({@code GOV-36}).
 *
 * <p>As migrações rodam num job à parte, antes da aplicação. Se esse job falhasse, fosse pulado ou
 * aplicasse um changelog mais antigo, a aplicação atenderia sobre um schema para o qual não foi
 * escrita. Na subida, antes de o contexto ficar pronto e antes de qualquer requisição, esta
 * conferência lê os identificadores de changeset do changelog empacotado com a aplicação e pergunta
 * ao banco, por {@code lookup.missing_changesets}, quais deles não estão aplicados. Qualquer
 * resposta interrompe a subida com a quantidade e os primeiros identificadores; o banco nunca é
 * alterado daqui.
 *
 * <p>A role de execução não lê o histórico de migração; a função de consulta só devolve
 * identificadores que a aplicação já tem. Um schema à frente do código (um changeset mais novo
 * aplicado) não é recusado: as migrações, que só avançam, são escritas para a versão anterior
 * continuar funcionando durante uma implantação.
 */
@Component
final class SchemaCurrencyCheck implements InitializingBean {

  private static final int SHOWN = 5;

  private final JdbcClient jdbc;

  SchemaCurrencyCheck(JdbcClient jdbc) {
    this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
  }

  @Override
  public void afterPropertiesSet() {
    List<String> missing = missing(expectedChangesets());
    if (!missing.isEmpty()) {
      throw new IllegalStateException(
          "The database schema is behind the application: %d changeset(s) not applied, for example %s. Run the migration job first."
              .formatted(missing.size(), missing.subList(0, Math.min(SHOWN, missing.size()))));
    }
  }

  /** Quais de {@code expected} ({@code id::author}) não estão aplicados. */
  List<String> missing(List<String> expected) {
    return jdbc.sql("select * from lookup.missing_changesets(?::text[])")
        .param(expected.toArray(String[]::new))
        .query(String.class)
        .list();
  }

  /** Os identificadores de todo changeset do changelog empacotado, como {@code id::author}. */
  static List<String> expectedChangesets() {
    ResourceAccessor resources = new ClassLoaderResourceAccessor();
    try {
      return Scope.child(
          Map.of(Scope.Attr.resourceAccessor.name(), (Object) resources),
          () -> {
            DatabaseChangeLog changelog =
                ChangeLogParserFactory.getInstance()
                    .getParser(DatabaseMigrations.CHANGELOG, resources)
                    .parse(DatabaseMigrations.CHANGELOG, new ChangeLogParameters(), resources);
            return changelog.getChangeSets().stream().map(SchemaCurrencyCheck::key).toList();
          });
    } catch (Exception failure) {
      throw new IllegalStateException("The packaged changelog cannot be read", failure);
    }
  }

  private static String key(ChangeSet changeSet) {
    return changeSet.getId() + "::" + changeSet.getAuthor();
  }
}
