package com.guilhermedosantoss.nexus.architecture;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.bootstrap.NexusApplication;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Only the tenant transaction runner may name the database setting that carries the tenant.
 *
 * <p>The setting {@code app.tenant_id} decides which rows Row-Level Security shows. A second class
 * able to write it could move a running transaction to another tenant without going through the
 * checks of the runner, so the name of the setting and the function that writes it must appear in
 * exactly one production class.
 *
 * <p>The check reads the compiled classes, not the sources: string constants (including text blocks
 * and compile-time concatenations) are stored in the class file, while comments and Javadoc are
 * not, so documentation may mention the setting freely. It does not catch a name assembled at run
 * time, which would be a deliberate evasion rather than a mistake. Migrations are not classes and
 * are expected to use the setting in their policies.
 */
class TenantSettingOwnershipTest {

  private static final String TENANT_SETTING = "app.tenant_id";
  private static final String SETTING_WRITER_FUNCTION = "set_config";
  private static final String ONLY_OWNER = "JdbcTenantTransactionRunner.class";

  @Test
  void onlyTheTransactionRunnerNamesTheTenantSetting() {
    Path productionClasses = classesDirectoryOf(NexusApplication.class);

    assertThat(classFilesContaining(productionClasses, TENANT_SETTING)).containsExactly(ONLY_OWNER);
    assertThat(classFilesContaining(productionClasses, SETTING_WRITER_FUNCTION))
        .containsExactly(ONLY_OWNER);
  }

  /** Proves the scan is not blind: a fixture class with the literal is found among the tests. */
  @Test
  void theScanFindsAClassThatNamesTheSetting() {
    Path testClasses = classesDirectoryOf(TenantSettingOwnershipTest.class);

    assertThat(classFilesContaining(testClasses, TENANT_SETTING))
        .contains("TenantRebindingRepository.class");
    assertThat(classFilesContaining(testClasses, SETTING_WRITER_FUNCTION))
        .contains("TenantRebindingRepository.class");
  }

  private static Path classesDirectoryOf(Class<?> anchor) {
    try {
      return Path.of(anchor.getProtectionDomain().getCodeSource().getLocation().toURI());
    } catch (URISyntaxException failure) {
      throw new IllegalStateException(failure);
    }
  }

  /** File names of the classes under {@code root} whose constant pool contains the literal. */
  private static List<String> classFilesContaining(Path root, String literal) {
    try (Stream<Path> files = Files.walk(root)) {
      return files
          .filter(file -> file.getFileName().toString().endsWith(".class"))
          .filter(file -> contains(file, literal))
          .map(file -> file.getFileName().toString())
          .sorted()
          .toList();
    } catch (IOException failure) {
      throw new UncheckedIOException(failure);
    }
  }

  private static boolean contains(Path classFile, String literal) {
    try {
      // The literals are ASCII, which the class file format stores byte for byte.
      return new String(Files.readAllBytes(classFile), StandardCharsets.ISO_8859_1)
          .contains(literal);
    } catch (IOException failure) {
      throw new UncheckedIOException(failure);
    }
  }
}
