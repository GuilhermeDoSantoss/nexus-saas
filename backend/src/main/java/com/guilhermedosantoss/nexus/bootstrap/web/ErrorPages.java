package com.guilhermedosantoss.nexus.bootstrap.web;

import java.nio.charset.StandardCharsets;
import java.util.EnumMap;
import java.util.Map;
import java.util.function.Function;
import org.springframework.web.util.HtmlUtils;

/**
 * The documents of {@link ErrorPage}, read once at startup and kept in memory.
 *
 * <p>In memory for a stronger reason than the pages of the catalog: these are sent when something
 * is already wrong, so sending one must depend on nothing that could fail too, such as the file
 * system. A missing document stops the application at startup, not in the middle of an outage.
 */
public final class ErrorPages {

  /**
   * Where a document wants the support code, written like this in the HTML source of the frontend
   * project. A document without it simply does not show one.
   */
  static final String SUPPORT_CODE_MARK = "{{supportCode}}";

  private final Map<ErrorPage, String> documents = new EnumMap<>(ErrorPage.class);

  /**
   * Reads every document of the catalog.
   *
   * @param reader gives the built document of a file name, UTF-8, and fails when it is not in the
   *     build
   */
  public ErrorPages(Function<String, byte[]> reader) {
    for (ErrorPage page : ErrorPage.values()) {
      documents.put(page, new String(reader.apply(page.file()), StandardCharsets.UTF_8));
    }
  }

  /**
   * The document of a page, ready to be sent.
   *
   * @param page which one
   * @param supportCode correlation id of the request, the only thing about it that is written into
   *     the document. Its alphabet has no character HTML gives a meaning to; it is escaped anyway,
   *     so that loosening that alphabet one day cannot turn a header into markup
   * @return the HTML document, UTF-8
   */
  public byte[] document(ErrorPage page, String supportCode) {
    return documents
        .get(page)
        .replace(SUPPORT_CODE_MARK, HtmlUtils.htmlEscape(supportCode, "UTF-8"))
        .getBytes(StandardCharsets.UTF_8);
  }
}
