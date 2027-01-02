package com.guilhermedosantoss.nexus.payments.adapter.config;

import com.guilhermedosantoss.nexus.audit.application.usecase.RecordAuditEventUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.ActivateSubscriptionUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.IsPaidPlanInForceUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.LockProPlanOfferUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.LockProjectQuotaUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.RecordEndedPeriodsUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.LockMembershipRoleUseCase;
import com.guilhermedosantoss.nexus.payments.adapter.inbound.notification.PagBankAuthenticity;
import com.guilhermedosantoss.nexus.payments.adapter.outbound.provider.ObservedPaymentGateway;
import com.guilhermedosantoss.nexus.payments.adapter.outbound.provider.PagBankPaymentGateway;
import com.guilhermedosantoss.nexus.payments.adapter.outbound.provider.RememberedCardPublicKey;
import com.guilhermedosantoss.nexus.payments.adapter.outbound.provider.SimulatedPaymentGateway;
import com.guilhermedosantoss.nexus.payments.application.port.CardPublicKeys;
import com.guilhermedosantoss.nexus.payments.application.port.NotifiedCharges;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentCheckQueue;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentContradictionLog;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentDivergenceLog;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentGateway;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentHistoryQueries;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentProvider;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentStore;
import com.guilhermedosantoss.nexus.payments.application.usecase.ConfirmPaymentUseCase;
import com.guilhermedosantoss.nexus.payments.application.usecase.CreatePaymentUseCase;
import com.guilhermedosantoss.nexus.payments.application.usecase.DefaultConfirmPaymentUseCase;
import com.guilhermedosantoss.nexus.payments.application.usecase.DefaultCreatePaymentUseCase;
import com.guilhermedosantoss.nexus.payments.application.usecase.DefaultFindDuePaymentsUseCase;
import com.guilhermedosantoss.nexus.payments.application.usecase.DefaultGetPaymentUseCase;
import com.guilhermedosantoss.nexus.payments.application.usecase.DefaultListPaymentOptionsUseCase;
import com.guilhermedosantoss.nexus.payments.application.usecase.DefaultListPaymentsUseCase;
import com.guilhermedosantoss.nexus.payments.application.usecase.DefaultOpenCardAuthenticationUseCase;
import com.guilhermedosantoss.nexus.payments.application.usecase.DefaultReceivePaymentNotificationUseCase;
import com.guilhermedosantoss.nexus.payments.application.usecase.DefaultReconcilePaymentUseCase;
import com.guilhermedosantoss.nexus.payments.application.usecase.FindDuePaymentsUseCase;
import com.guilhermedosantoss.nexus.payments.application.usecase.GetPaymentUseCase;
import com.guilhermedosantoss.nexus.payments.application.usecase.ListPaymentOptionsUseCase;
import com.guilhermedosantoss.nexus.payments.application.usecase.ListPaymentsUseCase;
import com.guilhermedosantoss.nexus.payments.application.usecase.OpenCardAuthenticationUseCase;
import com.guilhermedosantoss.nexus.payments.application.usecase.ReceivePaymentNotificationUseCase;
import com.guilhermedosantoss.nexus.payments.application.usecase.ReconcilePaymentUseCase;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentMethod;
import com.guilhermedosantoss.nexus.shared.adapter.inbound.web.ProviderCardLibrary;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import com.guilhermedosantoss.nexus.shared.application.usecase.SystemTenantAccess;
import io.micrometer.core.instrument.MeterRegistry;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Clock;
import java.util.List;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Liga os casos de uso de pagamento e escolhe o provedor deste ambiente (PAY-03).
 *
 * <p><b>O provedor simulado e a produção.</b> Ele aprova cobranças que ninguém pagou, então o que o
 * mantém longe dos clientes não é uma convenção: a aplicação se recusa a subir quando ele é
 * escolhido e o endereço público não é o de um laboratório ({@link LaboratoryAddress}). Ele também
 * precisa ser escolhido pelo nome, porque o padrão é não haver provedor.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(PaymentSettings.class)
class PaymentsConfiguration {

  private static final Logger LOG = LoggerFactory.getLogger(PaymentsConfiguration.class);

  @Bean
  @ConditionalOnProperty(name = "nexus.payments.provider", havingValue = "simulated")
  PaymentGateway simulatedPaymentGateway(
      PaymentSettings settings,
      @Value("${nexus.security.browser-login.application-base-url}") URI publicAddress,
      Clock clock,
      MeterRegistry meters) {
    if (!LaboratoryAddress.matches(publicAddress)) {
      throw new IllegalStateException(
          "nexus.payments.provider=simulated approves payments that nobody made, and is refused at"
              + " a public address. Choose another provider, or none.");
    }
    LOG.warn("Payments are SIMULATED in this environment: no money moves");
    return new ObservedPaymentGateway(
        new SimulatedPaymentGateway(settings.simulatedScenario(), clock), meters);
  }

  /**
   * O cliente que fala com o PagBank. Não segue redirecionamentos, porque o token iria junto, e usa
   * HTTP/1.1, em que cada pedido tem a sua conexão enquanto dura e uma falha é de um pedido só.
   */
  @Bean(destroyMethod = "shutdownNow")
  @ConditionalOnProperty(name = "nexus.payments.provider", havingValue = "pagbank")
  HttpClient pagBankHttpClient(PaymentSettings settings) {
    return HttpClient.newBuilder()
        .version(HttpClient.Version.HTTP_1_1)
        .followRedirects(HttpClient.Redirect.NEVER)
        .connectTimeout(settings.pagbank().connectTimeout())
        .build();
  }

