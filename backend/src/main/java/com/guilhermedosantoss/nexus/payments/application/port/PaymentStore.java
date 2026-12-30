package com.guilhermedosantoss.nexus.payments.application.port;

import com.guilhermedosantoss.nexus.payments.domain.payment.Payment;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentId;
import com.guilhermedosantoss.nexus.payments.domain.payment.PixCode;
import com.guilhermedosantoss.nexus.shared.domain.idempotency.IdempotencyKey;
import com.guilhermedosantoss.nexus.shared.domain.idempotency.RequestFingerprint;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/**
 * Armazenamento dos pagamentos ({@code payments}, {@code PAY-02}).
 *
 * <p>Todo método roda dentro de uma transação da organização do pagamento e falha fora dela; as
 * escritas exigem a de leitura e escrita. O repositório grava o que o domínio decidiu e nada mais.
 * O que ele acrescenta são as duas garantias que só o banco pode dar, porque enxerga todas as
 * requisições simultâneas: a mesma chave nunca cria dois pagamentos, e uma organização nunca tem
 * dois pagamentos sem desfecho.
 *
 * <p>O histórico de estados é escrito pelo banco a cada mudança. O evento de auditoria, que diz
 * quem pediu e por qual requisição, é de quem chama, na mesma transação ({@code AUD-02}).
 *
 * <p>O provedor nunca é chamado com uma dessas transações aberta (ADR-007, seção 3): o pagamento é
 * inserido e gravado, o provedor responde, e outra transação o atualiza.
 */
public interface PaymentStore {

  /**
   * Guarda um pagamento novo, a não ser que a chave já tenha sido usada na organização ou que ela
   * já tenha um pagamento sem desfecho. Se outra transação está inserindo um pagamento que conflita
   * com este, ou encerrando o que está aberto, espera que ela termine.
   *
   * <p>Quando nada é guardado a transação continua utilizável, e quem chama procura o motivo com
   * {@link #findByKey} e depois {@link #findOpen}. Os dois podem vir vazios: o pagamento que estava
   * no caminho pode ter terminado nesse meio-tempo.
   *
   * <p><strong>A resposta não diz nada sobre um período pago.</strong> O pagamento que estava no
   * caminho pode ter terminado por ser confirmado, enquanto este método esperava por ele. Quem
   * chama lê o período em vigor <em>depois</em> deste método, na mesma transação, e desiste do
   * pagamento novo se houver um; lido antes, ele pode estar desatualizado, e a organização que
   * acabou de pagar seria cobrada de novo. Ler depois basta: a confirmação e o período são gravados
   * juntos. Uma chave repetida não é um pagamento novo: ela é respondida com o original.
   *
   * @param created o pagamento, como {@link Payment#create} o devolveu
   * @param provider a quem a cobrança será pedida
   * @param key a chave desta tentativa
   * @param fingerprint o que a tentativa pede, para comparar com uma repetição
   * @return o pagamento como foi guardado, ou vazio quando nada foi guardado
   */
  Optional<StoredPayment> insert(
      Payment created,
      PaymentProvider provider,
      IdempotencyKey key,
      RequestFingerprint fingerprint);

  /** O pagamento, ou vazio quando nenhum pagamento da organização tem esse identificador. */
  Optional<StoredPayment> find(TenantId tenantId, PaymentId paymentId);

  /**
   * O relógio do banco, de onde vem todo instante de um pagamento. O relógio da aplicação não é
   * comparado com um prazo que o banco gravou.
   */
  Instant now();

  /**
   * O pagamento, bloqueado até a transação terminar, e a hora em que isso foi obtido. Ninguém mais
   * o muda nesse intervalo, então o que é decidido sobre ele é guardado sem uma segunda leitura.
   *
   * <p>O contador de uso da organização é bloqueado antes (ADR-006); isso também limita a espera
   * aqui.
   */
  Optional<LockedPayment> lock(TenantId tenantId, PaymentId paymentId);

  /** O pagamento que esta chave criou na organização, qualquer que seja o estado dele. */
  Optional<StoredPayment> findByKey(TenantId tenantId, IdempotencyKey key);

  /** O único pagamento da organização que ainda não tem desfecho. */
  Optional<StoredPayment> findOpen(TenantId tenantId);

  /**
   * Guarda o pagamento mudado só se a versão guardada ainda for {@code readVersion}. Uma chamada
   * para cada mudança de estado: guardar só o último de dois passos deixaria um histórico que nunca
   * aconteceu, e o banco recusa os que o domínio não conhece.
   *
   * <p>Um código de Pix que chega depois de o pagamento já ter andado ainda é novidade: quem chama
   * passa o pagamento como foi lido, com o código.
   *
   * <p>O código do Pix é apagado pela mudança que encerra o pagamento, sem que se peça: dali em
   * diante ninguém deve pagá-lo.
   *
   * <p>Uma cobrança que já pertence a outro pagamento é recusada com uma exceção, e a transação só
   * pode ser desfeita, com tudo o mais que ela tinha guardado.
   *
   * @param changed o pagamento que um método do domínio devolveu
   * @param learned o código do Pix, quando o provedor acabou de dá-lo; vazio mantém o guardado
   * @param readVersion a versão sobre a qual a mudança foi decidida
   * @return o pagamento como foi guardado, ou vazio quando a versão já não era essa
   */
  Optional<StoredPayment> update(Payment changed, Optional<PixCode> learned, long readVersion);

  /**
   * Um pagamento que ninguém mais pode mudar agora.
   *
   * @param stored o pagamento, como a última transação que o mudou o deixou
   * @param lockedAt a hora do banco, lida depois da espera pelo lock
   */
  record LockedPayment(StoredPayment stored, Instant lockedAt) {

    public LockedPayment {
      Objects.requireNonNull(stored, "stored");
      Objects.requireNonNull(lockedAt, "lockedAt");
    }
  }

  /**
   * Um pagamento como está guardado.
   *
   * @param payment o pagamento
   * @param provider a quem a cobrança foi pedida
   * @param fingerprint o que a requisição que o criou pediu
   * @param pixCode o código para pagar, enquanto um Pix está aberto e o provedor já o deu
   * @param version a versão que uma mudança precisa nomear
   * @param createdAt quando foi criado, na hora do banco
   * @param updatedAt quando mudou pela última vez, na hora do banco
   */
  record StoredPayment(
      Payment payment,
      PaymentProvider provider,
      RequestFingerprint fingerprint,
      Optional<PixCode> pixCode,
      long version,
      Instant createdAt,
      Instant updatedAt) {

    public StoredPayment {
      Objects.requireNonNull(payment, "payment");
      Objects.requireNonNull(provider, "provider");
      Objects.requireNonNull(fingerprint, "fingerprint");
      Objects.requireNonNull(pixCode, "pixCode");
      Objects.requireNonNull(createdAt, "createdAt");
      Objects.requireNonNull(updatedAt, "updatedAt");
    }
  }
}
