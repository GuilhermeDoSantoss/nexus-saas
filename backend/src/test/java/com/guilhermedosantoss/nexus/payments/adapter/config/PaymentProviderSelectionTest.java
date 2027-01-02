package com.guilhermedosantoss.nexus.payments.adapter.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.guilhermedosantoss.nexus.audit.application.usecase.RecordAuditEventUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.ActivateSubscriptionUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.IsPaidPlanInForceUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.LockProPlanOfferUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.LockProjectQuotaUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.RecordEndedPeriodsUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.LockMembershipRoleUseCase;
import com.guilhermedosantoss.nexus.payments.adapter.inbound.notification.PagBankAuthenticity;
import com.guilhermedosantoss.nexus.payments.adapter.outbound.provider.ObservedPaymentGateway;
import com.guilhermedosantoss.nexus.payments.adapter.outbound.provider.RememberedCardPublicKey;
import com.guilhermedosantoss.nexus.payments.adapter.outbound.provider.SimulatedScenario;
import com.guilhermedosantoss.nexus.payments.application.port.CardPublicKeys;
import com.guilhermedosantoss.nexus.payments.application.port.ChargeOutcome;
import com.guilhermedosantoss.nexus.payments.application.port.NotifiedCharges;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentCheckQueue;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentContradictionLog;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentDivergenceLog;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentGateway;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentHistoryQueries;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentProvider;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentStore;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaidPlan;
import com.guilhermedosantoss.nexus.payments.domain.payment.Payment;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentMethod;
import com.guilhermedosantoss.nexus.payments.domain.payment.PurchaseTerms;
import com.guilhermedosantoss.nexus.shared.adapter.inbound.web.ProviderCardLibrary;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import com.guilhermedosantoss.nexus.shared.application.usecase.SystemTenantAccess;
import com.guilhermedosantoss.nexus.shared.domain.money.Money;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.testsupport.SyntheticPayer;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.ApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.ClassPathResource;

/**
 * Qual provedor um ambiente recebe (PAY-03) e o que prova a origem das notificações dele (PAY-05).
 * O simulado nunca pode ser usado em produção por acidente.
 *
 * <p>O provedor simulado aprova pagamentos que ninguém fez, então estes testes tratam dos caminhos
 * pelos quais ele chegaria a clientes: por padrão, por um nome escrito errado ou por uma
 * configuração copiada do desenvolvimento.
 */
@ExtendWith(OutputCaptureExtension.class)
class PaymentProviderSelectionTest {

  private final ApplicationContextRunner application = application();

