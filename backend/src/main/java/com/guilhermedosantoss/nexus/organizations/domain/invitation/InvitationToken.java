package com.guilhermedosantoss.nexus.organizations.domain.invitation;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * O segredo que permite ao destinatário aceitar um convite ({@code ACC-03}).
 *
 * <p>São 256 bits de {@link SecureRandom}, em 43 caracteres Base64 próprios para URL, sem
 * preenchimento. Só o SHA-256 dele é gravado ({@link #hash()}): um token aleatório assim não
 * precisa de um hash lento (que existe para senhas de baixa entropia), e é um hash exato que
 * permite à aceitação encontrar o convite. O próprio token existe em memória entre a criação e a
 * resposta dela, e em mais lugar nenhum: nem no banco, nem em logs, auditoria, métricas, mensagens
 * de exceção ou respostas posteriores. Ele não pode ser recuperado; perder um token significa
 * revogar o convite e convidar de novo.
 */
public final class InvitationToken {

  private static final int BYTES = 32;

  /**
   * O formato de um token em trânsito: 256 bits aleatórios, base64url sem preenchimento (43
   * caracteres).
   */
  public static final String SHAPE_PATTERN = "[A-Za-z0-9_-]{43}";

  private static final Pattern SHAPE = Pattern.compile(SHAPE_PATTERN);
  private static final SecureRandom RANDOM = new SecureRandom();

  private final String value;

  private InvitationToken(String value) {
    this.value = value;
  }

  /** Um token novo e imprevisível. */
  public static InvitationToken generate() {
    byte[] bytes = new byte[BYTES];
    RANDOM.nextBytes(bytes);
    return new InvitationToken(Base64.getUrlEncoder().withoutPadding().encodeToString(bytes));
  }

  /**
   * O token que uma pessoa apresenta para aceitar um convite ({@code ACC-04}), se tem o formato de
   * um: exatamente 43 caracteres Base64 próprios para URL. Qualquer outra coisa não é token nenhum,
   * e quem chama responde exatamente como a um token que nenhum convite tem.
   */
  public static Optional<InvitationToken> parse(String text) {
    return text != null && SHAPE.matcher(text).matches()
        ? Optional.of(new InvitationToken(text))
        : Optional.empty();
  }

  /** O texto entregue uma vez a quem convida, para passar ao destinatário. */
  public String value() {
    return value;
  }

  /** O SHA-256 do texto do token: a única forma que é gravada. */
  public byte[] hash() {
    try {
      return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.US_ASCII));
    } catch (NoSuchAlgorithmException impossible) {
      // Toda plataforma Java é obrigada a oferecer SHA-256.
      throw new IllegalStateException(impossible);
    }
  }

  /** Nunca imprime o segredo. */
  @Override
  public String toString() {
    return "InvitationToken[<redacted>]";
  }
}
