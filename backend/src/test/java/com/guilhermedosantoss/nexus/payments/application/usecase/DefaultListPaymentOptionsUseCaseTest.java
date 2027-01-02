package com.guilhermedosantoss.nexus.payments.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.access.application.usecase.DefaultPermissionGuard;
import com.guilhermedosantoss.nexus.access.domain.authorization.RolePermissionMatrix;
import com.guilhermedosantoss.nexus.payments.application.dto.CardPublicKey;
import com.guilhermedosantoss.nexus.payments.application.dto.PaymentOption;
import com.guilhermedosantoss.nexus.payments.application.port.CardPublicKeys;
import com.guilhermedosantoss.nexus.payments.application.port.ChargeObservation;
import com.guilhermedosantoss.nexus.payments.application.port.ChargeOutcome;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentGateway;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentProvider;
import com.guilhermedosantoss.nexus.payments.domain.payment.Payer;
import com.guilhermedosantoss.nexus.payments.domain.payment.Payment;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentMethod;
import com.guilhermedosantoss.nexus.payments.domain.payment.ProviderReference;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionDeniedException;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;
import com.guilhermedosantoss.nexus.testsupport.SyntheticCardKey;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * O que a tela de contratação pode oferecer (PAY-08): só o que funciona agora, e só a quem compra.
 */
class DefaultListPaymentOptionsUseCaseTest {

  private static final CardPublicKeys NOBODY_ASKS =
      () -> {
        throw new AssertionError("The key is asked for without need");
      };

  @Test
  void aCardComesWithTheKeyThatProtectsIt() {
    assertThat(
            options(
                Set.of(PaymentMethod.CREDIT_CARD, PaymentMethod.PIX),
                Set.of(PaymentMethod.CREDIT_CARD),
                () -> Optional.of(SyntheticCardKey.KEY)))
        .containsExactly(
            new PaymentOption(PaymentMethod.PIX, Optional.empty()),
            new PaymentOption(PaymentMethod.CREDIT_CARD, Optional.of(SyntheticCardKey.KEY)));
  }

  /** Oferecido sem a chave, ele faria alguém digitar um cartão que a página não pode cifrar. */
  @Test
  void withoutTheKeyTheCardIsNotOfferedAndThePixIs() {
    assertThat(
            options(
                Set.of(PaymentMethod.CREDIT_CARD, PaymentMethod.PIX),
                Set.of(PaymentMethod.CREDIT_CARD),
                Optional::empty))
        .containsExactly(new PaymentOption(PaymentMethod.PIX, Optional.empty()));
  }

  /** O provedor do laboratório cobra por cartão sem pedir um, e não tem chave a dar. */
  @Test
  void aProviderThatNeedsNoCardIsNotAskedForAKey() {
    assertThat(options(Set.of(PaymentMethod.values()), Set.of(), NOBODY_ASKS))
        .extracting(PaymentOption::method)
        .containsExactly(PaymentMethod.PIX, PaymentMethod.DEBIT_CARD, PaymentMethod.CREDIT_CARD);
  }

  @Test
  void whereNothingIsSoldThereIsNoOption() {
    assertThat(useCase(Optional.empty(), NOBODY_ASKS).execute(access(TenantRole.OWNER))).isEmpty();
  }

  /** GOV-25: só o OWNER compra, e os outros papéis nem fazem o provedor ser consultado. */
  @ParameterizedTest
  @EnumSource(value = TenantRole.class, mode = EnumSource.Mode.EXCLUDE, names = "OWNER")
  void onlyWhoCanBuySeesHow(TenantRole role) {
    ListPaymentOptionsUseCase useCase =
        useCase(Optional.of(new Catalog(Set.of(PaymentMethod.CREDIT_CARD), Set.of())), NOBODY_ASKS);

    assertThatThrownBy(() -> useCase.execute(access(role)))
        .isInstanceOf(PermissionDeniedException.class);
  }

  private static List<PaymentOption> options(
      Set<PaymentMethod> methods, Set<PaymentMethod> withCard, CardPublicKeys keys) {
    return useCase(Optional.of(new Catalog(methods, withCard)), keys)
        .execute(access(TenantRole.OWNER));
  }

  private static ListPaymentOptionsUseCase useCase(
      Optional<PaymentGateway> gateway, CardPublicKeys keys) {
    return new DefaultListPaymentOptionsUseCase(
        new DefaultPermissionGuard(RolePermissionMatrix.standard()), gateway, keys);
  }

  private static TenantAccess access(TenantRole role) {
    return new TenantAccess(
        new TenantContext(new TenantId(UUID.randomUUID()), new IdentityId(UUID.randomUUID())),
        role);
  }

  /** O que um provedor diz de si, sem cobrar nada. */
  private record Catalog(Set<PaymentMethod> methods, Set<PaymentMethod> withCard)
      implements PaymentGateway {

    @Override
    public boolean needsCard(PaymentMethod method) {
      return withCard.contains(method);
    }

    @Override
    public Optional<CardPublicKey> cardPublicKey() {
      throw new AssertionError("The key comes from the port that remembers it");
    }

    @Override
    public PaymentProvider provider() {
      throw new AssertionError("Nothing is charged here");
    }

    @Override
    public ChargeOutcome requestCharge(Payment payment, Payer payer) {
      throw new AssertionError("Nothing is charged here");
    }

    @Override
    public ChargeObservation findCharge(ProviderReference reference) {
      throw new AssertionError("Nothing is charged here");
    }
  }
}