  /** O que é empacotado não vende nada, e o provedor simulado precisa ser pedido pelo nome. */
  @Test
  void thePackagedApplicationHasNoProvider() throws IOException {
    List<PropertySource<?>> packaged =
        new YamlPropertySourceLoader()
            .load("packaged application.yaml", new ClassPathResource("application.yaml"));

    assertThat(packaged)
        .extracting(source -> source.getProperty("nexus.payments.provider"))
        .containsExactly("${NEXUS_PAYMENTS_PROVIDER:none}");
    provider("none", "http://localhost:8080")
        .run(context -> assertThat(context).hasNotFailed().doesNotHaveBean(PaymentGateway.class));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "http://localhost:8080",
        "http://LOCALHOST:8080",
        "http://127.0.0.1:8080",
        "http://127.10.20.30",
        "http://[::1]:8080",
        "http://nexus.localhost",
        "https://nexus.test",
        "http://app.test.invalid"
      })
  void aLaboratoryMaySimulateAndIsToldSoAtStartup(String address, CapturedOutput output) {
    provider("simulated", address)
        .run(context -> {
          assertThat(context).hasNotFailed().hasSingleBean(PaymentGateway.class);
          assertThat(context.getBean(PaymentGateway.class).provider())
              .isEqualTo(PaymentProvider.SIMULATED);
        });
    assertThat(output).contains("WARN", "Payments are SIMULATED in this environment");
  }

  /**
   * Seja qual for o provedor, as chamadas são medidas: uma cobrança em dúvida precisa ser vista.
   */
  @Test
  void theChosenProviderIsObserved() {
    provider("simulated", "http://localhost:8080")
        .run(context ->
            assertThat(context.getBean(PaymentGateway.class))
                .isInstanceOf(ObservedPaymentGateway.class));
  }

  /** Tudo o que um cliente possa alcançar impede a aplicação de subir, com o motivo. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "https://nexus.example.com",
        "https://localhost.example.com",
        "https://127.0.0.1.example.com",
        "https://nexus-localhost",
        "https://nexustest",
        "http://10.0.0.8:8080",
        "http://192.168.0.10",
        "http://0.0.0.0:8080",
        "http://app",
        "https://localhost@nexus.example.com",
        "mailto:localhost"
      })
  void aPublicAddressNeverStartsWithTheSimulatedProvider(String address) {
    provider("simulated", address)
        .run(context ->
            assertThat(context)
                .getFailure()
                .rootCause()
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("approves payments that nobody made")
                .hasMessageContaining("refused at a public address"));
  }

  /** Um provedor que não existe é erro de quem o escreveu, e não um "none" silencioso. */
  @ParameterizedTest
  @ValueSource(strings = {"simulado", "pag-seguro", "true"})
  void anUnknownNameStopsTheApplication(String name) {
    provider(name, "http://localhost:8080").run(context -> assertThat(context).hasFailed());
  }

  @Test
  void theScenarioIsTheOneConfigured() {
    provider("simulated", "http://localhost:8080")
        .withPropertyValues("nexus.payments.simulated-scenario=timeout")
        .run(context -> {
          assertThat(context.getBean(PaymentSettings.class).simulatedScenario())
              .isEqualTo(SimulatedScenario.TIMEOUT);
          assertThat(
                  context.getBean(PaymentGateway.class).requestCharge(card(), SyntheticPayer.PAYER))
              .isEqualTo(new ChargeOutcome.Unknown());
        });
  }

  /** O que é empacotado reconcilia sozinho: ninguém precisa lembrar de ligar (PAY-06). */
  @Test
  void thePackagedApplicationReconcilesEveryTenSeconds() throws IOException {
    List<PropertySource<?>> packaged =
        new YamlPropertySourceLoader()
            .load("packaged application.yaml", new ClassPathResource("application.yaml"));

    assertThat(packaged)
        .singleElement()
        .satisfies(source -> {
          assertThat(source.getProperty("nexus.payments.reconciliation.enabled")).isEqualTo(true);
          assertThat(source.getProperty("nexus.payments.reconciliation.interval")).isEqualTo("10s");
        });
  }

  /** Uma pausa de milissegundos, ou nenhuma, ocuparia conexão e processador à toa. */
  @ParameterizedTest
  @ValueSource(strings = {"999ms", "0s", "-10s", ""})
  void aPauseTooShortBetweenRoundsStopsTheApplication(String interval) {
    provider("none", "http://localhost:8080")
        .withPropertyValues("nexus.payments.reconciliation.interval=" + interval)
        .run(context -> assertThat(context).hasFailed());
    provider("none", "http://localhost:8080")
        .withPropertyValues("nexus.payments.reconciliation.interval=1s")
        .run(context -> assertThat(context).hasNotFailed());
  }

  /** A ligação de produção, com dublês do que os casos de uso precisam dos outros módulos. */
  private static ApplicationContextRunner application() {
    ApplicationContextRunner runner =
        new ApplicationContextRunner()
            .withBean(Clock.class, Clock::systemUTC)
            .withBean(MeterRegistry.class, SimpleMeterRegistry::new)
            .withUserConfiguration(PaymentsConfiguration.class);
    for (Class<?> neighbor :
        List.of(
            PermissionGuard.class,
            TenantTransactionRunner.class,
            LockProPlanOfferUseCase.class,
            IsPaidPlanInForceUseCase.class,
            RecordEndedPeriodsUseCase.class,
            LockMembershipRoleUseCase.class,
            PaymentStore.class,
            PaymentDivergenceLog.class,
            PaymentContradictionLog.class,
            PaymentCheckQueue.class,
            NotifiedCharges.class,
            PaymentHistoryQueries.class,
            SystemTenantAccess.class,
            LockProjectQuotaUseCase.class,
            ActivateSubscriptionUseCase.class,
            RecordAuditEventUseCase.class)) {
      runner = withStandIn(runner, neighbor);
    }
    return runner;
  }

  /** Algo do tipo certo, que nenhum teste daqui pode chamar. */
  private static <T> ApplicationContextRunner withStandIn(
      ApplicationContextRunner runner, Class<T> type) {
    return runner.withBean(
        type,
        () ->
            type.cast(
                Proxy.newProxyInstance(
                    type.getClassLoader(),
                    new Class<?>[] {type},
                    (proxy, method, arguments) -> {
                      if (method.getDeclaringClass() == Object.class) {
                        return switch (method.getName()) {
                          case "hashCode" -> System.identityHashCode(proxy);
                          case "equals" -> proxy == arguments[0];
                          default -> type.getSimpleName();
                        };
                      }
                      throw new AssertionError("Choosing a provider calls " + method);
                    })));
  }

  /** O que é empacotado recusa toda notificação até que alguém escolha como prová-las. */
  @Test
  void whatIsPackagedHasNoProofChosenAndNoCredentialOfPagBank() throws IOException {
    List<PropertySource<?>> packaged =
        new YamlPropertySourceLoader()
            .load("packaged application.yaml", new ClassPathResource("application.yaml"));

    assertThat(packaged)
        .extracting(
            source -> source.getProperty("nexus.payments.pagbank.notification-proof"),
            source -> source.getProperty("nexus.payments.pagbank.webhook-public-keys"),
            source -> source.getProperty("nexus.payments.pagbank.token"))
        .containsExactly(
            tuple(
                "${NEXUS_PAGBANK_NOTIFICATION_PROOF:none}",
                "${NEXUS_PAGBANK_WEBHOOK_PUBLIC_KEYS:}",
                "${NEXUS_PAGBANK_TOKEN:}"));
    provider("none", "https://nexus.example.com")
        .run(context -> {
          assertThat(context).hasNotFailed();
          assertThat(context.getBean(PaymentSettings.class).pagbank().webhookPublicKeys())
              .isEmpty();
        });
  }

  /**
   * O nome do cabeçalho é o valor da configuração, e escolher sem a credencial, ou escrever um nome
   * que não existe, impede a aplicação de subir: a alternativa é recusar tudo sem dizer por quê.
   */
  @Test
  void theProofIsChosenByNameAndNeedsItsCredential() {
    provider("none", "https://nexus.example.com")
        .withPropertyValues(
            "nexus.payments.pagbank.notification-proof=x-authenticity-token",
            "nexus.payments.pagbank.token=synthetic-account")
        .run(context -> {
          assertThat(context).hasNotFailed().hasSingleBean(PagBankAuthenticity.class);
          assertThat(context.getBean(PaymentSettings.class).pagbank().notificationProof())
              .isEqualTo(PagBankAuthenticity.Mechanism.X_AUTHENTICITY_TOKEN);
        });
    for (String name : List.of("x-authenticity-token", "x-payload-signature", "hmac", "")) {
      provider("none", "https://nexus.example.com")
          .withPropertyValues("nexus.payments.pagbank.notification-proof=" + name)
          .run(context -> assertThat(context).as(name).hasFailed());
    }
  }

  /**
   * O token também serve para chamar o provedor. Configurá-lo não pode passar a aceitar
   * notificações provadas por ele sem que alguém tenha escolhido isso.
   */
  @Test
  void theTokenAloneDoesNotTurnTheNotificationsOn() {
    provider("none", "https://nexus.example.com")
        .withPropertyValues("nexus.payments.pagbank.token=synthetic-account")
        .run(context -> {
          assertThat(context).hasNotFailed();
          assertThat(context.getBean(PaymentSettings.class).pagbank().notificationProof())
              .isEqualTo(PagBankAuthenticity.Mechanism.NONE);
        });
  }

  /** A mensagem diz o que corrigir, e não repete o que foi configurado. */
  @Test
  void aWebhookKeyThatCannotBeReadStopsTheApplication() {
    ApplicationContextRunner unreadable =
        provider("none", "https://nexus.example.com")
            .withPropertyValues(
                "nexus.payments.pagbank.notification-proof=x-payload-signature",
                "nexus.payments.pagbank.webhook-public-keys=not-a-public-key");
    unreadable.run(context ->
        assertThat(context).getFailure().rootCause().hasMessageNotContaining("not-a-public-key"));
    unreadable.run(context ->
        assertThat(context)
            .getFailure()
            .hasStackTraceContaining("A webhook public key is not the Base64"));
  }

  /** A configuração é um objeto como outro qualquer, e objetos acabam em logs e mensagens. */
  @Test
  void theTokenIsNotInTheTextOfTheSettings() {
    provider("none", "https://nexus.example.com")
        .withPropertyValues("nexus.payments.pagbank.token=synthetic-account")
        .run(context -> {
          PaymentSettings settings = context.getBean(PaymentSettings.class);
          assertThat(settings.pagbank().token()).isEqualTo("synthetic-account");
          assertThat(settings.toString()).contains("pagbank=").doesNotContain("synthetic-account");
        });
  }

  /** O PagBank é medido como qualquer outro, e o log diz que é o de testes. */
  @ParameterizedTest
  @ValueSource(strings = {"https://sandbox.api.pagseguro.com", "http://localhost:9099"})
  void pagBankIsUsedAtItsSandboxOrInALaboratory(String address, CapturedOutput output) {
    pagBank()
        .withPropertyValues("nexus.payments.pagbank.base-url=" + address)
        .run(context -> {
          assertThat(context).hasNotFailed().hasSingleBean(PaymentGateway.class);
          PaymentGateway gateway = context.getBean(PaymentGateway.class);
          assertThat(gateway).isInstanceOf(ObservedPaymentGateway.class);
          assertThat(gateway.provider()).isEqualTo(PaymentProvider.PAGBANK);
          assertThat(gateway.methods())
              .containsExactlyInAnyOrder(PaymentMethod.PIX, PaymentMethod.CREDIT_CARD);
        });
    assertThat(output)
        .contains("WARN", "Payments go to PagBank at " + URI.create(address).getHost())
        .doesNotContain("synthetic-account");
  }

  /**
   * PAY-09: o débito só aparece quando alguém o liga, e o que é empacotado o deixa desligado: o
   * desafio do banco ainda não foi visto com a política de conteúdo da página (GOV-22).
   */
  @Test
  void theDebitIsOfferedOnlyWhereItWasTurnedOn() throws IOException {
    assertThat(
            new YamlPropertySourceLoader()
                .load("packaged application.yaml", new ClassPathResource("application.yaml")))
        .extracting(
            source -> source.getProperty("nexus.payments.pagbank.debit-card"),
            source -> source.getProperty("nexus.payments.pagbank.authentication-url"))
        .containsExactly(
            tuple(
                "${NEXUS_PAGBANK_DEBIT_CARD:false}",
                "${NEXUS_PAGBANK_AUTHENTICATION_URL:https://sandbox.sdk.pagseguro.com}"));
    pagBank()
        .withPropertyValues("nexus.payments.pagbank.debit-card=true")
        .run(context -> {
          assertThat(context.getBean(PaymentGateway.class).methods())
              .containsExactlyInAnyOrder(
                  PaymentMethod.PIX, PaymentMethod.CREDIT_CARD, PaymentMethod.DEBIT_CARD);
          assertThat(context.getBean(PaymentSettings.class).toString()).contains("debitCard=true");
        });
  }

  /** Abrir uma autenticação leva o mesmo token, então o endereço segue a mesma regra. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "https://sdk.pagseguro.com",
        "http://sandbox.sdk.pagseguro.com",
        "https://sandbox.sdk.pagseguro.com/checkout-sdk",
        "https://sandbox.api.pagseguro.com",
        "https://sandbox.sdk.pagseguro.com.example.com",
        ""
      })
  void anotherAddressNeverAuthenticatesACard(String address) {
    for (boolean debit : List.of(true, false)) {
      pagBank()
          .withPropertyValues(
              "nexus.payments.pagbank.debit-card=" + debit,
              "nexus.payments.pagbank.authentication-url=" + address)
          .run(context -> assertThat(context).as("debit-card=" + debit).hasFailed());
    }
  }

  /** PAY-08: a chave é guardada entre uma tela e outra, e onde não há provedor não há nenhuma. */
  @Test
  void theKeyOfTheCardsIsRememberedWhereThereIsAProvider() {
    pagBank()
        .run(context ->
            assertThat(context.getBean(CardPublicKeys.class))
                .isInstanceOf(RememberedCardPublicKey.class));
    provider("none", "https://nexus.example.com")
        .run(context -> assertThat(context.getBean(CardPublicKeys.class).current()).isEmpty());
  }

  /**
   * WEB-09 e PAY-09: a página de contratação só pode carregar a biblioteca do provedor onde há um
   * cartão a cifrar, e só espera a confirmação do banco onde o débito está ligado. O simulado vende
   * por cartão, débito incluído, sem pedir nenhum.
   */
  @Test
  void thePageIsOpenedOnlyToWhatTheProviderNeeds() {
    pagBank()
        .run(context ->
            assertThat(cardLibrary(context)).isEqualTo(new ProviderCardLibrary(true, false)));
    pagBank()
        .withPropertyValues("nexus.payments.pagbank.debit-card=true")
        .run(context ->
            assertThat(cardLibrary(context)).isEqualTo(new ProviderCardLibrary(true, true)));
    provider("simulated", "http://localhost:8080")
        .run(context ->
            assertThat(cardLibrary(context)).isEqualTo(new ProviderCardLibrary(false, false)));
    provider("none", "https://nexus.example.com")
        .run(context ->
            assertThat(cardLibrary(context)).isEqualTo(new ProviderCardLibrary(false, false)));
  }

  private static ProviderCardLibrary cardLibrary(ApplicationContext context) {
    return context.getBean(ProviderCardLibrary.class);
  }

  /** O token iria junto com um redirecionamento, e uma conexão que não abre tem fim. */
  @Test
  void theClientNeverFollowsARedirectAndGivesUpOnTheConnection() {
    pagBank()
        .run(context -> {
          HttpClient client = context.getBean(HttpClient.class);
          assertThat(client.followRedirects()).isEqualTo(HttpClient.Redirect.NEVER);
          assertThat(client.connectTimeout()).contains(Duration.ofSeconds(3));
          assertThat(client.version()).isEqualTo(HttpClient.Version.HTTP_1_1);
        });
  }

  /**
   * Um caractere que não se vê, colado com o token, impede a aplicação de subir sem dizer o que foi
   * configurado: o texto do erro é o que alguém copia para pedir ajuda.
   */
  @Test
  void aTokenWithAHiddenCharacterStopsTheApplicationWithoutShowingIt() {
    pagBank()
        .withPropertyValues("nexus.payments.pagbank.token=synthetic\u200Baccount")
        .run(context ->
            assertThat(context)
                .getFailure()
                .hasMessageNotContaining("synthetic")
                .rootCause()
                .hasMessageContaining("character that cannot be sent")
                .hasMessageNotContaining("synthetic"));
  }

  /**
   * A quebra de linha que sobra de um arquivo de segredo não faz parte do token. Ela entra como o
   * ambiente a entregaria, porque {@code withPropertyValues} apara o valor antes de o repassar.
   */
  @Test
  void whatIsLeftAroundTheTokenIsNotPartOfIt() {
    pagBank()
        .withInitializer(context ->
            context
                .getEnvironment()
                .getPropertySources()
                .addFirst(
                    new MapPropertySource(
                        "secret file",
                        Map.of("nexus.payments.pagbank.token", " synthetic-account\r\n"))))
        .run(context -> assertThat(context).hasNotFailed());
  }

  /** O padrão do que é empacotado aponta para o sandbox, e o prazo de uma chamada é curto. */
  @Test
  void whatIsPackagedCallsOnlyTheSandbox() throws IOException {
    assertThat(
            new YamlPropertySourceLoader()
                .load("packaged application.yaml", new ClassPathResource("application.yaml")))
        .extracting(
            source -> source.getProperty("nexus.payments.pagbank.base-url"),
            source -> source.getProperty("nexus.payments.pagbank.notification-url"),
            source -> source.getProperty("nexus.payments.pagbank.connect-timeout"),
            source -> source.getProperty("nexus.payments.pagbank.response-timeout"))
        .containsExactly(
            tuple(
                "${NEXUS_PAGBANK_BASE_URL:https://sandbox.api.pagseguro.com}",
                "${NEXUS_PAGBANK_NOTIFICATION_URL:}",
                "3s",
                "10s"));
  }

  /**
   * Nenhuma cobrança real está autorizada: o endereço da produção, e qualquer outro, impede a
   * aplicação de subir em vez de receber o token.
   */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "https://api.pagseguro.com",
        "http://sandbox.api.pagseguro.com",
        "https://sandbox.api.pagseguro.com/orders",
        "https://sandbox.api.pagseguro.com.example.com",
        "https://pagbank.example.com",
        ""
      })
  void anotherAddressNeverReceivesTheToken(String address) {
    pagBank()
        .withPropertyValues("nexus.payments.pagbank.base-url=" + address)
        .run(context -> assertThat(context).hasFailed());
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "   "})
  void pagBankNeedsTheTokenOfTheAccount(String token) {
    pagBank()
        .withPropertyValues("nexus.payments.pagbank.token=" + token)
        .run(context ->
            assertThat(context)
                .getFailure()
                .rootCause()
                .hasMessageContaining("needs the token of the account"));
  }

  /** Uma credencial guardada, sem o provedor escolhido, não passa a cobrar ninguém. */
  @Test
  void theCredentialAloneDoesNotTurnPagBankOn() {
    pagBank()
        .withPropertyValues("nexus.payments.provider=none")
        .run(context ->
            assertThat(context)
                .hasNotFailed()
                .doesNotHaveBean(PaymentGateway.class)
                .doesNotHaveBean(HttpClient.class));
  }

  /** O endereço das notificações é o desta aplicação, seguro, e com um mecanismo que as prove. */
  @Test
  void theAddressOfTheNotificationsMustBeOursAndProvable() {
    String ours = "https://nexus.example.com/webhooks/payments/pagbank";
    ApplicationContextRunner proven =
        pagBank()
            .withPropertyValues("nexus.payments.pagbank.notification-proof=x-authenticity-token");
    proven
        .withPropertyValues("nexus.payments.pagbank.notification-url=" + ours)
        .run(context -> assertThat(context).hasNotFailed());
    pagBank()
        .withPropertyValues("nexus.payments.pagbank.notification-url=" + ours)
        .run(context ->
            assertThat(context)
                .getFailure()
                .rootCause()
                .hasMessageContaining("needs a notification-proof"));
    for (String address :
        List.of(
            ours.replace("https", "http"),
            "https://nexus.example.com/",
            ours + "/",
            ours + "?chave=1",
            "/webhooks/payments/pagbank",
            "https:///webhooks/payments/pagbank")) {
      proven
          .withPropertyValues("nexus.payments.pagbank.notification-url=" + address)
          .run(context -> assertThat(context).as(address).hasFailed());
    }
  }

  /** Quem compra espera por esta chamada: ela tem fim, e o da conexão vem antes. */
  @ParameterizedTest
  @CsvSource({"0s, 10s", "-1s, 10s", "3s, 3s", "4s, 3s", "3s, 10001ms"})
  void aCallWithoutAUsefulLimitStopsTheApplication(String connect, String response) {
    provider("none", "http://localhost:8080")
        .withPropertyValues(
            "nexus.payments.pagbank.connect-timeout=" + connect,
            "nexus.payments.pagbank.response-timeout=" + response)
        .run(context -> assertThat(context).hasFailed());
  }

  private ApplicationContextRunner pagBank() {
    return provider("pagbank", "https://nexus.example.com")
        .withPropertyValues("nexus.payments.pagbank.token=synthetic-account");
  }

  private static Payment card() {
    return Payment.create(
        new TenantId(UUID.randomUUID()),
        new IdentityId(UUID.randomUUID()),
        new PurchaseTerms(PaidPlan.PRO, Money.brl(4990), 30),
        PaymentMethod.CREDIT_CARD,
        Optional.empty());
  }

  private ApplicationContextRunner provider(String name, String publicAddress) {
    return application.withPropertyValues(
        "nexus.payments.provider=" + name,
        "nexus.payments.simulated-scenario=approved",
        "nexus.payments.reconciliation.enabled=true",
        "nexus.payments.reconciliation.interval=10s",
        "nexus.payments.pagbank.notification-proof=none",
        "nexus.payments.pagbank.webhook-public-keys=",
        "nexus.payments.pagbank.token=",
        "nexus.payments.pagbank.base-url=https://sandbox.api.pagseguro.com",
        "nexus.payments.pagbank.debit-card=false",
        "nexus.payments.pagbank.authentication-url=https://sandbox.sdk.pagseguro.com",
        "nexus.payments.pagbank.notification-url=",
        "nexus.payments.pagbank.connect-timeout=3s",
        "nexus.payments.pagbank.response-timeout=10s",
        "nexus.security.browser-login.application-base-url=" + publicAddress);
  }
}
