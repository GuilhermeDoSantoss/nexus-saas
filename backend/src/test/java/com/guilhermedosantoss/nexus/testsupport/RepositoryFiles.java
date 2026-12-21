package com.guilhermedosantoss.nexus.testsupport;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

/**
 * Reads, on behalf of tests, files that live outside the backend project (compose.yaml, Dockerfile,
 * infrastructure scripts, published documents).
 *
 * <p>The build passes two system properties so that tests never depend on the working directory of
 * the test JVM: the repository root and the list of files the running test task declared as inputs.
 *
 * <p>That list is enforced, not advisory. Gradle decides whether a test task has to run again by
 * comparing its declared inputs, and the build cache replays a stored result under the same rule. A
 * file read here without being declared is invisible to both: it can change and the task is still
 * reported as up to date, with the test that reads it never executed. Rejecting an undeclared path
 * turns that silent weakening of the gate into a failing test whose message names the fix. Removing
 * the check does not break any test today; it removes the protection for the next file somebody
 * starts reading.
 */
public final class RepositoryFiles {

  private static final String ROOT_PROPERTY = "nexus.repository-root";
  private static final String DECLARED_INPUTS_PROPERTY = "nexus.repository-inputs";
  private static final String BUILD_SCRIPT = "backend/build.gradle.kts";

  private RepositoryFiles() {}

  /** Relative paths the running test task declared as inputs, in declaration order. */
  public static List<String> declaredInputs() {
    return Arrays.stream(requiredProperty(DECLARED_INPUTS_PROPERTY).split(","))
        .map(String::strip)
        .filter(path -> !path.isEmpty())
        .toList();
  }

  /**
   * Returns the absolute path of a repository file the running test task declared as an input.
   *
   * <p>The path must be written exactly as it is declared in the build script. The declaration is
   * checked before the file system on purpose: an existing but undeclared file is the case that
   * matters, and it must not be reported as a missing file.
   *
   * @throws IllegalStateException if the path is not declared, or is declared but is not a regular
   *     file
   */
  public static Path resolve(String relativePath) {
    if (!declaredInputs().contains(relativePath)) {
      throw new IllegalStateException(
          ("Repository file '%s' is not a declared input of this test task. Add it to the"
                  + " readsRepositoryFiles(...) call of the task in %s; otherwise the file can"
                  + " change while Gradle still reports the task as up to date.")
              .formatted(relativePath, BUILD_SCRIPT));
    }
    Path path = Path.of(requiredProperty(ROOT_PROPERTY)).resolve(relativePath);
    if (!Files.isRegularFile(path)) {
      throw new IllegalStateException("Expected repository file is missing: " + path);
    }
    return path;
  }

  public static String read(String relativePath) {
    try {
      return Files.readString(resolve(relativePath));
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private static String requiredProperty(String name) {
    String value = System.getProperty(name);
    if (value == null || value.isBlank()) {
      throw new IllegalStateException(
          "System property '" + name + "' is not set; run the tests through Gradle");
    }
    return value;
  }
}
