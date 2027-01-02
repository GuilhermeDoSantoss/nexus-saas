package com.guilhermedosantoss.nexus.shared.domain.tenant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Fixa o que conta como identificador de organização.
 *
 * <p>Este valor é a primeira barreira entre um segmento de rota digitado por um cliente e a
 * configuração da sessão do banco que comanda a Row-Level Security, então tanto a forma aceita
 * quanto o modo de relatar uma recusa fazem parte do contrato de segurança.
 */
class TenantIdTest {

  private static final String CANONICAL = "6f1c1c62-4b1e-4a57-9d3c-0d3a5c0a7b11";

  @Test
  void acceptsACanonicalVersion4Identifier() {
    TenantId tenantId = TenantId.parse(CANONICAL);

    assertThat(tenantId.value()).isEqualTo(UUID.fromString(CANONICAL));
    assertThat(tenantId).hasToString(CANONICAL);
  }

  /**
   * A forma em texto é a que chega à configuração do banco, então não pode depender de maiúsculas e
   * minúsculas da entrada.
   */
  @Test
  void normalizesLetterCaseSoOneTenantHasOneTextForm() {
    TenantId fromUpperCase = TenantId.parse(CANONICAL.toUpperCase());

    assertThat(fromUpperCase).isEqualTo(TenantId.parse(CANONICAL)).hasToString(CANONICAL);
  }

  @Test
  void acceptsARandomlyGeneratedIdentifier() {
    UUID generated = UUID.randomUUID();

    assertThat(new TenantId(generated).value()).isEqualTo(generated);
  }

  /**
   * Cada valor é algo que um cliente pode pôr numa rota. As formas tolerantes são as que mais
   * importam: {@code UUID.fromString} aceitaria a encurtada, dando duas grafias a uma organização.
   */
  @ParameterizedTest
  @NullSource
  @ValueSource(
      strings = {
        "",
        " ",
        "not-a-uuid",
        "6f1c1c62-4b1e-4a57-9d3c-0d3a5c0a7b1",
        "6f1c1c62-4b1e-4a57-9d3c-0d3a5c0a7b111",
        " 6f1c1c62-4b1e-4a57-9d3c-0d3a5c0a7b11",
        "6f1c1c62-4b1e-4a57-9d3c-0d3a5c0a7b11\n",
        "6f1c1c624b1e4a579d3c0d3a5c0a7b11",
        "{6f1c1c62-4b1e-4a57-9d3c-0d3a5c0a7b11}",
        "1-1-4-8-1",
        "6f1c1c62-4b1e-4a57-9d3c-0d3a5c0a7g11",
        // Outras versões e variantes: bem formadas, mas não são o que a plataforma emite.
        "00000000-0000-0000-0000-000000000000",
        "6f1c1c62-4b1e-1a57-9d3c-0d3a5c0a7b11",
        "6f1c1c62-4b1e-7a57-9d3c-0d3a5c0a7b11",
        "6f1c1c62-4b1e-4a57-cd3c-0d3a5c0a7b11",
        "6f1c1c62-4b1e-4a57-9d3c-0d3a5c0a7b11' or '1'='1"
      })
  void rejectsEverythingThatIsNotACanonicalVersion4Identifier(String text) {
    InvalidTenantIdException failure =
        catchThrowableOfType(InvalidTenantIdException.class, () -> TenantId.parse(text));

    assertThat(failure).isNotNull();
    assertThat(failure.code()).isEqualTo(InvalidTenantIdException.CODE);
    assertThat(failure.code().value()).isEqualTo("tenant.invalid_identifier");
    assertThat(failure.category()).isEqualTo(ErrorCategory.INVALID_INPUT);
  }

  /** O texto recusado é controlado por quem ataca: repeti-lo refletiria a entrada nas respostas. */
  @Test
  void rejectionNeverRepeatsTheSuppliedText() {
    String hostile = "<script>alert(1)</script>";

    InvalidTenantIdException failure =
        catchThrowableOfType(InvalidTenantIdException.class, () -> TenantId.parse(hostile));

    assertThat(failure.detail())
        .isEqualTo("The tenant identifier must be a UUID version 4.")
        .doesNotContain(hostile);
  }

  /** Um UUID bem formado de outra versão é recusado também pelo construtor, não só por parse. */
  @Test
  void constructorRejectsOtherVersions() {
    UUID nameBased = UUID.nameUUIDFromBytes(new byte[] {1});

    InvalidTenantIdException failure =
        catchThrowableOfType(InvalidTenantIdException.class, () -> new TenantId(nameBased));

    assertThat(failure).isNotNull();
  }

  /** Um objeto UUID nulo é erro de programação, não entrada de cliente, e é relatado assim. */
  @Test
  void constructorRejectsNull() {
    assertThatNullPointerException().isThrownBy(() -> new TenantId(null));
  }

  @Test
  void identifiersWithTheSameValueAreEqual() {
    assertThat(TenantId.parse(CANONICAL))
        .isEqualTo(new TenantId(UUID.fromString(CANONICAL)))
        .hasSameHashCodeAs(new TenantId(UUID.fromString(CANONICAL)))
        .isNotEqualTo(new TenantId(UUID.randomUUID()));
  }
}
