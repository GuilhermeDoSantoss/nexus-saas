package com.guilhermedosantoss.nexus.payments.application.usecase;

import com.guilhermedosantoss.nexus.payments.application.dto.CardAuthenticationSession;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentGateway;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentMethod;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import com.guilhermedosantoss.nexus.shared.domain.authorization.Permission;
import com.guilhermedosantoss.nexus.shared.domain.authorization.ResourceFacts;
import java.util.Objects;
import java.util.Optional;

/**
 * Implementação padrão de {@link OpenCardAuthenticationUseCase}. Não abre transação: nada aqui lê
 * ou grava, e a chamada ao provedor não pode segurar uma conexão do banco.
 *
 * <p>Não pergunta se a compra seria aceita. Quem decide isso é a compra, sob o lock do plano, e uma
 * resposta dada agora já poderia estar velha quando o banco terminasse de autenticar.
 */
public final class DefaultOpenCardAuthenticationUseCase implements OpenCardAuthenticationUseCase {

  private final PermissionGuard guard;
  private final Optional<PaymentGateway> gateway;

  /**
   * @param gateway o provedor deste ambiente; vazio onde não há compra disponível
   */
  public DefaultOpenCardAuthenticationUseCase(
      PermissionGuard guard, Optional<PaymentGateway> gateway) {
    this.guard = Objects.requireNonNull(guard, "guard");
    this.gateway = Objects.requireNonNull(gateway, "gateway");
  }

  @Override
  public CardAuthenticationSession execute(TenantAccess access) {
    Objects.requireNonNull(access, "access");
    guard.require(access, Permission.PLAN_SUBSCRIBE, ResourceFacts.none());
    PaymentGateway provider = gateway.orElseThrow(PurchasesUnavailableException::new);
    if (provider.methods().stream()
        .filter(PaymentMethod::needsCardAuthentication)
        .noneMatch(provider::needsCard)) {
      throw new PaymentMethodUnavailableException();
    }
    return provider
        .openCardAuthentication()
        .orElseThrow(CardAuthenticationUnavailableException::new);
  }
}
