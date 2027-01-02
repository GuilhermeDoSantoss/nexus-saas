package com.guilhermedosantoss.nexus.testsupport;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

/**
 * Lê, para os testes, arquivos que ficam fora do projeto do backend (compose.yaml, Dockerfile,
 * scripts de infraestrutura, documentos publicados).
 *
 * <p>O build passa duas propriedades de sistema para os testes nunca dependerem do diretório de
 * trabalho da JVM de teste: a raiz do repositório e a lista de arquivos que a tarefa de teste em
 * execução declarou como entradas.
 *
 * <p>Essa lista é cobrada, não é um aviso. O Gradle decide se uma tarefa de teste precisa rodar de
 * novo comparando as entradas declaradas dela, e o cache do build devolve um resultado guardado
 * pela mesma regra. Um arquivo lido aqui sem ser declarado é invisível para os dois: ele pode
 * mudar, e a tarefa continua dada como atualizada, sem que o teste que o lê seja executado. Recusar
 * um caminho não declarado transforma esse enfraquecimento silencioso do gate num teste que falha,
 * com uma mensagem que diz como corrigir. Tirar a conferência não quebra teste nenhum hoje; tira a
 * proteção do próximo arquivo que alguém começar a ler.
 */
public final class RepositoryFiles {

  private static final String ROOT_PROPERTY = "nexus.repository-root";
  private static final String DECLARED_INPUTS_PROPERTY = "nexus.repository-inputs";
  private static final String BUILD_SCRIPT = "backend/build.gradle.kts";

  private RepositoryFiles() {}

  /**
   * Os caminhos relativos que a tarefa de teste em execução declarou como entradas, na ordem da
   * declaração.
   */
  public static List<String> declaredInputs() {
    return Arrays.stream(requiredProperty(DECLARED_INPUTS_PROPERTY).split(","))
        .map(String::strip)
        .filter(path -> !path.isEmpty())
        .toList();
  }

  /**
   * Devolve o caminho absoluto de um arquivo do repositório que a tarefa de teste em execução
   * declarou como entrada.
   *
   * <p>O caminho tem de ser escrito exatamente como é declarado no script de build. A declaração é
   * conferida antes do sistema de arquivos de propósito: um arquivo que existe, mas não foi
   * declarado, é o caso que importa, e não pode ser relatado como arquivo ausente.
   *
   * @throws IllegalStateException se o caminho não foi declarado, ou se foi, mas não é um arquivo
   *     comum
   */
  public static Path resolve(String relativePath) {
    if (!declaredInputs().contains(relativePath)) {
      throw new IllegalStateException(
          ("Repository file '%s' is not a declared input of this test task. Add it to the"
                  + " readsRepositoryFiles(...) call of the task in %s; otherwise the file can"
                  + " change while Gradle still reports the task as up to date.")
              .formatted(relativePath, BUILD_SCRIPT));
    }
    Path path = Path.of(requiredProperty(ROOT_PROPERTY)).resolve(relativePath);
    if (!Files.isRegularFile(path)) {
      throw new IllegalStateException("Expected repository file is missing: " + path);
    }
    return path;
  }

  public static String read(String relativePath) {
    try {
      return Files.readString(resolve(relativePath));
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private static String requiredProperty(String name) {
    String value = System.getProperty(name);
    if (value == null || value.isBlank()) {
      throw new IllegalStateException(
          "System property '" + name + "' is not set; run the tests through Gradle");
    }
    return value;
  }
}