  @Bean
  @ConditionalOnProperty(name = "nexus.payments.provider", havingValue = "pagbank")
  PaymentGateway pagBankPaymentGateway(
      PaymentSettings settings, HttpClient pagBankHttpClient, MeterRegistry meters) {
    PaymentSettings.PagBank account = settings.pagbank();
    account.requireAbleToCharge();
    LOG.warn("Payments go to PagBank at {}: no money moves", account.baseUrl().getHost());
    return new ObservedPaymentGateway(
        new PagBankPaymentGateway(
            pagBankHttpClient,
            account.baseUrl(),
            account.token().strip(),
            account.responseTimeout(),
            account.authentications(),
            account.notifications()),
        meters);
  }

  @Bean
  CreatePaymentUseCase createPaymentUseCase(
      PermissionGuard guard,
      TenantTransactionRunner transactions,
      LockProPlanOfferUseCase planOffer,
      IsPaidPlanInForceUseCase paidPlanInForce,
      RecordEndedPeriodsUseCase endedPeriods,
      LockMembershipRoleUseCase membershipRole,
      PaymentStore store,
      NotifiedCharges announcements,
      PaymentCheckQueue checks,
      Optional<PaymentGateway> gateway,
      RecordAuditEventUseCase audit,
      ConfirmPaymentUseCase confirmation) {
    return new DefaultCreatePaymentUseCase(
        guard,
        transactions,
        planOffer,
        paidPlanInForce,
        endedPeriods,
        membershipRole,
        store,
        announcements,
        checks,
        gateway,
        audit,
        confirmation);
  }

  @Bean
  ConfirmPaymentUseCase confirmPaymentUseCase(
      TenantTransactionRunner transactions,
      PaymentStore store,
      PaymentDivergenceLog divergences,
      PaymentContradictionLog contradictions,
      Optional<PaymentGateway> gateway,
      LockProjectQuotaUseCase planState,
      ActivateSubscriptionUseCase activation,
      RecordAuditEventUseCase audit) {
    return new DefaultConfirmPaymentUseCase(
        transactions, store, divergences, contradictions, gateway, planState, activation, audit);
  }

  @Bean
  GetPaymentUseCase getPaymentUseCase(
      PermissionGuard guard,
      TenantTransactionRunner transactions,
      PaymentStore store,
      PaymentCheckQueue checks) {
    return new DefaultGetPaymentUseCase(guard, transactions, store, checks);
  }

  @Bean
  ListPaymentsUseCase listPaymentsUseCase(
      PermissionGuard guard, TenantTransactionRunner transactions, PaymentHistoryQueries history) {
    return new DefaultListPaymentsUseCase(guard, transactions, history);
  }

  /** Um só para a aplicação: é ele que guarda a chave entre uma tela aberta e outra. */
  @Bean
  CardPublicKeys cardPublicKeys(Optional<PaymentGateway> gateway, Clock clock) {
    return gateway
        .<CardPublicKeys>map(provider -> new RememberedCardPublicKey(provider, clock))
        .orElse(Optional::empty);
  }

  /**
   * Diz à segurança HTTP se a página de contratação carrega a biblioteca do provedor, e se ela
   * conduz a confirmação do banco. Sai do que o provedor exige, e não do nome dele, para os dois
   * nunca discordarem.
   */
  @Bean
  ProviderCardLibrary providerCardLibrary(Optional<PaymentGateway> gateway) {
    List<PaymentMethod> withCard =
        gateway
            .map(provider -> provider.methods().stream().filter(provider::needsCard).toList())
            .orElse(List.of());
    return new ProviderCardLibrary(
        !withCard.isEmpty(), withCard.stream().anyMatch(PaymentMethod::needsCardAuthentication));
  }

  @Bean
  ListPaymentOptionsUseCase listPaymentOptionsUseCase(
      PermissionGuard guard, Optional<PaymentGateway> gateway, CardPublicKeys cardPublicKeys) {
    return new DefaultListPaymentOptionsUseCase(guard, gateway, cardPublicKeys);
  }

  @Bean
  OpenCardAuthenticationUseCase openCardAuthenticationUseCase(
      PermissionGuard guard, Optional<PaymentGateway> gateway) {
    return new DefaultOpenCardAuthenticationUseCase(guard, gateway);
  }

  @Bean
  FindDuePaymentsUseCase findDuePaymentsUseCase(PaymentCheckQueue checks) {
    return new DefaultFindDuePaymentsUseCase(checks);
  }

  @Bean
  ReconcilePaymentUseCase reconcilePaymentUseCase(
      SystemTenantAccess access,
      TenantTransactionRunner transactions,
      PaymentCheckQueue checks,
      NotifiedCharges announcements,
      PaymentStore store,
      ConfirmPaymentUseCase confirmation) {
    return new DefaultReconcilePaymentUseCase(
        access, transactions, checks, announcements, store, confirmation);
  }

  /** As notificações que esta plataforma recebe são as do PagBank (ADR-007). */
  @Bean
  ReceivePaymentNotificationUseCase receivePaymentNotificationUseCase(
      NotifiedCharges charges,
      PaymentCheckQueue checks,
      SystemTenantAccess access,
      TenantTransactionRunner transactions) {
    return new DefaultReceivePaymentNotificationUseCase(
        PaymentProvider.PAGBANK, charges, checks, access, transactions);
  }

  /** Sem um mecanismo escolhido, nenhuma mensagem é tida como enviada pelo PagBank. */
  @Bean
  PagBankAuthenticity pagBankAuthenticity(PaymentSettings settings) {
    PaymentSettings.PagBank pagbank = settings.pagbank();
    return PagBankAuthenticity.of(
        pagbank.notificationProof(), pagbank.webhookPublicKeys(), pagbank.token());
  }
}
