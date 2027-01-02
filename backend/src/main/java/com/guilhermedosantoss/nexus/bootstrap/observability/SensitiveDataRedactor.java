package com.guilhermedosantoss.nexus.bootstrap.observability;

import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Retira credenciais, dados pessoais e códigos de pagamento de um texto que vai para o log
 * (OBS-01).
 *
 * <p>Por que filtrar, se a aplicação nunca registra um token de propósito: o texto perigoso chega
 * sem aviso, dentro da mensagem de uma exceção de biblioteca (um driver que repete a conexão, um
 * cliente HTTP que cita um cabeçalho, um leitor de JSON que mostra o corpo que recusou). Esta é a
 * última barreira, aplicada a todo texto de toda entrada estruturada. Ela não substitui a regra de
 * nunca registrar requisições nem DTOs inteiros.
 *
 * <p>O que sai, e por que cada padrão tem a forma que tem:
 *
 * <ul>
 *   <li>a credencial de um cabeçalho ({@code Bearer <token>}) e um JSON Web Token em qualquer lugar
 *       (três partes em base64url, a primeira começando por {@code eyJ}, que é <code>&#123;"</code>
 *       codificado);
 *   <li>o valor de uma chave cujo nome termina como o de um segredo ({@code password}, {@code
 *       client_secret}, {@code NEXUS_PAGBANK_TOKEN}, {@code securityCode}) ou de um documento
 *       ({@code tax_id}), escrita como propriedade, como campo de um objeto ou em JSON, inclusive
 *       dentro de outro JSON. Entre aspas, o valor vai até a aspa que fecha; numa lista, que é como
 *       se imprime um cabeçalho, até o colchete que fecha; solto, até o próximo separador;
 *   <li>a senha escrita dentro de um endereço ({@code https://user:secret@host});
 *   <li>o cabeçalho de cookies inteiro, até o fim da linha, porque o nome de um cookie de outro
 *       sistema não é conhecido aqui; e os cookies da aplicação onde quer que apareçam;
 *   <li>um token de convite (43 caracteres em base64url, único formato desse tamanho que a
 *       aplicação emite);
 *   <li>o que serve para pagar uma cobrança: um Pix copia e cola, reconhecido pelo começo que todo
 *       código tem, mesmo cortado no meio; e a linha digitável ou o código de barras de um boleto,
 *       os únicos números de 44 a 48 dígitos que se escrevem;
 *   <li>um CPF ou CNPJ. Com a pontuação toda a forma já basta. Sem ela, ou só com parte dela, valem
 *       os dígitos verificadores: sem eles, toda duração em nanossegundos seria mascarada;
 *   <li>um número de cartão: de 13 a 19 dígitos, agrupados ou não, que passam na conta de Luhn;
 *   <li>um e-mail, mostrado como {@code j***@dominio}: o domínio ajuda a investigar, a pessoa não é
 *       necessária ({@code guidelines_observability.md}, seção 3).
 * </ul>
 *
 * <p><b>O erro possível é para o lado seguro.</b> Um em cada cem números de 11 dígitos passa na
 * conta do CPF, e um em cada dez de 13 a 19 passa na de Luhn. Um deles mascarado custa um dado de
 * diagnóstico; o contrário custaria o dado de uma pessoa. Um identificador não é um número: um UUID
 * e os identificadores de um trace saem inteiros, porque é por eles que se procura. A exceção é o
 * de um span que, por acaso, só tenha dígitos (um em cada dois mil) e passe na conta: é igual a um
 * cartão.
 *
 * <p><b>O que ele não reconhece:</b> um nome, um endereço ou um telefone soltos no texto; e um
 * documento, um cartão ou um e-mail escritos de um jeito que ninguém usa, como o cartão com pontos
 * entre os grupos ou a arroba codificada de uma URL. Esses só ficam de fora porque ninguém os
 * escreve no log.
 *
 * <p>Sem estado: serve a qualquer thread. Os padrões são compilados uma vez, e o tempo de cada um
 * cresce com o tamanho do texto, e não com o quadrado dele: parte do que se registra vem de fora, e
 * um texto preparado para isso não pode prender quem escreve o log.
 */
public final class SensitiveDataRedactor {

  static final String REDACTED = "[REDACTED]";

  private static final Pattern BEARER =
      Pattern.compile("(?i)\\b(bearer\\s+)[A-Za-z0-9\\-._~+/]+=*");

  // Procura uma vez em cada palavra, e não a partir de cada hífen dentro dela: era isso que fazia o
  // tempo crescer com o quadrado do texto. O que vem colado antes do token tem um limite pelo mesmo
  // motivo.
  private static final Pattern JWT =
      Pattern.compile(
          "(?<![A-Za-z0-9_-])([A-Za-z0-9_-]{0,64}?)"
              + "eyJ[A-Za-z0-9_-]{4,}+\\.[A-Za-z0-9_-]{4,}+\\.[A-Za-z0-9_-]*+");

  // O que separa uma chave do valor, e o valor entre aspas: num JSON ou num JSON dentro de outro,
  // em que a aspa vem com uma barra. O valor solto muda de regra para regra.
  private static final String SEPARATOR = "(\\\\?\"?\\s*[=:]\\s*)";
  private static final String QUOTED_VALUE = "(\")(?:[^\"\\\\]++|\\\\.)*+|(\\\\\")[^\"\\\\]*+";

  // O nome de um campo cujo valor nunca sai, seja qual for a forma do valor.
  private static final String SENSITIVE_NAME =
      "password|passwd|pwd|secret|token|api[_-]?key|private[_-]?key|authorization"
          + "|cvv|cvc|security[_-]?code|encrypted|cpf|cnpj|tax[_-]?id";
  private static final Pattern NAME_OF_A_SENSITIVE_FIELD =
      Pattern.compile("(?i)(?:cookie|" + SENSITIVE_NAME + ")$");

  // Um cabeçalho de cookies tem vários valores separados por ponto e vírgula, e solto ele vai até o
  // fim da linha. Não é uma das chaves abaixo porque nelas o valor solto para no separador.
  private static final Pattern COOKIE_HEADER =
      Pattern.compile("(?i)(cookie)" + SEPARATOR + "(?:" + QUOTED_VALUE + "|[^\\r\\n]+)");

  // Sem exigir começo de palavra: o nome costuma ter prefixo (NEXUS_PAGBANK_TOKEN, clientSecret).
  // Um valor solto pode ter o esquema de autorização na frente.
  private static final Pattern SENSITIVE_KEY_VALUE =
      Pattern.compile(
          "(?i)("
              + SENSITIVE_NAME
              + ")"
              + SEPARATOR
              + "(?:"
              + QUOTED_VALUE
              + "|'[^'\\r\\n]*+'?+"
              + "|\\[[^\\]\\r\\n]*+\\]?+"
              + "|(?:(?:basic|bearer|digest)\\s+)?[^\\s\",;&}]+)");
  private static final Pattern PASSWORD_IN_AN_ADDRESS =
      Pattern.compile("(://[^\\s/:@]*+:)[^\\s/@]++@");
  private static final Pattern APPLICATION_COOKIE =
      Pattern.compile("\\b(NEXUS_SESSION|XSRF-TOKEN|JSESSIONID)=[^;\\s\",]+");
  private static final Pattern INVITATION_TOKEN =
      Pattern.compile("(?<![A-Za-z0-9_-])[A-Za-z0-9_-]{43}(?![A-Za-z0-9_-])");

  // Todo código começa pela versão (000201), pelo indicador opcional de uso único (010211 ou
  // 010212) e pelo campo do recebedor (26), e termina na soma de verificação (6304 e quatro
  // hexadecimais). O nome do recebedor pode ter espaços: por isso procura o fim, e só na falta dele
  // para no primeiro espaço.
  private static final Pattern PIX_CODE =
      Pattern.compile(
          "(?<![0-9A-Za-z])000201(?:01021[12])?26\\d{2}"
              + "(?:[^\"\\r\\n]{0,1000}6304[0-9A-Fa-f]{4}|[^\\s\"]*+)");
  private static final Pattern BOLETO_NUMBER =
      Pattern.compile("(?<![0-9A-Za-z])\\d(?:[ .-]?\\d){43,47}(?![0-9A-Za-z])");

  private static final Pattern WRITTEN_DOCUMENT =
      Pattern.compile(
          "(?<![0-9A-Za-z])(?:\\d{3}\\.\\d{3}\\.\\d{3}-\\d{2}"
              + "|[0-9A-Z]{2}\\.[0-9A-Z]{3}\\.[0-9A-Z]{3}/[0-9A-Z]{4}-\\d{2})(?![0-9A-Za-z])");
  // Depois de um ponto, é a parte decimal de uma duração.
  private static final Pattern BARE_DOCUMENT =
      Pattern.compile("(?<![0-9A-Za-z.])(\\d{8}/?\\d{4}-?\\d{2}|\\d{9}-?\\d{2})(?![0-9A-Za-z])");

  // Um UUID, ou o identificador de um trace (32) ou de um span (16), que têm ao menos uma letra: só
  // com dígitos, os 16 são a forma de um cartão.
  private static final String IDENTIFIER =
      "(?<![0-9A-Za-z])(?:[0-9A-Fa-f]{8}(?:-[0-9A-Fa-f]{4}){3}-[0-9A-Fa-f]{12}"
          + "|(?=[0-9]*+[A-Fa-f])(?:[0-9A-Fa-f]{32}|[0-9A-Fa-f]{16}))(?![0-9A-Za-z])";

  // O identificador vem antes e é consumido inteiro, sem grupo: o número do cartão, no grupo, não
  // pode começar dentro dele nem entrar nele por um espaço ou hífen.
  private static final Pattern CARD_CANDIDATE =
      Pattern.compile(
          IDENTIFIER + "|(?<!\\d)((?:\\d(?:[ -](?!" + IDENTIFIER + "))?){12,18}\\d)(?!\\d)");

  // Só começa onde começa uma palavra, e só olha o domínio, que fica no texto. Sem as duas coisas,
  // um texto longo sem arroba levava um tempo proporcional ao quadrado do tamanho, e um domínio com
  // milhares de pontos estourava a pilha.
  private static final Pattern EMAIL =
      Pattern.compile(
          "(?<![A-Za-z0-9._%+-])([A-Za-z0-9._%+-])[A-Za-z0-9._%+-]*+"
              + "@(?=[A-Za-z0-9-]++\\.[A-Za-z0-9-])");

  private SensitiveDataRedactor() {}

  /**
   * O texto sem nada do que a classe descreve.
   *
   * <p>A ordem importa. O código Pix e o boleto saem antes dos números menores, que apagariam só um
   * pedaço deles e deixariam o resto.
   *
   * @param text texto que vai para o log; {@code null} volta como veio
   */
  public static String redact(String text) {
    if (text == null || text.isEmpty()) {
      return text;
    }
    String result = text;
    result = BEARER.matcher(result).replaceAll("$1" + REDACTED);
    result = JWT.matcher(result).replaceAll("$1" + REDACTED);
    result = COOKIE_HEADER.matcher(result).replaceAll("$1$2$3$4" + REDACTED);
    result = SENSITIVE_KEY_VALUE.matcher(result).replaceAll("$1$2$3$4" + REDACTED);
    result = PASSWORD_IN_AN_ADDRESS.matcher(result).replaceAll("$1" + REDACTED + "@");
    result = APPLICATION_COOKIE.matcher(result).replaceAll("$1=" + REDACTED);
    result = INVITATION_TOKEN.matcher(result).replaceAll(REDACTED);
    result = PIX_CODE.matcher(result).replaceAll(REDACTED);
    result = BOLETO_NUMBER.matcher(result).replaceAll(REDACTED);
    result = WRITTEN_DOCUMENT.matcher(result).replaceAll(REDACTED);
    result = redactNumbers(result, BARE_DOCUMENT, SensitiveDataRedactor::isDocument);
    result = redactNumbers(result, CARD_CANDIDATE, SensitiveDataRedactor::passesLuhn);
    return EMAIL.matcher(result).replaceAll("$1***@");
  }

  /**
   * O valor de um campo que chega separado do nome dele, como o atributo de um span: o nome pode
   * dizer que é um segredo, e o valor sozinho não.
   *
   * @param name nome do campo; {@code null} quando ele não tem um
   * @param value valor do campo; {@code null} volta como veio
   */
  static String redact(String name, String value) {
    boolean secret = name != null && NAME_OF_A_SENSITIVE_FIELD.matcher(name).find();
    return secret && value != null ? REDACTED : redact(value);
  }

  /**
   * Mascara os candidatos cujos dígitos, sem os separadores, passam na conta. O candidato é o grupo
   * do padrão; o que foi encontrado sem ele fica como está.
   */
  private static String redactNumbers(String text, Pattern candidate, Predicate<String> check) {
    return candidate
        .matcher(text)
        .replaceAll(found ->
            found.group(1) != null && check.test(found.group(1).replaceAll("[ /-]", ""))
                ? Matcher.quoteReplacement(REDACTED)
                : Matcher.quoteReplacement(found.group()));
  }

  /** Se os dois últimos dígitos são os verificadores de um CPF (11) ou de um CNPJ (14). */
  private static boolean isDocument(String digits) {
    int length = digits.length();
    // No CPF o peso cresce até 11 sem se repetir; no CNPJ volta a 2 depois de 9.
    int greatestWeight = length == 11 ? 11 : 9;
    return digits.charAt(length - 2) - '0' == checkDigit(digits, length - 2, greatestWeight)
        && digits.charAt(length - 1) - '0' == checkDigit(digits, length - 1, greatestWeight);
  }

  /** O verificador dos primeiros dígitos: módulo 11, com o peso 2 no último deles. */
  private static int checkDigit(String digits, int count, int greatestWeight) {
    int sum = 0;
    int weight = 2;
    for (int index = count - 1; index >= 0; index--) {
      sum += (digits.charAt(index) - '0') * weight;
      weight = weight == greatestWeight ? 2 : weight + 1;
    }
    int remainder = sum % 11;
    return remainder < 2 ? 0 : 11 - remainder;
  }

  /** A conta que todo número de cartão satisfaz, e que nove em cada dez outros números não. */
  private static boolean passesLuhn(String digits) {
    int sum = 0;
    boolean doubled = false;
    for (int index = digits.length() - 1; index >= 0; index--) {
      int digit = digits.charAt(index) - '0';
      if (doubled) {
        digit *= 2;
        if (digit > 9) {
          digit -= 9;
        }
      }
      sum += digit;
      doubled = !doubled;
    }
    return sum % 10 == 0;
  }
}
