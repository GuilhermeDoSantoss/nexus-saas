package com.guilhermedosantoss.nexus.payments.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.access.application.usecase.DefaultPermissionGuard;
import com.guilhermedosantoss.nexus.access.domain.authorization.RolePermissionMatrix;
import com.guilhermedosantoss.nexus.payments.application.dto.CardAuthenticationSession;
import com.guilhermedosantoss.nexus.payments.application.dto.CardPublicKey;
import com.guilhermedosantoss.nexus.payments.application.dto.PaymentEnvironment;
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
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * Abrir a autenticação de um cartão (PAY-09): só quem compra, só onde há um meio que a exija, e
 * nenhuma chamada ao provedor antes disso.
 */
class DefaultOpenCardAuthenticationUseCaseTest {

  private static final CardAuthenticationSession SESSION =
      new CardAuthenticationSession("sessao-sintetica", Instant.parse("2027-01-02T15:00:00Z"));
  private static final Set<PaymentMethod> EVERYTHING = Set.of(PaymentMethod.values());

  private int opened;

  @Test
  void whoBuysReceivesTheSessionOfTheProvider() {
    assertThat(open(TenantRole.OWNER, EVERYTHING, EVERYTHING, Optional.of(SESSION)))
        .isSameAs(SESSION);
    assertThat(opened).isEqualTo(1);
  }

  /** GOV-25: cada sessão é uma chamada ao provedor em nome da conta. */
  @ParameterizedTest
  @EnumSource(value = TenantRole.class, mode = EnumSource.Mode.EXCLUDE, names = "OWNER")
  void onlyWhoCanBuyOpensOne(TenantRole role) {
    assertThatThrownBy(() -> open(role, EVERYTHING, EVERYTHING, Optional.of(SESSION)))
        .isInstanceOf(PermissionDeniedException.class);
    assertThat(opened).isZero();
  }

  /** Sem o débito, e com um provedor que cobra por ele sem pedir o cartão, não há o que abrir. */
  @Test
  void whereNoMethodNeedsItNothingIsAsked() {
    Set<PaymentMethod> withoutDebit = Set.of(PaymentMethod.PIX, PaymentMethod.CREDIT_CARD);

    for (Set<PaymentMethod> withCard : Set.of(EVERYTHING, withoutDebit)) {
      assertRefused(
          () -> open(TenantRole.OWNER, withoutDebit, withCard, Optional.of(SESSION)),
          ErrorCategory.RULE_VIOLATION,
          "payment.method_unavailable");
    }
    assertRefused(
        () -> open(TenantRole.OWNER, EVERYTHING, withoutDebit, Optional.of(SESSION)),
        ErrorCategory.RULE_VIOLATION,
        "payment.method_unavailable");
    assertThat(opened).isZero();
  }

  @Test
  void whereNothingIsSoldThereIsNothingToOpen() {
    OpenCardAuthenticationUseCase useCase =
        new DefaultOpenCardAuthenticationUseCase(
            new DefaultPermissionGuard(RolePermissionMatrix.standard()), Optional.empty());

    assertRefused(
        () -> useCase.execute(access(TenantRole.OWNER)),
        ErrorCategory.DEPENDENCY_UNAVAILABLE,
        "payment.purchases_unavailable");
  }

  @Test
  void aProviderThatDidNotOpenItIsReportedAsSuch() {
    assertRefused(
        () -> open(TenantRole.OWNER, EVERYTHING, EVERYTHING, Optional.empty()),
        ErrorCategory.DEPENDENCY_UNAVAILABLE,
        "payment.card_authentication_unavailable");
    assertThat(opened).isEqualTo(1);
  }

  private static void assertRefused(ThrowingCallable call, ErrorCategory category, String code) {
    assertThatThrownBy(call)
        .isInstanceOfSatisfying(
            NexusException.class,
            refused -> {
              assertThat(refused.category()).isEqualTo(category);
              assertThat(refused.code().value()).isEqualTo(code);
            });
  }

  private CardAuthenticationSession open(
      TenantRole role,
      Set<PaymentMethod> methods,
      Set<PaymentMethod> withCard,
      Optional<CardAuthenticationSession> session) {
    return new DefaultOpenCardAuthenticationUseCase(
            new DefaultPermissionGuard(RolePermissionMatrix.standard()),
            Optional.of(new Provider(methods, withCard, session)))
        .execute(access(role));
  }

  private static TenantAccess access(TenantRole role) {
    return new TenantAccess(
        new TenantContext(new TenantId(UUID.randomUUID()), new IdentityId(UUID.randomUUID())),
        role);
  }

  /** Um provedor que só autentica cartões, e conta quantas vezes o fez. */
  private final class Provider implements PaymentGateway {

    private final Set<PaymentMethod> methods;
    private final Set<PaymentMethod> withCard;
    private final Optional<CardAuthenticationSession> session;

    private Provider(
        Set<PaymentMethod> methods,
        Set<PaymentMethod> withCard,
        Optional<CardAuthenticationSession> session) {
      this.methods = methods;
      this.withCard = withCard;
      this.session = session;
    }

    @Override
    public Set<PaymentMethod> methods() {
      return methods;
    }

    @Override
    public boolean needsCard(PaymentMethod method) {
      return withCard.contains(method);
    }

    @Override
    public Optional<CardAuthenticationSession> openCardAuthentication() {
      opened++;
      return session;
    }

    @Override
    public PaymentEnvironment environment() {
      throw new AssertionError("Nothing is shown here");
    }

    @Override
    public PaymentProvider provider() {
      throw new AssertionError("Nothing is charged here");
    }

    @Override
    public Optional<CardPublicKey> cardPublicKey() {
      throw new AssertionError("Nothing is encrypted here");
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
