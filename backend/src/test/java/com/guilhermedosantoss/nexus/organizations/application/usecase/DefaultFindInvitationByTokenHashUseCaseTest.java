package com.guilhermedosantoss.nexus.organizations.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.organizations.application.dto.InvitationLocator;
import com.guilhermedosantoss.nexus.shared.application.dto.ProviderEmail;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * A consulta pelo hash do token só pergunta ao banco com um SHA-256 ({@code ACC-04}); o endereço
 * verificado só é o endereço quando o provedor o marcou como verificado.
 */
class DefaultFindInvitationByTokenHashUseCaseTest {

  private final List<byte[]> asked = new ArrayList<>();
  private final InvitationLocator found =
      new InvitationLocator(
          TenantId.parse("7a1f6d2e-4b3c-4d5e-8f60-718293a4b5c6"), UUID.randomUUID());
  private final DefaultFindInvitationByTokenHashUseCase useCase =
      new DefaultFindInvitationByTokenHashUseCase(hash -> {
        asked.add(hash);
        return Optional.of(found);
      });

  @Test
  void anythingButAThirtyTwoByteHashIsNoInvitationWithoutAskingTheDatabase() {
    assertThat(useCase.find(null)).isEmpty();
    assertThat(useCase.find(new byte[31])).isEmpty();
    assertThat(useCase.find(new byte[33])).isEmpty();
    assertThat(asked).isEmpty();

    assertThat(useCase.find(new byte[32])).contains(found);
    assertThat(asked).hasSize(1);
  }

  @Test
  void anAddressCountsOnlyWhenTheProviderVerifiedIt() {
    assertThat(new ProviderEmail(Optional.of("a@example.com"), true).verifiedAddress())
        .contains("a@example.com");
    assertThat(new ProviderEmail(Optional.of("a@example.com"), false).verifiedAddress()).isEmpty();
    assertThat(new ProviderEmail(Optional.empty(), true).verifiedAddress()).isEmpty();
    assertThat(new ProviderEmail(Optional.of("a@example.com"), true).toString())
        .doesNotContain("a@example.com");
  }
}
