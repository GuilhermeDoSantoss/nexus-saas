package com.guilhermedosantoss.nexus.shared.domain.tenant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * Fixa o identificador de quem age. É sempre produzido pela plataforma; de fora ele só chega como
 * texto numa rota, num corpo ou num cursor, e é lido com rigor.
 */
class IdentityIdTest {

  @Test
  void wrapsAVersion4Identifier() {
    UUID generated = UUID.randomUUID();

    IdentityId identityId = new IdentityId(generated);

    assertThat(identityId.value()).isEqualTo(generated);
    assertThat(identityId).hasToString(generated.toString());
  }

  /**
   * Um valor inválido só pode vir do código da plataforma, então é um defeito, não um erro do
   * cliente.
   */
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

  /** Os dois tipos de identificador nunca são iguais, nem com o mesmo UUID. */
  @Test
  void isNeverEqualToATenantIdentifier() {
    UUID shared = UUID.randomUUID();

    assertThat((Object) new IdentityId(shared)).isNotEqualTo(new TenantId(shared));
  }

  /** Uma rota que cita um membro o lê como o segmento da organização: só a versão 4 canônica. */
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
          // Detalhe constante: o texto recusado nunca é repetido.
          .hasMessage("The identity identifier must be a UUID version 4.");
    }
  }
}
