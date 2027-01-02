package com.guilhermedosantoss.nexus.architecture;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.testsupport.RepositoryFiles;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * O que o contrato OpenAPI (API-03) pode e não pode levar para produção, lido do lockfile de
 * dependências, que registra todo artefato resolvido com as configurações a que pertence.
 *
 * <p>O contrato é gerado por um teste, então o gerador (springdoc), o swagger-core e o Jackson 2 de
 * que eles precisam têm de ficar no classpath de teste: em produção seriam código sem uso, uma
 * segunda pilha de JSON ao lado do Jackson 3 e um gerador que poderia servir o documento. A
 * produção só fica com as anotações das interfaces {@code *API}, um jar sem dependências. Uma
 * mudança que levasse algum deles de volta (um {@code implementation} no lugar de {@code
 * testImplementation}) falha aqui antes de chegar a uma imagem.
 */
class ProductionClasspathTest {

  private static final String LOCKFILE = "backend/gradle.lockfile";
  private static final Set<String> PRODUCTION =
      Set.of("compileClasspath", "runtimeClasspath", "productionRuntimeClasspath");

  private static final List<String> TEST_ONLY =
      List.of(
          "org.springdoc:",
          "io.swagger.core.v3:swagger-core-jakarta:",
          "io.swagger.core.v3:swagger-models-jakarta:",
          "com.fasterxml.jackson.core:jackson-core:",
          "com.fasterxml.jackson.core:jackson-databind:",
          "com.fasterxml.jackson.dataformat:",
          "com.fasterxml.jackson.datatype:");

  @Test
  void theContractGeneratorAndJackson2StayOffTheProductionClasspath() {
    Map<String, Set<String>> artifacts = artifacts();
    assertThat(artifacts.keySet())
        .as("lockfile parsed")
        .anyMatch(a -> a.startsWith("org.springdoc:"));

    artifacts.forEach((artifact, configurations) -> {
      if (TEST_ONLY.stream().anyMatch(artifact::startsWith)) {
        assertThat(configurations).as(artifact).doesNotContainAnyElementsOf(PRODUCTION);
      }
    });
  }

  @Test
  void productionKeepsTheAnnotationsAndJackson3() {
    Map<String, Set<String>> artifacts = artifacts();

    assertThat(configurationsOf(artifacts, "io.swagger.core.v3:swagger-annotations-jakarta:"))
        .contains("productionRuntimeClasspath");
    assertThat(configurationsOf(artifacts, "tools.jackson.core:jackson-databind:"))
        .contains("productionRuntimeClasspath");
  }

  private static Set<String> configurationsOf(Map<String, Set<String>> artifacts, String prefix) {
    return artifacts.entrySet().stream()
        .filter(entry -> entry.getKey().startsWith(prefix))
        .map(Map.Entry::getValue)
        .findFirst()
        .orElseThrow(() -> new AssertionError("not in the lockfile: " + prefix));
  }

  // grupo:artefato:versão=configuração,configuração,...
  private static Map<String, Set<String>> artifacts() {
    Map<String, Set<String>> artifacts = new LinkedHashMap<>();
    for (String line : RepositoryFiles.read(LOCKFILE).split("\n")) {
      if (line.isBlank() || line.startsWith("#") || line.startsWith("empty=")) {
        continue;
      }
      int separator = line.indexOf('=');
      artifacts.put(
          line.substring(0, separator),
          Set.copyOf(Arrays.asList(line.substring(separator + 1).split(","))));
    }
    return artifacts;
  }
}
