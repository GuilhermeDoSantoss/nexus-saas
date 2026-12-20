package com.guilhermedosantoss.nexus.shared.domain.tenant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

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
}
