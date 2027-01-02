package com.guilhermedosantoss.nexus.payments.adapter.config;

import com.guilhermedosantoss.nexus.payments.adapter.inbound.notification.PagBankAuthenticity;
import com.guilhermedosantoss.nexus.payments.adapter.outbound.provider.SimulatedScenario;
import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Qual provedor de pagamento este ambiente usa ({@code nexus.payments}, PAY-03).
 *
 * <p>O padrão de produção é {@link Provider#NONE}: uma instalação não vende nada até que alguém
 * diga como. Um nome fora da lista impede a aplicação de subir.
 *
 * @param provider o provedor a quem as cobranças são pedidas
 * @param simulatedScenario o que o provedor simulado faz com toda cobrança; sem efeito com qualquer
 *     outro provedor
 * @param reconciliation a rotina que pergunta ao provedor sobre os pagamentos
 * @param pagbank a conta no PagBank: como chamá-lo e o que prova que uma notificação vem dele
 */
@ConfigurationProperties("nexus.payments")
record PaymentSettings(
    Provider provider,
    SimulatedScenario simulatedScenario,
    Reconciliation reconciliation,
    PagBank pagbank) {

  /** Os provedores que podem ser configurados. */
  enum Provider {
    /** Contratações são recusadas; todo o resto funciona. */
    NONE,
    /** O provedor determinístico de desenvolvimento e testes, que não movimenta dinheiro. */
    SIMULATED,
    /** O PagBank, no ambiente de testes dele ({@link PagBank}). */
    PAGBANK
  }

  /**
   * As rodadas da reconciliação (PAY-06). Não dependem do provedor: uma instalação que parou de
   * vender ainda tem pagamentos a concluir.
   *
   * @param enabled se esta instância as executa. Desligado só onde outra coisa conduz a
   *     reconciliação, como nos testes
   * @param interval a pausa entre duas rodadas. É quanto um pagamento espera depois de chegar a sua
   *     hora, e não de quanto em quanto tempo o provedor é consultado, que o domínio decide
   */
  record Reconciliation(boolean enabled, Duration interval) {

    private static final Duration SHORTEST_INTERVAL = Duration.ofSeconds(1);

    Reconciliation {
      Objects.requireNonNull(interval, "nexus.payments.reconciliation.interval");
      if (interval.compareTo(SHORTEST_INTERVAL) < 0) {
        throw new IllegalArgumentException(
            "nexus.payments.reconciliation.interval must be at least one second");
      }
    }
  }

  /**
   * O que esta instalação sabe sobre a sua conta no PagBank (PAY-05). Vem do ambiente e não depende
   * do provedor em uso: uma instalação que parou de vender ainda recebe o que o provedor tem a
   * dizer sobre as cobranças que já fez.
   *
   * <p>O mecanismo é uma escolha à parte das credenciais porque o token da conta tem dois usos:
   * conferir notificações e chamar o provedor. Deduzir o mecanismo da existência do token faria o
   * segundo uso ligar o primeiro sem ninguém pedir.
   *
   * <p><b>Como ele é chamado</b> só importa quando ele é o provedor escolhido ({@link
   * #requireAbleToCharge}).
   *
   * @param notificationProof o único mecanismo que prova a origem de uma notificação
   * @param webhookPublicKeys as chaves que o provedor publica para conferir as notificações
   * @param token o token da conta; um segredo
   * @param baseUrl onde a API responde
   * @param debitCard se o cartão de débito é oferecido. Desligado até o desafio do 3DS ser provado
   *     com a política de conteúdo da página ({@code GOV-22})
   * @param authenticationUrl onde se abre a autenticação de um cartão, que é outro endereço
   * @param notificationUrl o endereço público que vai em cada pedido para o provedor avisar das
   *     mudanças; em branco, ele não avisa, e só a reconciliação pergunta
   * @param connectTimeout quanto esperar para a conexão se abrir
   * @param responseTimeout quanto uma chamada pode durar ao todo
   */
  record PagBank(
      PagBankAuthenticity.Mechanism notificationProof,
      List<String> webhookPublicKeys,
      String token,
      URI baseUrl,
      boolean debitCard,
      URI authenticationUrl,
      String notificationUrl,
      Duration connectTimeout,
      Duration responseTimeout) {

    /**
     * O ambiente de testes do provedor, o único em que ele pode ser chamado. O de produção fica
     * fora de propósito: nenhuma cobrança real está autorizada, e a conta ainda não passou pela
     * homologação que o provedor exige.
     */
    static final URI SANDBOX = URI.create("https://sandbox.api.pagseguro.com");

    /** O mesmo ambiente de testes, no endereço em que ele autentica cartões. */
    static final URI AUTHENTICATION_SANDBOX = URI.create("https://sandbox.sdk.pagseguro.com");

    /**
     * Quem compra espera por esta chamada, e a reconciliação pergunta por até vinte pagamentos, um
     * depois do outro: com o provedor mudo, cada um faz todos os seguintes esperarem isto.
     */
    static final Duration LONGEST_CALL = Duration.ofSeconds(10);

    /** O caminho em que {@code PagBankNotificationController} recebe as notificações. */
    private static final String NOTIFICATIONS_PATH = "/webhooks/payments/pagbank";

    PagBank {
      Objects.requireNonNull(notificationProof, "nexus.payments.pagbank.notification-proof");
      webhookPublicKeys = List.copyOf(webhookPublicKeys);
      Objects.requireNonNull(token, "nexus.payments.pagbank.token");
      Objects.requireNonNull(baseUrl, "nexus.payments.pagbank.base-url");
      Objects.requireNonNull(authenticationUrl, "nexus.payments.pagbank.authentication-url");
      Objects.requireNonNull(notificationUrl, "nexus.payments.pagbank.notification-url");
      Objects.requireNonNull(connectTimeout, "nexus.payments.pagbank.connect-timeout");
      Objects.requireNonNull(responseTimeout, "nexus.payments.pagbank.response-timeout");
      if (connectTimeout.compareTo(Duration.ZERO) <= 0
          || responseTimeout.compareTo(connectTimeout) <= 0
          || responseTimeout.compareTo(LONGEST_CALL) > 0) {
        // Uma espera total que vencesse antes da de conexão transformaria em dúvida o que se sabe
        // que não chegou ao provedor.
        throw new IllegalArgumentException(
            "nexus.payments.pagbank.connect-timeout must be positive and shorter than"
                + " response-timeout, which is at most ten seconds");
      }
    }

    /**
     * O que falta ou sobra para cobrar por esta conta. Impede a aplicação de subir: a alternativa é
     * cada comprador descobrir por si.
     */
    void requireAbleToCharge() {
      if (token.isBlank()) {
        throw new IllegalStateException(
            "nexus.payments.provider=pagbank needs the token of the account");
      }
      if (!isForTests(baseUrl, SANDBOX) || !isForTests(authenticationUrl, AUTHENTICATION_SANDBOX)) {
        throw new IllegalStateException(
            "PagBank may only be called at its sandbox: no real charge is authorized");
      }
    }

    private static boolean isForTests(URI address, URI sandbox) {
      return address.equals(sandbox) || LaboratoryAddress.matches(address);
    }

    /** Onde se autentica um cartão; vazio onde o débito não é oferecido. */
    Optional<URI> authentications() {
      return debitCard ? Optional.of(authenticationUrl) : Optional.empty();
    }

    /**
     * Para onde o provedor manda as notificações. Só um endereço seguro, no caminho em que esta
     * aplicação as recebe, e com um mecanismo escolhido: sem ele toda mensagem seria recusada.
     */
    Optional<URI> notifications() {
      if (notificationUrl.isBlank()) {
        return Optional.empty();
      }
      URI address = URI.create(notificationUrl.strip());
      if (!"https".equals(address.getScheme())
          || address.getHost() == null
          || !NOTIFICATIONS_PATH.equals(address.getPath())
          || address.getQuery() != null) {
        throw new IllegalStateException(
            "nexus.payments.pagbank.notification-url must be https://<host>" + NOTIFICATIONS_PATH);
      }
      if (notificationProof == PagBankAuthenticity.Mechanism.NONE) {
        throw new IllegalStateException(
            "nexus.payments.pagbank.notification-url needs a notification-proof: without one every"
                + " notification is refused");
      }
      return Optional.of(address);
    }

    /** Sem o token: a forma padrão de um record o escreveria onde a configuração fosse impressa. */
    @Override
    public String toString() {
      return ("PagBank[notificationProof=%s, webhookPublicKeys=%d, token=***, baseUrl=%s,"
              + " debitCard=%s]")
          .formatted(notificationProof, webhookPublicKeys.size(), baseUrl, debitCard);
    }
  }

  PaymentSettings {
    Objects.requireNonNull(provider, "nexus.payments.provider");
    Objects.requireNonNull(simulatedScenario, "nexus.payments.simulated-scenario");
    Objects.requireNonNull(reconciliation, "nexus.payments.reconciliation");
    Objects.requireNonNull(pagbank, "nexus.payments.pagbank");
  }
}
