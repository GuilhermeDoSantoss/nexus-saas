package com.guilhermedosantoss.nexus.bootstrap.migration;

import java.util.Map;
import java.util.function.Consumer;

/**
 * O job de migração: um processo de vida curta que aplica o changelog e termina, rodado antes de a
 * aplicação subir (o serviço {@code migrate} do Compose; um init container ou um passo de release
 * em outros ambientes). O status de saída é 0 quando todo changeset está aplicado e 1 nos demais
 * casos, para a plataforma poder impedir a aplicação de subir depois de uma migração que falhou.
 *
 * <p>Lê as mesmas variáveis que quem opera define para o banco: {@code NEXUS_DB_URL}, {@code
 * NEXUS_DB_MIGRATOR_USERNAME} (padrão {@code nexus_migrator}) e {@code NEXUS_DB_MIGRATOR_PASSWORD}.
 * Imprime uma linha por desfecho, e nunca a senha.
 */
public final class DatabaseMigrationJob {

  private DatabaseMigrationJob() {}

  public static void main(String[] args) {
    System.exit(run(System.getenv(), System.out::println, System.err::println));
  }

  /**
   * Roda o job com {@code environment} e devolve o status de saída.
   *
   * @param out onde o desfecho é escrito
   * @param err onde uma falha é escrita
   */
  static int run(Map<String, String> environment, Consumer<String> out, Consumer<String> err) {
    String url = environment.get("NEXUS_DB_URL");
    String user = environment.getOrDefault("NEXUS_DB_MIGRATOR_USERNAME", "nexus_migrator");
    String password = environment.get("NEXUS_DB_MIGRATOR_PASSWORD");
    if (isBlank(url) || isBlank(user) || isBlank(password)) {
      err.accept(
          "migration job: NEXUS_DB_URL, NEXUS_DB_MIGRATOR_USERNAME and NEXUS_DB_MIGRATOR_PASSWORD"
              + " must be set");
      return 1;
    }
    try {
      DatabaseMigrations.Outcome outcome =
          DatabaseMigrations.apply(url, user, password, DatabaseMigrations.CHANGELOG);
      out.accept(
          "migration job: applied %d changeset(s); %d recorded"
              .formatted(outcome.applied(), outcome.recorded()));
      return 0;
    } catch (DatabaseMigrations.MigrationFailedException failure) {
      err.accept("migration job: " + failure.getMessage());
      return 1;
    }
  }

  private static boolean isBlank(String value) {
    return value == null || value.isBlank();
  }
}
