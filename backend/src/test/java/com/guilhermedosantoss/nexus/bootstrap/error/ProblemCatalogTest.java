package com.guilhermedosantoss.nexus.bootstrap.error;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.testsupport.RepositoryFiles;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.http.HttpStatus;

/**
 * Teste de contrato do catálogo de erros: o status de cada categoria de negócio, a unicidade dos
 * identificadores e a concordância entre o código e a documentação publicada.
 */
class ProblemCatalogTest {

  private static final String CATALOG_DOCUMENT = "docs/api/ERROR_CATALOG.md";

  /**
   * A correspondência em que os integradores confiam, escrita por extenso para que mudá-la exija
   * mudar um teste.
   */
  private static final Map<ErrorCategory, HttpStatus> DOCUMENTED_STATUS =
      Map.of(
          ErrorCategory.INVALID_INPUT, HttpStatus.BAD_REQUEST,
          ErrorCategory.ACCESS_DENIED, HttpStatus.FORBIDDEN,
          ErrorCategory.NOT_FOUND, HttpStatus.NOT_FOUND,
          ErrorCategory.CONFLICT, HttpStatus.CONFLICT,
          ErrorCategory.PRECONDITION_FAILED, HttpStatus.PRECONDITION_FAILED,
          ErrorCategory.PRECONDITION_REQUIRED, HttpStatus.PRECONDITION_REQUIRED,
          ErrorCategory.RULE_VIOLATION, HttpStatus.UNPROCESSABLE_CONTENT,
          ErrorCategory.DEPENDENCY_UNAVAILABLE, HttpStatus.SERVICE_UNAVAILABLE);

  @ParameterizedTest
  @EnumSource(ErrorCategory.class)
  void everyBusinessCategoryHasItsDocumentedStatus(ErrorCategory category) {
    assertThat(ProblemType.of(category).status()).isEqualTo(DOCUMENTED_STATUS.get(category));
  }

  @Test
  void problemTypeIdentifiersAreUniqueRelativeReferences() {
    List<String> uris = Arrays.stream(ProblemType.values()).map(t -> t.uri().toString()).toList();

    assertThat(uris).doesNotHaveDuplicates().allMatch(uri -> uri.matches("/problems/[a-z-]+"));
  }

  @Test
  void platformErrorCodesAreUnique() {
    List<String> codes =
        Arrays.stream(PlatformError.values()).map(error -> error.code().value()).toList();

    assertThat(codes).doesNotHaveDuplicates();
  }

  /**
   * Um status sem mais nada, relatado pelo contêiner, nunca pode ser promovido a algo mais
   * específico do que é, e um erro desconhecido do servidor nunca pode ser relatado como algo a
   * repetir.
   */
  @Test
  void bareStatusCodesAreClassifiedConservatively() {
    assertThat(PlatformError.ofStatus(HttpStatus.NOT_FOUND))
        .isEqualTo(PlatformError.ROUTE_NOT_FOUND);
    assertThat(PlatformError.ofStatus(HttpStatus.BAD_REQUEST))
        .isEqualTo(PlatformError.REQUEST_REJECTED);
    assertThat(PlatformError.ofStatus(HttpStatus.REQUEST_HEADER_FIELDS_TOO_LARGE))
        .isEqualTo(PlatformError.REQUEST_REJECTED);
    // O 413 do próprio contêiner (um formulário acima do limite dele) significa o mesmo que o da
    // aplicação.
    assertThat(PlatformError.ofStatus(HttpStatus.CONTENT_TOO_LARGE))
        .isEqualTo(PlatformError.BODY_TOO_LARGE);
    assertThat(PlatformError.ofStatus(HttpStatus.BAD_GATEWAY))
        .isEqualTo(PlatformError.INTERNAL_ERROR);
    assertThat(PlatformError.ofStatus(HttpStatus.SERVICE_UNAVAILABLE))
        .isEqualTo(PlatformError.DEPENDENCY_UNAVAILABLE);
  }

  /**
   * O documento do catálogo é o que os integradores leem. Todo tipo de problema e todo código da
   * plataforma têm de estar lá, com o mesmo status e título, e o documento não pode listar um tipo
   * que a aplicação não produz.
   */
  @Test
  void publishedCatalogMatchesTheCode() {
    String document = RepositoryFiles.read(CATALOG_DOCUMENT);

    for (ProblemType type : ProblemType.values()) {
      String row =
          "| `%s` | %s | `%d` |".formatted(type.uri(), type.title(), type.status().value());
      assertThat(document).as("problem type row").contains(row);
    }
    for (PlatformError error : PlatformError.values()) {
      String row =
          "| `%s` | `%s` | `%d` |"
              .formatted(error.code(), error.type().uri(), error.type().status().value());
      assertThat(document).as("platform error row").contains(row);
    }

    Matcher documented = Pattern.compile("`(/problems/[a-z-]+)`").matcher(document);
    List<String> known = Arrays.stream(ProblemType.values()).map(t -> t.uri().toString()).toList();
    assertThat(documented.results().map(match -> match.group(1)).collect(Collectors.toSet()))
        .as("types named in the document")
        .isSubsetOf(known);
  }
}
