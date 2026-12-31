package com.guilhermedosantoss.nexus.testsupport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import java.nio.file.Path;
import org.junit.jupiter.api.Test;

/**
 * Guarda a regra que deixa o build confiar num resultado de teste que ele não acabou de produzir:
 * um teste só pode ler um arquivo do repositório que a tarefa dele declare como entrada.
 *
 * <p>Sem a regra, um teste de contrato pode deixar de proteger qualquer coisa sem nunca falhar. O
 * do catálogo de erros, por exemplo, compara o código com um documento em Markdown; enquanto o
 * documento não era uma entrada declarada, editá-lo deixava a tarefa dada como em dia, e a
 * comparação nunca mais era executada.
 */
class RepositoryFilesTest {

  private static final String DECLARED_FILE = "versions.lock";

  /** Existe na raiz do repositório, e nenhum teste o lê, de propósito. */
  private static final String UNDECLARED_FILE = "CLAUDE.md";

  @Test
  void aDeclaredFileIsRead() {
    assertThat(RepositoryFiles.read(DECLARED_FILE)).isNotBlank();
  }

  /**
   * A recusa precisa vir da conferência da declaração, e não da falta do arquivo: o caso perigoso é
   * justamente o de um arquivo que está lá, pode ser lido e é invisível para o build.
   */
  @Test
  void anExistingFileThatTheTaskDoesNotDeclareIsRejected() {
    assertThat(Path.of(System.getProperty("nexus.repository-root"), UNDECLARED_FILE))
        .isRegularFile();

    assertThatIllegalStateException()
        .isThrownBy(() -> RepositoryFiles.resolve(UNDECLARED_FILE))
        .withMessageContaining(UNDECLARED_FILE)
        .withMessageContaining("not a declared input")
        .withMessageContaining("backend/build.gradle.kts");
  }

  /**
   * O Gradle aceita uma entrada declarada que não existe, então um arquivo renomeado sem mudar o
   * script do build deixaria uma declaração morta, que não protege nada.
   */
  @Test
  void everyDeclaredInputExists() {
    assertThat(RepositoryFiles.declaredInputs())
        .isNotEmpty()
        .allSatisfy(path -> assertThat(RepositoryFiles.resolve(path)).isRegularFile());
  }
}
