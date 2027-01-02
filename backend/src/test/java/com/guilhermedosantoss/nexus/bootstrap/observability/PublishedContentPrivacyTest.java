package com.guilhermedosantoss.nexus.bootstrap.observability;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.testsupport.RepositoryFiles;
import java.util.List;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * O que qualquer pessoa lê no GitHub não traz nada que os logs esconderiam: um exemplo do contrato
 * copiado de uma resposta de verdade traria o CPF, o código Pix ou o token que vieram com ela.
 *
 * <p>Usa o mascaramento dos logs como detector, para que um formato novo reconhecido lá passe a ser
 * procurado aqui também. As imagens da galeria ficam de fora: são geradas com dados sintéticos e
 * revisadas por uma pessoa.
 */
class PublishedContentPrivacyTest {

  @ParameterizedTest
  @ValueSource(
      strings = {
        "openapi/nexus-api.yaml",
        "README.md",
        "docs/product/CAPABILITIES.md",
        "docs/product/VISUAL_TOUR.md",
        "docs/architecture/VISUAL_GUIDE.md",
        "docs/assets/screenshots/README.md",
        "scripts/demo-data.sh",
      })
  void nothingPublishedLooksLikeASecretOrThePayerOfACharge(String file) {
    List<String> suspicious =
        RepositoryFiles.read(file)
            .lines()
            .map(PublishedContentPrivacyTest::withoutTheVocabulary)
            .filter(line -> !SensitiveDataRedactor.redact(line).equals(line))
            .toList();

    assertThat(suspicious).isEmpty();
  }

  /**
   * Prova que a limpeza abaixo não cega o detector: cada formato é encontrado do jeito em que
   * apareceria num exemplo do contrato.
   */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "tax_id: '12345678909'",
        "example: 11.222.333/0001-81",
        "example: 12.ABC.345/01DF-16",
        "number: \"4111111111111111\"",
        "pixCode: 00020101021226580014br.gov.bcb.pix0136synthetic-key-that-is-nobody-s-at-all",
        "formatted_barcode: 00190.00009 01234.567890 12345.678901 1 23450000004990",
        "email: pagadora@empresa.com.br",
      })
  void aRealValueWouldBeFound(String line) {
    String read = withoutTheVocabulary(line);

    assertThat(SensitiveDataRedactor.redact(read)).isNotEqualTo(read);
  }

  /**
   * A documentação fala de tokens e de e-mails, e os logs escondem todo valor que venha depois
   * dessas palavras. Aqui interessa só a forma do valor, e os endereços reservados para exemplos
   * (RFC 2606 e RFC 6761) não são de ninguém. O mesmo vale para o CNPJ com que a Receita Federal
   * explica o formato alfanumérico: só ele, e por inteiro.
   */
  private static String withoutTheVocabulary(String line) {
    return line.replaceAll("[\\w.+-]+@example\\.(com|test)", "")
        .replace("12.ABC.345/01DE-35", "")
        .replaceAll("(?i)bearer", "")
        .replaceAll("[:=]", " ");
  }
}
