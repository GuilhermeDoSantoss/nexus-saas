package com.guilhermedosantoss.nexus.bootstrap.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import com.guilhermedosantoss.nexus.testsupport.RepositoryFiles;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

/** Os documentos de uma recusa: lidos uma vez, preenchidos com o código de suporte e mais nada. */
class ErrorPagesTest {

  private static final String CODE = "0f8fad5b-d9cb-469f-a165-70867728950e";

  @Test
  void everyDocumentIsReadOnceAtStartup() {
    List<String> read = new ArrayList<>();
    ErrorPages pages =
        new ErrorPages(file -> {
          read.add(file);
          return file.getBytes(StandardCharsets.UTF_8);
        });

    for (ErrorPage page : ErrorPage.values()) {
      assertThat(text(pages, page, CODE)).isEqualTo(page.file());
      pages.document(page, CODE);
    }

    assertThat(read).containsExactly("not-found.html", "sign-in-failed.html", "unavailable.html");
  }

  @Test
  void aDocumentThatIsNotInTheBuildStopsTheStartup() {
    assertThatIllegalStateException()
        .isThrownBy(() ->
            new ErrorPages(file -> {
              throw new IllegalStateException("missing " + file);
            }))
        .withMessage("missing not-found.html");
  }

  @Test
  void theSupportCodeReplacesTheMarkAndTheRestIsUntouched() {
    ErrorPages pages = pagesWith("<p>Código: <code>{{supportCode}}</code></p>");

    assertThat(text(pages, ErrorPage.UNAVAILABLE, CODE))
        .isEqualTo("<p>Código: <code>" + CODE + "</code></p>");
  }

  /**
   * O filtro que emite o identificador recusa estes caracteres, então isto não pode acontecer hoje.
   * O teste segura a segunda barreira: o que chega ao documento é texto, nunca marcação.
   */
  @Test
  void theSupportCodeIsNeverMarkup() {
    ErrorPages pages = pagesWith("<code>{{supportCode}}</code>");

    assertThat(text(pages, ErrorPage.UNAVAILABLE, "<img src=x onerror=\"a('b')\">&"))
        .isEqualTo("<code>&lt;img src=x onerror=&quot;a(&#39;b&#39;)&quot;&gt;&amp;</code>");
  }

  /**
   * A marca é um contrato entre dois projetos: a interface a escreve, e esta classe a procura. É
   * lida dos documentos de verdade, porque os testes da entrega usam um exemplo e não notariam uma
   * página que deixou de oferecer o código.
   */
  @ParameterizedTest
  @CsvSource({"NOT_FOUND,0", "SIGN_IN_FAILED,1", "UNAVAILABLE,1"})
  void theRealDocumentsCarryTheMarkWhereTheCodeHelps(ErrorPage page, int marks) {
    String document = RepositoryFiles.read("frontend/" + page.file());

    assertThat(document.split(java.util.regex.Pattern.quote(ErrorPages.SUPPORT_CODE_MARK), -1))
        .hasSize(marks + 1);
  }

  /**
   * Uma recusa não tem endereço: nada em nenhum dos dois catálogos pode transformar uma numa
   * página.
   */
  @ParameterizedTest
  @EnumSource(ErrorPage.class)
  void anErrorDocumentIsNotAPageOfTheCatalog(ErrorPage page) {
    assertThat(StaticPage.values()).extracting(StaticPage::file).doesNotContain(page.file());
  }

  private static ErrorPages pagesWith(String document) {
    return new ErrorPages(file -> document.getBytes(StandardCharsets.UTF_8));
  }

  private static String text(ErrorPages pages, ErrorPage page, String code) {
    return new String(pages.document(page, code), StandardCharsets.UTF_8);
  }
}
