package com.guilhermedosantoss.nexus.shared.domain.idempotency;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * O que uma requisição pediu, como o SHA-256 da sua forma canônica: distingue a repetição de uma
 * requisição de outra enviada com a mesma {@link IdempotencyKey}.
 *
 * <p>Só o hash é gravado, então o registro de idempotência não tem nada do conteúdo. Isso não é um
 * jeito de guardar segredos: o hash de um valor com poucas possibilidades, como um documento
 * pessoal, é descoberto testando todas. Quem monta uma forma canônica deixa esse tipo de dado fora
 * dela.
 *
 * <p>Cada tipo de requisição tem um lugar só que escreve a sua forma canônica ({@code
 * ProvisioningFingerprint}, {@code PurchaseFingerprint}). Uma quebra de linha separa os campos,
 * então nenhum campo pode conter uma: do contrário, mover texto de um campo para o vizinho passaria
 * despercebido.
 */
public record RequestFingerprint(String value) {

  private static final String SEPARATOR = "\n";
  private static final Pattern HEX_SHA_256 = Pattern.compile("[0-9a-f]{64}");

  public RequestFingerprint {
    Objects.requireNonNull(value, "value");
    if (!HEX_SHA_256.matcher(value).matches()) {
      throw new IllegalArgumentException("A fingerprint is a lower-case hex SHA-256");
    }
  }

  /**
   * A impressão de uma requisição.
   *
   * @param form o tipo da requisição e a versão da sua forma canônica, como {@code
   *     organization.create:v1}. A versão permite a forma evoluir sem uma nova jamais coincidir com
   *     um hash antigo
   * @param fields os campos normalizados, sempre na mesma ordem
   * @throws IllegalArgumentException se uma parte contém o separador
   */
  public static RequestFingerprint of(String form, String... fields) {
    StringBuilder canonical = new StringBuilder(single(form));
    for (String field : fields) {
      canonical.append(SEPARATOR).append(single(field));
    }
    byte[] bytes = canonical.toString().getBytes(StandardCharsets.UTF_8);
    return new RequestFingerprint(HexFormat.of().formatHex(sha256(bytes)));
  }

  private static String single(String part) {
    if (part.contains(SEPARATOR)) {
      throw new IllegalArgumentException("A field of a canonical form is a single line");
    }
    return part;
  }

  private static byte[] sha256(byte[] bytes) {
    try {
      return MessageDigest.getInstance("SHA-256").digest(bytes);
    } catch (NoSuchAlgorithmException impossible) {
      // Toda plataforma Java tem de oferecer SHA-256 (especificação de
      // java.security.MessageDigest).
      throw new IllegalStateException(impossible);
    }
  }
}
