package com.guilhermedosantoss.nexus.bootstrap.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.testsupport.RepositoryFiles;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * Guarda as políticas de segurança de conteúdo das páginas, que são o que existe entre uma marcação
 * injetada e a execução de script na interface.
 *
 * <p>Duas propriedades. Uma política nunca contém uma origem que a anularia (script ou estilo na
 * própria página, {@code eval}, um curinga, outra origem que não a aprovada); e o servidor de
 * desenvolvimento do frontend envia exatamente o mesmo texto, para que uma página que funciona
 * enquanto é escrita não falhe, nem dependa de algo que a aplicação recusa, quando é servida por
 * ela.
 */
class PageContentSecurityPolicyTest {

  /**
   * O arquivo de onde os servidores de desenvolvimento e de prévia do frontend tiram as políticas.
   */
  private static final String FRONTEND_POLICY_FILE = "frontend/content-security-policy.js";

  @Test
  void theFrontendDevelopmentServerSendsTheSamePoliciesAsTheApplication() {
    assertThat(inTheFrontend("DOCUMENT_CONTENT_SECURITY_POLICY"))
        .isEqualTo(PageResponseHeaders.CONTENT_SECURITY_POLICY);
    assertThat(inTheFrontend("CHECKOUT_CONTENT_SECURITY_POLICY"))
        .isEqualTo(PageResponseHeaders.CHECKOUT_CONTENT_SECURITY_POLICY);
  }

  /**
   * Toda origem é esta, nenhuma ou (só para imagens) uma imagem embutida. Uma origem nova é uma
   * decisão com revisão própria, e não uma edição que passa despercebida: esta lista é a aprovação.
   */
  @Test
  void noDirectiveAllowsInlineCodeEvalAWildcardOrAnotherOrigin() {
    assertThat(directives(PageResponseHeaders.CONTENT_SECURITY_POLICY))
        .containsExactly(
            "default-src 'none'",
            "script-src 'self'",
            "style-src 'self'",
            "img-src 'self' data:",
            "font-src 'self'",
            "connect-src 'self'",
            "frame-ancestors 'none'",
            "base-uri 'none'",
            "form-action 'none'");
    assertThat(PageResponseHeaders.CONTENT_SECURITY_POLICY)
        .doesNotContain("unsafe-inline", "unsafe-eval", "unsafe-hashes", "*", "http:", "https:");
  }

  /**
   * WEB-09: a página de contratação difere em uma diretiva, e nela por um arquivo só. O servidor do
   * provedor inteiro permitiria executar qualquer coisa publicada ali.
   */
  @Test
  void theCheckoutAddsOnlyTheFileThatEncryptsTheCard() {
    List<String> checkout = directives(PageResponseHeaders.CHECKOUT_CONTENT_SECURITY_POLICY);
    List<String> everyPage = directives(PageResponseHeaders.CONTENT_SECURITY_POLICY);

    assertThat(checkout)
        .hasSameSizeAs(everyPage)
        .filteredOn(directive -> !everyPage.contains(directive))
        .containsExactly(
            "script-src 'self'"
                + " https://assets.pagseguro.com.br/checkout-sdk-js/rc/dist/browser/pagseguro.min.js");
    assertThat(PageResponseHeaders.CHECKOUT_CONTENT_SECURITY_POLICY)
        .doesNotContain("unsafe-inline", "unsafe-eval", "unsafe-hashes", "*", "http:");
  }

  /**
   * PAY-09: o que continua imposto enquanto as origens da confirmação do banco são observadas.
   * Nenhuma diretiva libera uma origem: as três recusam tudo.
   */
  @Test
  void whileTheBankIsObservedWhatItDoesNotNeedIsStillRefused() {
    assertThat(directives(PageResponseHeaders.CHECKOUT_OBSERVATION_POLICY))
        .containsExactly("object-src 'none'", "frame-ancestors 'none'", "base-uri 'none'");
  }

  private static List<String> directives(String policy) {
    return Arrays.stream(policy.split(";")).map(String::strip).toList();
  }

  /** A política como o frontend a declara, uma vez só. */
  private static String inTheFrontend(String constant) {
    List<String> declared =
        Pattern.compile("export const " + constant + "\\s*=\\s*\"([^\"]*)\"")
            .matcher(RepositoryFiles.read(FRONTEND_POLICY_FILE))
            .results()
            .map(found -> found.group(1))
            .toList();
    assertThat(declared).as("%s in %s", constant, FRONTEND_POLICY_FILE).hasSize(1);
    return declared.getFirst();
  }
}
