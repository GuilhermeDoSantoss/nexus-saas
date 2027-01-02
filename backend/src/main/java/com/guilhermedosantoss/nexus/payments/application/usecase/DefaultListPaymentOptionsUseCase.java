package com.guilhermedosantoss.nexus.payments.application.usecase;

import com.guilhermedosantoss.nexus.payments.application.dto.PaymentOption;
import com.guilhermedosantoss.nexus.payments.application.dto.PaymentOptions;
import com.guilhermedosantoss.nexus.payments.application.port.CardPublicKeys;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentGateway;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentMethod;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import com.guilhermedosantoss.nexus.shared.domain.authorization.Permission;
import com.guilhermedosantoss.nexus.shared.domain.authorization.ResourceFacts;
import java.util.Objects;
import java.util.Optional;

/**
 * Implementação padrão de {@link ListPaymentOptionsUseCase}. Não abre transação: a resposta não
 * depende da organização, só do provedor deste ambiente.
 *
 * <p><b>Sem a chave, o cartão some da lista e os outros meios continuam.</b> Oferecê-lo assim mesmo
 * faria alguém digitar um cartão que a página não tem como cifrar.
 */
public final class DefaultListPaymentOptionsUseCase implements ListPaymentOptionsUseCase {

  private final PermissionGuard guard;
  private final Optional<PaymentGateway> gateway;
  private final CardPublicKeys cardKeys;

  /**
   * @param gateway o provedor deste ambiente; vazio onde não há compra disponível
   */
  public DefaultListPaymentOptionsUseCase(
      PermissionGuard guard, Optional<PaymentGateway> gateway, CardPublicKeys cardKeys) {
    this.guard = Objects.requireNonNull(guard, "guard");
    this.gateway = Objects.requireNonNull(gateway, "gateway");
    this.cardKeys = Objects.requireNonNull(cardKeys, "cardKeys");
  }

  @Override
  public PaymentOptions execute(TenantAccess access) {
    Objects.requireNonNull(access, "access");
    guard.require(access, Permission.PLAN_SUBSCRIBE, ResourceFacts.none());
    return gateway.map(this::optionsOf).orElse(PaymentOptions.NONE);
  }

  private PaymentOptions optionsOf(PaymentGateway provider) {
    return new PaymentOptions(
        Optional.of(provider.environment()),
        provider.methods().stream()
            .sorted()
            .flatMap(method -> option(provider, method).stream())
            .toList());
  }

  private Optional<PaymentOption> option(PaymentGateway provider, PaymentMethod method) {
    if (!provider.needsCard(method)) {
      return Optional.of(new PaymentOption(method, Optional.empty()));
    }
    return cardKeys.current().map(key -> new PaymentOption(method, Optional.of(key)));
  }
}
