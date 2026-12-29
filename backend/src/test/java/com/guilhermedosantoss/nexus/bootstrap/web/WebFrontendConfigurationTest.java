package com.guilhermedosantoss.nexus.bootstrap.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.servlet.handler.SimpleUrlHandlerMapping;

/**
 * Startup as the integrity check of a deployment: the application maps exactly the pages of the
 * catalog and refuses to start over a build output that is missing a page or a file a page loads.
 * Each test writes a build output of its own, so the broken cases are real directories and not
 * mocks of the resource loader.
 */
class WebFrontendConfigurationTest {

  private static final String PAGE =
      "<!doctype html><link rel=\"stylesheet\" href=\"/assets/app.css\" />"
          + "<script type=\"module\" src=\"/assets/app.js\"></script>";

  private static final String PAGE_WITH_QUERY_AND_FRAGMENT =
      "<!doctype html><script type=\"module\" src=\"/assets/app.js?v=1#top\"></script>";

  @TempDir Path build;

  @Test
  void mapsExactlyThePagesOfTheCatalog() throws IOException {
    writeCompleteBuild();
    Files.writeString(build.resolve("extra.html"), "<!doctype html>");

    HandlerMapping mapping = mappingOver(build);

    assertThat(((SimpleUrlHandlerMapping) mapping).getUrlMap())
        .containsOnlyKeys(
            "/",
            "/home",
            "/organizations",
            "/new-organization",
            "/overview",
            "/projects",
            "/project",
            "/members",
            "/plan",
            "/audit",
            "/settings",
            "/invitation")
        .allSatisfy((path, handler) -> assertThat(handler).isInstanceOf(StaticPageHandler.class));
  }

  @Test
  void refusesToStartWhenAPageOfTheCatalogIsMissing() throws IOException {
    writeCompleteBuild();
    Files.delete(build.resolve("home.html"));

    assertThatIllegalStateException()
        .isThrownBy(() -> mappingOver(build))
        .withMessageContaining("Page home.html was not found under nexus.web.root")
        .withMessageContaining("npm run build");
  }

  /** The case of an image built from a partial copy: the page is there, what it loads is not. */
  @Test
  void refusesToStartWhenAPageLoadsAFileThatIsNotInTheBuild() throws IOException {
    writeCompleteBuild();
    Files.delete(build.resolve("assets/app.js"));

    assertThatIllegalStateException()
        .isThrownBy(() -> mappingOver(build))
        .withMessageContaining("loads /assets/app.js")
        .withMessageContaining("incomplete");
  }

  /** Query strings and fragments are not part of the file name. */
  @Test
  void acceptsAReferenceWithAQueryStringOrAFragment() throws IOException {
    writeCompleteBuild();
    Files.writeString(build.resolve("index.html"), PAGE_WITH_QUERY_AND_FRAGMENT);

    assertThat(mappingOver(build)).isNotNull();
  }

  /**
   * The counterpart of the test above: a reference with a query string is still a reference. If the
   * check skipped it, this build would start and the page would ask for a file that is not there.
   */
  @Test
  void refusesToStartWhenAFileReferencedWithAQueryStringIsMissing() throws IOException {
    writeCompleteBuild();
    Files.writeString(build.resolve("index.html"), PAGE_WITH_QUERY_AND_FRAGMENT);
    Files.delete(build.resolve("assets/app.js"));

    assertThatIllegalStateException()
        .isThrownBy(() -> mappingOver(build))
        .withMessageContaining("Page index.html loads /assets/app.js,")
        .withMessageContaining("incomplete");
  }

  /**
   * The documents of a refusal are under the same check, and matter more: a missing one would only
   * be noticed when something else had already failed.
   */
  @ParameterizedTest
  @EnumSource(ErrorPage.class)
  void refusesToStartWhenTheDocumentOfARefusalIsMissingOrIncomplete(ErrorPage page)
      throws IOException {
    writeCompleteBuild();
    assertThat(errorPagesOver(build).document(page, "code")).isNotEmpty();

    Files.writeString(build.resolve(page.file()), PAGE.replace("app.css", "gone.css"));
    assertThatIllegalStateException()
        .isThrownBy(() -> errorPagesOver(build))
        .withMessageContaining("Page " + page.file() + " loads /assets/gone.css");

    Files.delete(build.resolve(page.file()));
    assertThatIllegalStateException()
        .isThrownBy(() -> errorPagesOver(build))
        .withMessageContaining("Page " + page.file() + " was not found under nexus.web.root");
  }

  private void writeCompleteBuild() throws IOException {
    Files.createDirectories(build.resolve("assets"));
    for (StaticPage page : StaticPage.values()) {
      Files.writeString(build.resolve(page.file()), PAGE);
    }
    for (ErrorPage page : ErrorPage.values()) {
      Files.writeString(build.resolve(page.file()), PAGE);
    }
    Files.writeString(build.resolve("assets/app.css"), "body{}");
    Files.writeString(build.resolve("assets/app.js"), "export {};");
  }

  private static HandlerMapping mappingOver(Path directory) {
    return configurationOver(directory).staticPageHandlerMapping(new DefaultResourceLoader());
  }

  private static ErrorPages errorPagesOver(Path directory) {
    return configurationOver(directory).errorPages(new DefaultResourceLoader());
  }

  private static WebFrontendConfiguration configurationOver(Path directory) {
    return new WebFrontendConfiguration(new WebFrontendSettings(directory.toUri().toString()));
  }
}
