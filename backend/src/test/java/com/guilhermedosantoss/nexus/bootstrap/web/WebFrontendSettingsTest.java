package com.guilhermedosantoss.nexus.bootstrap.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The location of the built interface is refused at startup when it could silently point at
 * nothing: unset, without an explicit scheme, or not a directory.
 */
class WebFrontendSettingsTest {

  @ParameterizedTest
  @ValueSource(strings = {"file:/application/web/", "file:../frontend/dist/", "classpath:/web/"})
  void acceptsADirectoryWithAnExplicitScheme(String root) {
    assertThat(new WebFrontendSettings(root).root()).isEqualTo(root);
  }

  @ParameterizedTest
  @NullSource
  @ValueSource(strings = {"", "   "})
  void refusesAMissingLocation(String root) {
    assertThatIllegalArgumentException()
        .isThrownBy(() -> new WebFrontendSettings(root))
        .withMessageContaining("nexus.web.root must be set");
  }

  /** Without a scheme the value would be looked up in the servlet context and find nothing. */
  @ParameterizedTest
  @ValueSource(strings = {"/application/web/", "web/", "https://cdn.example/web/"})
  void refusesALocationThatIsNeitherAFileNorAClasspathLocation(String root) {
    assertThatIllegalArgumentException()
        .isThrownBy(() -> new WebFrontendSettings(root))
        .withMessageContaining("file: or classpath:");
  }

  /** "file:/application/web" + "index.html" would resolve next to the directory, not inside it. */
  @Test
  void refusesALocationThatDoesNotEndWithASlash() {
    assertThatIllegalArgumentException()
        .isThrownBy(() -> new WebFrontendSettings("file:/application/web"))
        .withMessageContaining("end with a slash");
  }
}
