package io.github.guilhermedosantoss.nexus.testsupport;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Resolves files that live outside the backend project (compose.yaml, Dockerfile, infra scripts).
 *
 * <p>The repository root is passed by the build as a system property so tests never depend on the
 * working directory of the test JVM.
 */
public final class RepositoryFiles {

  private static final String ROOT_PROPERTY = "nexus.repository-root";

  private RepositoryFiles() {}

  public static Path resolve(String relativePath) {
    String root = System.getProperty(ROOT_PROPERTY);
    if (root == null || root.isBlank()) {
      throw new IllegalStateException(
          "System property '" + ROOT_PROPERTY + "' is not set; run the tests through Gradle");
    }
    Path path = Path.of(root).resolve(relativePath);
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
}
