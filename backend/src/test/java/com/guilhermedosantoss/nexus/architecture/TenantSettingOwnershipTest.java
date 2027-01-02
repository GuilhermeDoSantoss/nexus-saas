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
 * Só quem executa a transação de tenant pode nomear a configuração do banco que leva o tenant.
 *
 * <p>A configuração {@code app.tenant_id} decide quais linhas o Row-Level Security mostra. Uma
 * segunda classe capaz de gravá-la poderia levar uma transação em andamento para outro tenant sem
 * passar pelas conferências do executor, então o nome da configuração e a função que a grava têm de
 * aparecer em exatamente uma classe de produção.
 *
 * <p>A conferência lê as classes compiladas, e não os fontes: as constantes de texto (inclusive
 * blocos de texto e concatenações feitas na compilação) ficam no arquivo da classe, e os
 * comentários e o Javadoc não, então a documentação pode citar a configuração à vontade. Ela não
 * apanha um nome montado durante a execução, o que seria uma evasão proposital, e não um engano. As
 * migrations não são classes, e espera-se que usem a configuração nas políticas delas.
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

  /**
   * Prova que a varredura não é cega: uma classe de exemplo com o texto é encontrada entre os
   * testes.
   */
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

  /**
   * Os nomes de arquivo das classes sob {@code root} cujo conjunto de constantes contém o texto.
   */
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
      // Os textos são ASCII, que o formato do arquivo de classe guarda byte a byte.
      return new String(Files.readAllBytes(classFile), StandardCharsets.ISO_8859_1)
          .contains(literal);
    } catch (IOException failure) {
      throw new UncheckedIOException(failure);
    }
  }
}
