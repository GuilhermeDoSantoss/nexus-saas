package com.guilhermedosantoss.nexus.shared.domain.tenant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Pins the identifier of whoever acts. It is produced by the platform, never parsed from input. */
class IdentityIdTest {

  @Test
  void wrapsAVersion4Identifier() {
    UUID generated = UUID.randomUUID();

    IdentityId identityId = new IdentityId(generated);

    assertThat(identityId.value()).isEqualTo(generated);
    assertThat(identityId).hasToString(generated.toString());
  }

  /** An invalid value can only come from platform code, so it is a defect, not a client error. */
  @Test
  void rejectsOtherVersionsAsAProgrammingError() {
    assertThatIllegalArgumentException()
        .isThrownBy(() -> new IdentityId(new UUID(0L, 0L)))
        .withMessageContaining("UUID version 4");
    assertThatIllegalArgumentException()
        .isThrownBy(() -> new IdentityId(UUID.nameUUIDFromBytes(new byte[] {1})));
  }

  @Test
  void rejectsNull() {
    assertThatNullPointerException().isThrownBy(() -> new IdentityId(null));
  }

  /** The two identifier types never compare equal, even over the same UUID. */
  @Test
  void isNeverEqualToATenantIdentifier() {
    UUID shared = UUID.randomUUID();

    assertThat((Object) new IdentityId(shared)).isNotEqualTo(new TenantId(shared));
  }

  /** A route that names a member reads it like the tenant segment: canonical version 4 only. */
  @Test
  void parsesOnlyTheCanonicalVersion4Text() {
    UUID value = UUID.randomUUID();

    assertThat(IdentityId.parse(value.toString()).value()).isEqualTo(value);
    assertThat(IdentityId.parse(value.toString().toUpperCase()).value()).isEqualTo(value);
    for (String invalid :
        new String[] {
          null,
          "",
          "1-1-1-1-1",
          "not-an-identifier",
          "00000000-0000-1000-8000-000000000000",
          value + " ",
          value.toString().replace("-", "")
        }) {
      assertThatThrownBy(() -> IdentityId.parse(invalid))
          .as(String.valueOf(invalid))
          .isInstanceOf(InvalidIdentityIdException.class)
          .hasFieldOrPropertyWithValue("code", InvalidIdentityIdException.CODE)
          // Constant detail: the rejected text is never echoed.
          .hasMessage("The identity identifier must be a UUID version 4.");
    }
  }
}
