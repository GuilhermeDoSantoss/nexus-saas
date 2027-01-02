package com.guilhermedosantoss.nexus.organizations.domain.organization;

import java.text.Normalizer;
import java.util.regex.Pattern;

/**
 * O nome de exibição de uma organização, como "Agência Lume Digital Ltda.".
 *
 * <p>Nomes de empresas reais têm acentos, pontuação, algarismos e símbolos ("Café &amp; Cia", "3M
 * do Brasil"), então nenhuma classe de caracteres é imposta: as regras só retiram o que não pode
 * ser um nome legítimo ou faria dois nomes iguais parecerem diferentes.
 *
 * <ul>
 *   <li><b>Unicode NFC.</b> "é" digitado como um code point ou como "e" mais um acento combinante
 *       vira o mesmo texto; sem isso, dois nomes visualmente iguais seriam gravados de formas
 *       diferentes.
 *   <li><b>Espaços.</b> Toda sequência de espaços Unicode (tabulações, quebras de linha, espaços
 *       não separáveis e largos incluídos) vira um espaço ASCII, e os das pontas são retirados,
 *       para a forma gravada ser sempre a mesma e dois nomes que parecem iguais serem iguais.
 *   <li><b>Sem caracteres de controle</b> (C0, DEL e C1). São invisíveis, quebram logs e
 *       exportações e nunca fazem parte de um nome.
 *   <li><b>Sem sobreposições nem isolamentos bidirecionais</b> (U+202A a U+202E, U+2066 a U+2069).
 *       Eles reordenam o texto em volta quando é mostrado, então um nome poderia ser lido diferente
 *       do que está gravado: um meio de falsificação assim que o nome é mostrado a outras pessoas,
 *       em convites, por exemplo.
 *   <li><b>Tamanho de 1 a 150 code points</b> depois da normalização. O Blueprint não fixa um
 *       limite; 150 deixa espaço para razões sociais longas e ainda cabe em toda tela e linha de
 *       relatório.
 * </ul>
 *
 * <p>A tabela {@code tenants} impõe as mesmas regras numa constraint {@code CHECK}. Mudar um lado
 * sem o outro faz o banco recusar o que o domínio aceitou (ou o contrário); {@code
 * OrganizationConstraintParityIntegrationTest} falha quando os dois divergem.
 *
 * @param value o nome normalizado
 */
public record OrganizationName(String value) {

  /** Limite superior em code points, repetido pela constraint {@code tenants_name_valid}. */
  public static final int MAXIMUM_LENGTH = 150;

  // Repetido, caractere por caractere, pela constraint tenants_name_valid.
  private static final Pattern FORBIDDEN =
      Pattern.compile("[\\x00-\\x1F\\x7F-\\x9F\\u202A-\\u202E\\u2066-\\u2069]");

  // UNICODE_CHARACTER_CLASS faz de \s a propriedade White_Space do Unicode, e não só os espaços
  // ASCII.
  private static final Pattern WHITESPACE_RUN =
      Pattern.compile("\\s+", Pattern.UNICODE_CHARACTER_CLASS);

  /**
   * Só aceita um valor já normalizado; para entrada, use {@link #of(String)}.
   *
   * @throws InvalidOrganizationNameException se o valor não é um nome válido e normalizado
   */
  public OrganizationName {
    if (value == null || !value.equals(normalize(value)) || !isValid(value)) {
      throw new InvalidOrganizationNameException();
    }
  }

  /**
   * Normaliza e valida um nome vindo de fora.
   *
   * @throws InvalidOrganizationNameException se nada válido resta depois da normalização
   */
  public static OrganizationName of(String text) {
    if (text == null) {
      throw new InvalidOrganizationNameException();
    }
    return new OrganizationName(normalize(text));
  }

  private static String normalize(String text) {
    String composed = Normalizer.normalize(text, Normalizer.Form.NFC);
    return WHITESPACE_RUN.matcher(composed).replaceAll(" ").strip();
  }

  private static boolean isValid(String normalized) {
    int length = normalized.codePointCount(0, normalized.length());
    return length >= 1 && length <= MAXIMUM_LENGTH && !FORBIDDEN.matcher(normalized).find();
  }

  @Override
  public String toString() {
    return value;
  }
}
