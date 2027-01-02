package com.guilhermedosantoss.nexus.architecture;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.testsupport.PostgresTestDatabase;
import com.guilhermedosantoss.nexus.testsupport.RepositoryFiles;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Proteção da cadeia de suprimentos para as imagens de contêiner: toda imagem que o projeto executa
 * ou de que parte numa construção tem de ser citada por uma tag imutável E pelo digest do conteúdo,
 * e os lugares que precisam concordar sobre uma versão são mantidos iguais pelo build, e não por
 * costume.
 */
class InfrastructureImagePinningTest {

  private static final Pattern PINNED_IMAGE =
      Pattern.compile("^[a-z0-9./-]+:[A-Za-z0-9._-]+@sha256:[0-9a-f]{64}$");
  private static final Pattern COMPOSE_IMAGE = Pattern.compile("(?m)^\\s*image:\\s*(\\S+)\\s*$");
  private static final Pattern DOCKERFILE_FROM =
      Pattern.compile("(?mi)^FROM\\s+(\\S+)(?:\\s+AS\\s+(\\S+))?\\s*$");
  private static final Pattern WRAPPER_VERSION = Pattern.compile("gradle-([0-9.]+)-bin\\.zip");
  private static final Pattern BUILD_IMAGE_VERSION =
      Pattern.compile("(?m)^FROM\\s+gradle:([0-9.]+)-");
  private static final Pattern WORKFLOW_IMAGE =
      Pattern.compile("(?m)^\\s*[A-Z_]+_IMAGE:\\s*(\\S+)\\s*$");
  private static final Pattern LOAD_TEST_IMAGE = Pattern.compile("(?m)^K6_IMAGE=(\\S+)\\s*$");
  private static final Pattern WORKFLOW_ACTION = Pattern.compile("(?m)^\\s*(?:- )?uses:\\s*(\\S+)");
  private static final Pattern ACTION_PINNED_BY_COMMIT =
      Pattern.compile("^[A-Za-z0-9._/-]+@[0-9a-f]{40}$");
  private static final Pattern DIGEST_PINNED_REFERENCE =
      Pattern.compile("[a-z0-9./-]+:[A-Za-z0-9._-]+@sha256:[0-9a-f]{64}");
  private static final Pattern CATALOG_SPRING_BOOT =
      Pattern.compile("(?m)^spring-boot\\s*=\\s*\"([0-9.]+)\"\\s*$");

  private final String compose = RepositoryFiles.read("compose.yaml");
  private final String dockerfile = RepositoryFiles.read("Dockerfile");
  private final String pipeline = RepositoryFiles.read(".github/workflows/ci.yml");
  private final String codeScanning = RepositoryFiles.read(".github/workflows/codeql.yml");
  private final String versionBaseline = RepositoryFiles.read("versions.lock");
  private final String loadTest = RepositoryFiles.read("scripts/performance/load-test.sh");

  @Test
  void everyComposeImageIsPinnedByTagAndDigest() {
    List<String> images = COMPOSE_IMAGE.matcher(compose).results().map(m -> m.group(1)).toList();

    assertThat(images).isNotEmpty();
    assertThat(images).allSatisfy(InfrastructureImagePinningTest::assertPinned);
  }

  @Test
  void everyDockerfileBaseImageIsPinnedByTagAndDigest() {
    Set<String> buildAliases = new HashSet<>();
    Set<String> baseImages = new HashSet<>();
    Matcher from = DOCKERFILE_FROM.matcher(dockerfile);
    while (from.find()) {
      // Um FROM que nomeia um estágio anterior da construção não é uma imagem externa.
      if (!buildAliases.contains(from.group(1))) {
        baseImages.add(from.group(1));
      }
      if (from.group(2) != null) {
        buildAliases.add(from.group(2));
      }
    }

    assertThat(baseImages).isNotEmpty();
    assertThat(baseImages).allSatisfy(InfrastructureImagePinningTest::assertPinned);
  }

