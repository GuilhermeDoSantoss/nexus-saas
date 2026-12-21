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
 * Pins what counts as a tenant identifier.
 *
 * <p>This value is the first barrier between a route segment typed by a client and the database
 * session setting that drives Row-Level Security, so both the accepted form and the way a rejection
 * is reported are part of the security contract.
 */
class TenantIdTest {

  private static final String CANONICAL = "6f1c1c62-4b1e-4a57-9d3c-0d3a5c0a7b11";

  @Test
  void acceptsACanonicalVersion4Identifier() {
    TenantId tenantId = TenantId.parse(CANONICAL);

    assertThat(tenantId.value()).isEqualTo(UUID.fromString(CANONICAL));
    assertThat(tenantId).hasToString(CANONICAL);
  }

  /** The text form is what reaches the database setting, so it must not depend on input case. */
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
   * Each value is something a client can put in a route. The lenient forms matter most: {@code
   * UUID.fromString} would accept the shortened one, giving one tenant two spellings.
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
        // Other versions and variants: well formed, but not what the platform issues.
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

  /** The rejected text is attacker-controlled: echoing it would reflect input into responses. */
  @Test
  void rejectionNeverRepeatsTheSuppliedText() {
    String hostile = "<script>alert(1)</script>";

    InvalidTenantIdException failure =
        catchThrowableOfType(InvalidTenantIdException.class, () -> TenantId.parse(hostile));

    assertThat(failure.detail())
        .isEqualTo("The tenant identifier must be a UUID version 4.")
        .doesNotContain(hostile);
  }

  /**
   * A well-formed UUID of another version is rejected by the constructor too, not only by parse.
   */
  @Test
  void constructorRejectsOtherVersions() {
    UUID nameBased = UUID.nameUUIDFromBytes(new byte[] {1});

    InvalidTenantIdException failure =
        catchThrowableOfType(InvalidTenantIdException.class, () -> new TenantId(nameBased));

    assertThat(failure).isNotNull();
  }

  /** A null UUID object is a programming error, not client input, and is reported as such. */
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
