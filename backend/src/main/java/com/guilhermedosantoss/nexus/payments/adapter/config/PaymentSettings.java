package com.guilhermedosantoss.nexus.payments.adapter.config;

import com.guilhermedosantoss.nexus.payments.adapter.inbound.notification.PagBankAuthenticity;
import com.guilhermedosantoss.nexus.payments.adapter.outbound.provider.SimulatedScenario;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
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
 * @param pagbank o que prova que uma notificação vem do PagBank
 */
@ConfigurationProperties("nexus.payments")
record PaymentSettings(
    Provider provider,
    SimulatedScenario simulatedScenario,
    Reconciliation reconciliation,
    PagBank pagbank) {

  /** Os provedores que podem ser configurados. O PagBank entra com o adaptador ({@code PAY-07}). */
  enum Provider {
    /** Contratações são recusadas; todo o resto funciona. */
    NONE,
    /** O provedor determinístico de desenvolvimento e testes, que não movimenta dinheiro. */
    SIMULATED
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
   * @param notificationProof o único mecanismo que prova a origem de uma notificação
   * @param webhookPublicKeys as chaves que o provedor publica para conferir as notificações
   * @param token o token da conta; um segredo
   */
  record PagBank(
      PagBankAuthenticity.Mechanism notificationProof,
      List<String> webhookPublicKeys,
      String token) {

    PagBank {
      Objects.requireNonNull(notificationProof, "nexus.payments.pagbank.notification-proof");
      webhookPublicKeys = List.copyOf(webhookPublicKeys);
      Objects.requireNonNull(token, "nexus.payments.pagbank.token");
    }

    /** Sem o token: a forma padrão de um record o escreveria onde a configuração fosse impressa. */
    @Override
    public String toString() {
      return "PagBank[notificationProof=%s, webhookPublicKeys=%d, token=***]"
          .formatted(notificationProof, webhookPublicKeys.size());
    }
  }

  PaymentSettings {
    Objects.requireNonNull(provider, "nexus.payments.provider");
    Objects.requireNonNull(simulatedScenario, "nexus.payments.simulated-scenario");
    Objects.requireNonNull(reconciliation, "nexus.payments.reconciliation");
    Objects.requireNonNull(pagbank, "nexus.payments.pagbank");
  }
}
