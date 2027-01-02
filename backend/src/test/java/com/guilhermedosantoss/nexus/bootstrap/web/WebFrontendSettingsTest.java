package com.guilhermedosantoss.nexus.bootstrap.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * A localização da interface construída é recusada no início quando poderia apontar em silêncio
 * para nada: não definida, sem um esquema explícito, ou que não é um diretório.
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

  /** Sem um esquema, o valor seria procurado no contexto do servlet e não encontraria nada. */
  @ParameterizedTest
  @ValueSource(strings = {"/application/web/", "web/", "https://cdn.example/web/"})
  void refusesALocationThatIsNeitherAFileNorAClasspathLocation(String root) {
    assertThatIllegalArgumentException()
        .isThrownBy(() -> new WebFrontendSettings(root))
        .withMessageContaining("file: or classpath:");
  }

  /** "file:/application/web" + "index.html" resolveria ao lado do diretório, e não dentro dele. */
  @Test
  void refusesALocationThatDoesNotEndWithASlash() {
    assertThatIllegalArgumentException()
        .isThrownBy(() -> new WebFrontendSettings("file:/application/web"))
        .withMessageContaining("end with a slash");
  }
}
