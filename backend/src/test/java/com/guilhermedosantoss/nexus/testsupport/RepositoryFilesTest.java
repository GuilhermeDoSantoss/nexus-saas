package com.guilhermedosantoss.nexus.testsupport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import java.nio.file.Path;
import org.junit.jupiter.api.Test;

/**
 * Guards the rule that lets the build trust a test result it did not just produce: a test may only
 * read a repository file that its Gradle task declares as an input.
 *
 * <p>Without the rule a contract test can stop protecting anything without ever failing. The error
 * catalogue test, for example, compares the code with a Markdown document; while that document was
 * not a declared input, editing it left the test task reported as up to date and the comparison was
 * never executed again.
 */
class RepositoryFilesTest {

  private static final String DECLARED_FILE = "versions.lock";

  /** Exists at the repository root and is deliberately read by no test. */
  private static final String UNDECLARED_FILE = "README.md";

  @Test
  void aDeclaredFileIsRead() {
    assertThat(RepositoryFiles.read(DECLARED_FILE)).isNotBlank();
  }

  /**
   * The rejection must come from the declaration check, not from the file being absent: the
   * dangerous case is precisely a file that is there, can be read and is invisible to the build.
   */
  @Test
  void anExistingFileThatTheTaskDoesNotDeclareIsRejected() {
    assertThat(Path.of(System.getProperty("nexus.repository-root"), UNDECLARED_FILE))
        .isRegularFile();

    assertThatIllegalStateException()
        .isThrownBy(() -> RepositoryFiles.resolve(UNDECLARED_FILE))
        .withMessageContaining(UNDECLARED_FILE)
        .withMessageContaining("not a declared input")
        .withMessageContaining("backend/build.gradle.kts");
  }

  /**
   * Gradle accepts a declared input that does not exist, so a file renamed without updating the
   * build script would leave a dead entry that protects nothing.
   */
  @Test
  void everyDeclaredInputExists() {
    assertThat(RepositoryFiles.declaredInputs())
        .isNotEmpty()
        .allSatisfy(path -> assertThat(RepositoryFiles.resolve(path)).isRegularFile());
  }
}
