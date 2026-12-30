package com.guilhermedosantoss.nexus.payments.adapter.inbound.notification;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.PublicKey;
import java.security.Signature;
import java.security.SignatureException;
import java.security.spec.X509EncodedKeySpec;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Decide se uma mensagem veio mesmo do PagBank ({@code PAY-05}, {@code FR-PAY-12}, ADR-007, seção
 * 6). Só responde sim com uma prova na mão: sem o cabeçalho, ou com algo que não se consegue ler, a
 * resposta é não.
 *
 * <p><b>Um mecanismo em vigor, escolhido por quem configura a instalação</b> ({@link Mechanism}). O
 * provedor documenta dois, em produtos diferentes. Aceitar qualquer um deles deixaria a decisão com
 * o mais fraco, e bastaria configurar o token da conta, que também serve para chamar o provedor,
 * para abrir uma segunda porta sem ninguém ter pedido. O cabeçalho do mecanismo que não foi
 * escolhido não prova nada, mesmo que a credencial dele exista.
 *
 * <p>A prova é calculada sobre os bytes como chegaram. Um corpo lido e escrito de novo é outro
 * corpo, e nenhuma prova conferiria.
 */
public final class PagBankAuthenticity {

  static final String SIGNATURE_HEADER = "x-payload-signature";
  static final String DIGEST_HEADER = "x-authenticity-token";

  /**
   * Os mecanismos que a documentação oficial descreve. Os nomes são os dos cabeçalhos, porque é
   * assim que a pessoa que configura a conta os encontra lá.
   */
  public enum Mechanism {
    /** Nenhuma mensagem é tida como do provedor. É o padrão. */
    NONE,

    /**
     * O que a documentação da API de Pedidos indica para as notificações de um pedido: SHA-256 do
     * token da conta, um hífen e o corpo, em hexadecimal minúsculo.
     *
     * <p>É mais fraco do que uma assinatura. O segredo é compartilhado: quem o conhece forja uma
     * mensagem. E quem tem uma mensagem legítima consegue acrescentar bytes a ela e calcular o
     * resumo do resultado sem conhecer o token. As duas coisas são contidas fora daqui: o leitor
     * recusa o que vier depois da mensagem ({@link PagBankMessage}), e nada do que ela afirma sobre
     * o pagamento é acreditado.
     */
    X_AUTHENTICITY_TOKEN,

    /**
     * O da API de Notificação, outro produto do provedor: assinaturas ECDSA do corpo ({@code
     * SHA256withECDSA}), conferidas com a chave pública que ele publica para isso. O que fica
     * guardado aqui não serve para forjar uma mensagem.
     */
    X_PAYLOAD_SIGNATURE
  }

  /**
   * Quantas assinaturas de uma mensagem são conferidas. Cada uma custa uma operação de chave
   * pública, gasta por conta de quem envia; o provedor manda uma, ou duas enquanto troca a chave.
   */
  private static final int MOST_SIGNATURES = 4;

  private final Mechanism mechanism;
  private final List<PublicKey> webhookKeys;
  private final String accountToken;

  private PagBankAuthenticity(
      Mechanism mechanism, List<PublicKey> webhookKeys, String accountToken) {
    this.mechanism = mechanism;
    this.webhookKeys = webhookKeys;
    this.accountToken = accountToken;
  }

  /**
   * Só a credencial do mecanismo escolhido é lida. A outra pode existir por outro motivo e não muda
   * o que esta instalação aceita.
   *
   * @param mechanism o que prova a origem de uma mensagem nesta instalação
   * @param webhookPublicKeys as chaves que o provedor publica para conferir as notificações, como
   *     ele as publica: Base64 da forma X.509. Mais de uma enquanto ele troca a chave
   * @param accountToken o token da conta no provedor
   * @throws IllegalArgumentException se falta a credencial do mecanismo escolhido ou se uma chave
   *     não pode ser lida. Impede a aplicação de subir: a alternativa é recusar toda notificação e
   *     só descobrir depois
   */
  public static PagBankAuthenticity of(
      Mechanism mechanism, List<String> webhookPublicKeys, String accountToken) {
    Objects.requireNonNull(mechanism, "mechanism");
    Objects.requireNonNull(webhookPublicKeys, "webhookPublicKeys");
    Objects.requireNonNull(accountToken, "accountToken");
    return switch (mechanism) {
      case NONE -> new PagBankAuthenticity(mechanism, List.of(), "");
      case X_AUTHENTICITY_TOKEN -> {
        // Com o token em branco, qualquer um calcularia o resumo.
        if (accountToken.isBlank()) {
          throw withoutCredential(DIGEST_HEADER, "the token of the account");
        }
        yield new PagBankAuthenticity(mechanism, List.of(), accountToken.strip());
      }
      case X_PAYLOAD_SIGNATURE -> {
        if (webhookPublicKeys.isEmpty()) {
          throw withoutCredential(SIGNATURE_HEADER, "a webhook public key");
        }
        yield new PagBankAuthenticity(
            mechanism, webhookPublicKeys.stream().map(PagBankAuthenticity::key).toList(), "");
      }
    };
  }