  @Test
  void everyPipelineToolImageIsPinnedByTagAndDigest() {
    List<String> images = WORKFLOW_IMAGE.matcher(pipeline).results().map(m -> m.group(1)).toList();

    assertThat(images).isNotEmpty();
    assertThat(images).allSatisfy(InfrastructureImagePinningTest::assertPinned);
  }

  /** O gerador de carga da medição de desempenho (VAL-02) tem a versão fixada como os demais. */
  @Test
  void theLoadGeneratorImageIsPinnedByTagAndDigest() {
    List<String> images = LOAD_TEST_IMAGE.matcher(loadTest).results().map(m -> m.group(1)).toList();

    assertThat(images).hasSize(1);
    assertThat(images).allSatisfy(InfrastructureImagePinningTest::assertPinned);
  }

  /**
   * A tag de versão de uma action pode passar a apontar para outro código; o SHA de um commit, não.
   */
  @Test
  void everyThirdPartyActionIsPinnedByCommit() {
    List<String> actions =
        Stream.of(pipeline, codeScanning)
            .flatMap(content -> WORKFLOW_ACTION.matcher(content).results())
            .map(match -> match.group(1))
            .toList();

    assertThat(actions).isNotEmpty();
    assertThat(actions).allSatisfy(action -> assertThat(action).matches(ACTION_PINNED_BY_COMMIT));
  }

  /**
   * versions.lock é documentação, e documentação que nada confere fica velha. As imagens que ele
   * lista têm de ser exatamente as citadas pelo Dockerfile, pelo arquivo do Compose, pelo pipeline
   * e pelo script do teste de carga.
   */
  @Test
  void versionBaselineListsExactlyTheImagesInUse() {
    Set<String> inUse =
        Stream.of(compose, dockerfile, pipeline, loadTest)
            .flatMap(content -> DIGEST_PINNED_REFERENCE.matcher(content).results())
            .map(match -> match.group())
            .collect(TreeSet::new, Set::add, Set::addAll);
    Set<String> listed =
        DIGEST_PINNED_REFERENCE
            .matcher(versionBaseline)
            .results()
            .map(match -> match.group())
            .collect(TreeSet::new, Set::add, Set::addAll);

    assertThat(listed).isEqualTo(inUse);
  }

  @Test
  void versionBaselineMatchesTheCatalogAndTheWrapper() {
    Matcher springBoot =
        CATALOG_SPRING_BOOT.matcher(RepositoryFiles.read("gradle/libs.versions.toml"));
    Matcher wrapper =
        WRAPPER_VERSION.matcher(RepositoryFiles.read("gradle/wrapper/gradle-wrapper.properties"));

    assertThat(springBoot.find()).as("spring-boot version in the catalog").isTrue();
    assertThat(wrapper.find()).as("wrapper distribution version").isTrue();
    assertThat(versionBaseline.lines())
        .contains("spring-boot = " + springBoot.group(1), "gradle = " + wrapper.group(1));
  }

  @Test
  void integrationTestsUseTheSamePostgresImageAsTheLocalEnvironment() {
    assertThat(compose).contains("image: " + PostgresTestDatabase.IMAGE);
  }

  @Test
  void containerBuildUsesTheGradleVersionOfTheWrapper() {
    Matcher wrapper =
        WRAPPER_VERSION.matcher(RepositoryFiles.read("gradle/wrapper/gradle-wrapper.properties"));
    Matcher buildImage = BUILD_IMAGE_VERSION.matcher(dockerfile);

    assertThat(wrapper.find()).as("wrapper distribution version").isTrue();
    assertThat(buildImage.find()).as("gradle build image version").isTrue();
    assertThat(buildImage.group(1)).isEqualTo(wrapper.group(1));
  }

  private static void assertPinned(String image) {
    assertThat(image).matches(PINNED_IMAGE);
    assertThat(image).doesNotContain(":latest");
  }
}
