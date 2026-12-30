package com.guilhermedosantoss.nexus.architecture;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.testsupport.RepositoryFiles;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

/**
 * As configurações que os runbooks mandam mudar chegam à aplicação que o Compose sobe.
 *
 * <p>O contêiner só recebe as variáveis listadas em {@code compose.yaml}. Uma que esteja apenas no
 * runbook é ignorada em silêncio: quem restaura uma cópia para estudo desligaria as rotinas de
 * fundo, veria a aplicação subir normalmente, e elas alterariam a cópia assim mesmo.
 */
class RunbookSettingsTest {

  private static final List<String> RUNBOOKS =
      List.of(
          "docs/operations/runbooks/database-recovery.md",
          "docs/operations/runbooks/payment-without-outcome.md");
  private static final Pattern SWITCH = Pattern.compile("\\b(NEXUS_[A-Z_]+)=(?:true|false)\\b");

  @Test
  @SuppressWarnings("unchecked")
  void everySwitchThatARunbookFlipsReachesTheApplication() {
    Map<String, Object> compose = new Yaml().load(RepositoryFiles.read("compose.yaml"));
    Map<String, Object> services = (Map<String, Object>) compose.get("services");
    Map<String, Object> application = (Map<String, Object>) services.get("app");
    Map<String, Object> environment = (Map<String, Object>) application.get("environment");

    Set<String> switches = new TreeSet<>();
    for (String runbook : RUNBOOKS) {
      SWITCH
          .matcher(RepositoryFiles.read(runbook))
          .results()
          .map(found -> found.group(1))
          .forEach(switches::add);
    }

    assertThat(switches)
        .containsExactly(
            "NEXUS_ENTITLEMENTS_EXPIRATION_ENABLED", "NEXUS_PAYMENTS_RECONCILIATION_ENABLED");
    // Ligadas por padrão: esquecer a variável não pode parar uma rotina financeira.
    assertThat(switches)
        .allSatisfy(name -> assertThat(environment).containsEntry(name, "${" + name + ":-true}"));
  }
}
