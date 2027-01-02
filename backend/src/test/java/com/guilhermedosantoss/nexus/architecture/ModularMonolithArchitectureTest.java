package com.guilhermedosantoss.nexus.architecture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.DynamicTest.dynamicTest;

import com.guilhermedosantoss.nexus.bootstrap.NexusApplication;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

/**
 * Aplica todas as regras de arquitetura ao código de produção. Uma violação reprova o build: não há
 * uma base de violações toleradas nem uma lista de exceções por classe.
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
    // Protege contra uma importação vazia, que faria todas as regras abaixo passarem sem dizer
    // nada.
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
