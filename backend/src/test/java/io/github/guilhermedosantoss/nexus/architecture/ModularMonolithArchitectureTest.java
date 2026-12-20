package io.github.guilhermedosantoss.nexus.architecture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.DynamicTest.dynamicTest;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import io.github.guilhermedosantoss.nexus.bootstrap.NexusApplication;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

/**
 * Applies every architecture rule to the production code. A violation fails the build: there is no
 * baseline of tolerated violations and no per-class exception list.
 */
class ModularMonolithArchitectureTest {

  static final Set<String> LAYERED_MODULES =
      Set.of(
          "organizations",
          "access",
          "projects",
          "entitlements",
          "payments",
          "audit",
          "integrations",
          "shared");

  private static final JavaClasses PRODUCTION_CLASSES =
      new ClassFileImporter()
          .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
          .importPackages(NexusApplication.BASE_PACKAGE);

  private static final ArchitectureRules RULES =
      ArchitectureRules.forRoot(NexusApplication.BASE_PACKAGE, LAYERED_MODULES);

  @Test
  void productionClassesWereActuallyImported() {
    // Guards against a silently empty import, which would make every rule below pass vacuously.
    assertThat(PRODUCTION_CLASSES.contain(NexusApplication.class)).isTrue();
    assertThat(PRODUCTION_CLASSES)
        .noneMatch(javaClass -> javaClass.getPackageName().contains(".architecture"));
  }

  @TestFactory
  Stream<DynamicTest> productionCodeHonoursEveryArchitectureRule() {
    return RULES.all().stream()
        .map(rule -> dynamicTest(rule.getDescription(), () -> rule.check(PRODUCTION_CLASSES)));
  }
}
