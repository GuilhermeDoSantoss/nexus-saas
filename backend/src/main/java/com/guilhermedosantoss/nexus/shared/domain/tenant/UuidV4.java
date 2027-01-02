package com.guilhermedosantoss.nexus.shared.domain.tenant;

import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * A única definição de "UUID versão 4" que os identificadores deste pacote usam.
 *
 * <p>O blueprint fixa os identificadores de organização e de identidade como UUIDs aleatórios
 * (versão 4). Manter a conferência num lugar só impede {@link TenantId} e {@link IdentityId} de
 * divergirem.
 */
final class UuidV4 {

  /**
   * Texto canônico 8-4-4-4-12, com o dígito de versão {@code 4} e a variante da RFC 9562.
   *
   * <p>O padrão explícito existe porque {@link UUID#fromString(String)} é tolerante: aceita grupos
   * encurtados, como {@code 1-1-1-1-1}, então dois textos diferentes poderiam nomear a mesma
   * organização. O tamanho fixo também limita a entrada antes de qualquer interpretação.
   */
  private static final Pattern CANONICAL_TEXT =
      Pattern.compile(
          "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-4[0-9a-fA-F]{3}-[89abAB][0-9a-fA-F]{3}-[0-9a-fA-F]{12}");

  private static final int VERSION_RANDOM = 4;
  private static final int VARIANT_RFC_9562 = 2;

  private UuidV4() {}

  static boolean isVersion4(UUID value) {
    return value.version() == VERSION_RANDOM && value.variant() == VARIANT_RFC_9562;
  }

  /** Devolve o UUID escrito em {@code text}, ou vazio quando não é um versão 4 canônico. */
  static Optional<UUID> parse(String text) {
    if (text == null || !CANONICAL_TEXT.matcher(text).matches()) {
      return Optional.empty();
    }
    return Optional.of(UUID.fromString(text));
  }
}