  private static IllegalArgumentException withoutCredential(String header, String missing) {
    return new IllegalArgumentException(
        "Notifications proven by " + header + " need " + missing + ", which is not configured");
  }

  private static PublicKey key(String encoded) {
    try {
      return KeyFactory.getInstance("EC")
          .generatePublic(new X509EncodedKeySpec(Base64.getDecoder().decode(encoded.strip())));
    } catch (GeneralSecurityException | IllegalArgumentException unreadable) {
      throw new IllegalArgumentException(
          "A webhook public key is not the Base64 of an elliptic curve key in X.509 form",
          unreadable);
    }
  }

  /** O mecanismo em vigor, para quem precisa dizer por que uma mensagem foi recusada. */
  Mechanism mechanism() {
    return mechanism;
  }

  /**
   * Se o mecanismo em vigor prova que o PagBank enviou {@code body}.
   *
   * @param signatures os valores de {@value #SIGNATURE_HEADER}, como vieram
   * @param digests os valores de {@value #DIGEST_HEADER}, como vieram
   * @param body os bytes da requisição, como vieram
   */
  boolean proves(List<String> signatures, List<String> digests, byte[] body) {
    return switch (mechanism) {
      case NONE -> false;
      case X_AUTHENTICITY_TOKEN -> isDigested(digests, body);
      case X_PAYLOAD_SIGNATURE -> isSigned(signatures, body);
    };
  }

  private boolean isSigned(List<String> headers, byte[] body) {
    return headers.stream()
        .flatMap(PagBankAuthenticity::separated)
        .limit(MOST_SIGNATURES)
        .map(PagBankAuthenticity::decoded)
        .flatMap(Optional::stream)
        .anyMatch(
            signature -> webhookKeys.stream().anyMatch(key -> verifies(key, signature, body)));
  }

  /** O provedor documenta uma assinatura por valor, ou uma lista, também entre colchetes. */
  private static Stream<String> separated(String header) {
    return Arrays.stream(header.replaceAll("[\\[\\]\\s]", "").split(","))
        .filter(value -> !value.isEmpty());
  }

  private static Optional<byte[]> decoded(String signature) {
    try {
      return Optional.of(Base64.getDecoder().decode(signature));
    } catch (IllegalArgumentException notBase64) {
      return Optional.empty();
    }
  }

  private static boolean verifies(PublicKey key, byte[] signature, byte[] body) {
    try {
      Signature verifier = Signature.getInstance("SHA256withECDSA");
      verifier.initVerify(key);
      verifier.update(body);
      return verifier.verify(signature);
    } catch (SignatureException malformed) {
      // Bytes que nem assinatura são. É o que o remetente escreveu, e não uma falha daqui.
      return false;
    } catch (GeneralSecurityException impossible) {
      throw new IllegalStateException("The signature cannot be checked", impossible);
    }
  }

  private boolean isDigested(List<String> headers, byte[] body) {
    byte[] expected = digest(accountToken, body);
    return headers.stream()
        .map(received -> received.getBytes(StandardCharsets.UTF_8))
        // Em tempo constante: quanto demora não pode dizer quanto do valor estava certo.
        .anyMatch(received -> MessageDigest.isEqual(expected, received));
  }

  private static byte[] digest(String token, byte[] body) {
    try {
      MessageDigest sha256 = MessageDigest.getInstance("SHA-256");
      sha256.update((token + "-").getBytes(StandardCharsets.UTF_8));
      return HexFormat.of().formatHex(sha256.digest(body)).getBytes(StandardCharsets.US_ASCII);
    } catch (NoSuchAlgorithmException impossible) {
      throw new IllegalStateException("Every Java platform has SHA-256", impossible);
    }
  }
}
