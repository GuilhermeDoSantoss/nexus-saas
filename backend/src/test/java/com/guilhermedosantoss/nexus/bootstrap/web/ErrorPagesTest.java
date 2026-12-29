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

/** The documents of a refusal: read once, filled in with the support code and nothing else. */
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
   * The filter that issues the id refuses these characters, so this cannot happen today. The test
   * holds the second barrier: whatever reaches the document is text, never markup.
   */
  @Test
  void theSupportCodeIsNeverMarkup() {
    ErrorPages pages = pagesWith("<code>{{supportCode}}</code>");

    assertThat(text(pages, ErrorPage.UNAVAILABLE, "<img src=x onerror=\"a('b')\">&"))
        .isEqualTo("<code>&lt;img src=x onerror=&quot;a(&#39;b&#39;)&quot;&gt;&amp;</code>");
  }

  /**
   * The mark is a contract between two projects: the frontend writes it and this class looks for
   * it. Read from the real documents, because the tests of the delivery use a fixture and would not
   * notice a page that stopped offering the code.
   */
  @ParameterizedTest
  @CsvSource({"NOT_FOUND,0", "SIGN_IN_FAILED,1", "UNAVAILABLE,1"})
  void theRealDocumentsCarryTheMarkWhereTheCodeHelps(ErrorPage page, int marks) {
    String document = RepositoryFiles.read("frontend/" + page.file());

    assertThat(document.split(java.util.regex.Pattern.quote(ErrorPages.SUPPORT_CODE_MARK), -1))
        .hasSize(marks + 1);
  }

  /** A refusal has no address: nothing in either catalog may turn one into a page. */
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
