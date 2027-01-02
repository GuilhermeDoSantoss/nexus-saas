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
 * A subida como conferência de integridade de uma implantação: a aplicação mapeia exatamente as
 * páginas do catálogo e se recusa a subir sobre um build sem uma página ou sem um arquivo que uma
 * página carrega. Cada teste escreve o próprio build, então os casos quebrados são diretórios de
 * verdade, e não imitações do carregador de recursos.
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
            "/checkout",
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

  /**
   * O caso de uma imagem construída de uma cópia parcial: a página está lá, e o que ela carrega
   * não.
   */
  @Test
  void refusesToStartWhenAPageLoadsAFileThatIsNotInTheBuild() throws IOException {
    writeCompleteBuild();
    Files.delete(build.resolve("assets/app.js"));

    assertThatIllegalStateException()
        .isThrownBy(() -> mappingOver(build))
        .withMessageContaining("loads /assets/app.js")
        .withMessageContaining("incomplete");
  }

  /** Consultas e fragmentos não fazem parte do nome do arquivo. */
  @Test
  void acceptsAReferenceWithAQueryStringOrAFragment() throws IOException {
    writeCompleteBuild();
    Files.writeString(build.resolve("index.html"), PAGE_WITH_QUERY_AND_FRAGMENT);

    assertThat(mappingOver(build)).isNotNull();
  }

  /**
   * A contrapartida do teste acima: uma referência com consulta ainda é uma referência. Se a
   * conferência a pulasse, este build subiria e a página pediria um arquivo que não existe.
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
   * Os documentos de uma recusa passam pela mesma conferência, e importam mais: a falta de um só
   * seria notada quando outra coisa já tivesse falhado.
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
