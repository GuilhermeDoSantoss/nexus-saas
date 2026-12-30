package com.guilhermedosantoss.nexus.payments.domain.payment;

import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/**
 * Uma cobrança pelo plano pago ({@code PAY-01}, ADR-007). Imutável: toda mudança devolve um novo
 * pagamento, ou nada quando não há o que mudar, para que uma observação repetida ou atrasada do
 * provedor não escreva o pagamento outra vez.
 *
 * <p><b>Observações e pedidos são coisas diferentes.</b> O que o provedor mostra chega em qualquer
 * ordem: a notificação de um pagamento pode ser tratada antes da resposta que criou a cobrança. Uma
 * observação sobre um pagamento encerrado, portanto, não é mudança ({@link #awaitPayer}, {@link
 * #startProcessing}, {@link #decline}, {@link #cancelVerified}, {@link #expire}), com uma exceção:
 * a recusa ou o cancelamento de um pagamento <em>confirmado</em> não é uma mensagem velha, é o
 * dinheiro saindo, e nunca é absorvido em silêncio. O pedido de uma pessoa ({@link #giveUp}) é
 * respondido: quando não pode ser atendido, é recusado.
 *
 * <p><b>Invariantes protegidas aqui.</b>
 *
 * <ul>
 *   <li>Um pagamento pertence a uma organização por toda a vida e lembra quem o pediu, o que foi
 *       comprado e por quanto. Nada disso muda depois de criado.
 *   <li>O estado só anda pelas transições de {@link PaymentStatus}. Um estado terminal nunca é
 *       deixado, chegue o que chegar depois e em qualquer ordem.
 *   <li>O único caminho para {@link PaymentStatus#CONFIRMED} é {@link #settle}, com o valor e a
 *       moeda exatos, mostrados pelo provedor para este mesmo pagamento e esta mesma cobrança.
 *   <li>Só um Pix espera por quem paga e só um Pix expira ({@link PaymentMethod#waitsForPayer}).
 *       Ele tem um prazo desde o início, o que foi pedido ao provedor, e o que vale é o que o
 *       provedor responde ({@link #awaitPayer}).
 *   <li>Um pagamento é uma cobrança no provedor: depois de conhecida, a referência dela nunca é
 *       trocada.
 *   <li>Uma pessoa só pode abandonar uma cobrança que com certeza ainda não foi paga ({@link
 *       #giveUp}). A cobrança de resultado desconhecido é encerrada pelo que o provedor mostra,
 *       nunca por um desejo.
 * </ul>
 *
 * <p><b>Invariantes protegidas em outro lugar, de propósito.</b> Quem pode pedir uma cobrança (a
 * matriz de permissões); que uma organização tem uma cobrança aberta por vez e que a mesma
 * requisição não cria duas (constraints do banco, que enxergam todos os pagamentos e todas as
 * requisições simultâneas); e que um pagamento compra um período ({@code entitlements}, na
 * transação que confirma).
 *
 * <p>Os dados de quem paga (documento, nome, cartão) não estão aqui porque nunca são guardados
 * ({@code GOV-19}). Os instantes vêm de quem chama, que os lê do relógio do banco.
 */
public final class Payment {

  /**
   * Quanto tempo depois do prazo um Pix sem pagamento é dado como não pago ({@link #unpaidFrom}).
   * Alguém pode pagar no último segundo, e o provedor precisa de um momento para mostrá-lo; dois
   * minutos também cobrem uma pequena diferença entre o relógio dele e o nosso. Para a organização,
   * que espera para poder comprar de novo, eles não são nada perto da validade do código.
   */
  static final Duration UNPAID_MARGIN = Duration.ofMinutes(2);

  private final TenantId tenantId;
  private final PaymentId id;
  private final IdentityId requestedBy;
  private final PurchaseTerms terms;
  private final PaymentMethod method;
  private final PaymentStatus status;
  private final Instant expiresAt;
  private final ProviderReference providerReference;
  private final Instant confirmedAt;

  private Payment(
      TenantId tenantId,
      PaymentId id,
      IdentityId requestedBy,
      PurchaseTerms terms,
      PaymentMethod method,
      PaymentStatus status,
      Instant expiresAt,
      ProviderReference providerReference,
      Instant confirmedAt) {
    this.tenantId = Objects.requireNonNull(tenantId, "tenantId");
    this.id = Objects.requireNonNull(id, "id");
    this.requestedBy = Objects.requireNonNull(requestedBy, "requestedBy");
    this.terms = Objects.requireNonNull(terms, "terms");
    this.method = Objects.requireNonNull(method, "method");
    this.status = Objects.requireNonNull(status, "status");
    this.expiresAt = expiresAt;
    this.providerReference = providerReference;
    this.confirmedAt = confirmedAt;

    boolean awaiting = status == PaymentStatus.AWAITING_PAYMENT;
    boolean confirmed = status == PaymentStatus.CONFIRMED;
    boolean expired = status == PaymentStatus.EXPIRED;
    require(method.waitsForPayer() == (expiresAt != null), "A Pix, and only a Pix, has a deadline");
    require(
        method.waitsForPayer() || !(awaiting || expired),
        "A card neither waits for the payer nor expires");
    require(
        providerReference != null || !(awaiting || confirmed),
        "A charge that can be paid, or was, has a reference at the provider");
    require(
        confirmed == (confirmedAt != null),
        "A confirmed payment, and only it, has the instant of its confirmation");
  }

  private static void require(boolean condition, String rule) {
    if (!condition) {
      throw new IllegalStateException(rule);
    }
  }

  /**
   * Um pagamento novo, {@link PaymentStatus#CREATED}, com um identificador recém-criado. Ele existe
   * antes de o provedor ser chamado, para que uma falha nunca deixe lá uma cobrança que ninguém
   * conhece aqui.
   *
   * @param expiresAt o prazo a pedir ao provedor para um Pix; vazio para um cartão
   */
  public static Payment create(
      TenantId tenantId,
      IdentityId requestedBy,
      PurchaseTerms terms,
      PaymentMethod method,
      Optional<Instant> expiresAt) {
    return new Payment(
        tenantId,
        PaymentId.generate(),
        requestedBy,
        terms,
        method,
        PaymentStatus.CREATED,
        expiresAt.orElse(null),
        null,
        null);
  }

  /** Um pagamento como está guardado; o construtor confere as invariantes outra vez. */
  public static Payment stored(
      TenantId tenantId,
      PaymentId id,
      IdentityId requestedBy,
      PurchaseTerms terms,
      PaymentMethod method,
      PaymentStatus status,
      Optional<Instant> expiresAt,
      Optional<ProviderReference> providerReference,
      Optional<Instant> confirmedAt) {
    return new Payment(
        tenantId,
        id,
        requestedBy,
        terms,
        method,
        status,
        expiresAt.orElse(null),
        providerReference.orElse(null),
        confirmedAt.orElse(null));
  }

  /**
   * O pagamento com a referência que o provedor deu à cobrança dele, ou vazio quando já a tem.
   *
   * <p>Não é uma transição, e é aceito em qualquer estado: quando a resposta à criação se perde, a
   * referência chega depois, com uma notificação ou porque uma pessoa localizou a cobrança, e a
   * essa altura o pagamento pode até ter expirado. Ela continua necessária, para perguntar ao
   * provedor se chegou dinheiro.
   *
   * <p>Quem chama já conferiu que o provedor mostra este pagamento como dono da cobrança. Uma
   * referência errada ligada aqui não consegue confirmar o pagamento, porque {@link #settle}
   * confere o dono de novo, mas esconderia a certa.
   *
   * @throws IllegalStateException se o pagamento tem outra referência. A primeira fica; o dinheiro
   *     da outra cobrança passa por {@link #settle}, que o relata
   */
  public Optional<Payment> identifyAs(ProviderReference reference) {
    Objects.requireNonNull(reference, "reference");
    if (reference.equals(providerReference)) {
      return Optional.empty();
    }
    require(providerReference == null, "The payment already has another charge at the provider");
    return Optional.of(with(status, expiresAt, reference, confirmedAt));
  }

  /**
   * O Pix existe no provedor e espera por quem paga; vazio quando isso já se sabe, ou quando o
   * pagamento está encerrado.
   *
   * @param deadline até quando o provedor diz que ele pode ser pago. Substitui o prazo pedido: com
   *     um prazo menor aqui, a organização ficaria livre para iniciar outra cobrança enquanto o
   *     código desta ainda pudesse ser pago
   * @throws IllegalStateException para um cartão, ou para um Pix cuja referência não é conhecida
   */
  public Optional<Payment> awaitPayer(Instant deadline) {
    Objects.requireNonNull(deadline, "deadline");
    if (status == PaymentStatus.AWAITING_PAYMENT) {
      return deadline.equals(expiresAt)
          ? Optional.empty()
          : Optional.of(with(status, deadline, providerReference, confirmedAt));
    }
    return observe(PaymentStatus.AWAITING_PAYMENT)
        .map(waiting -> waiting.with(waiting.status, deadline, providerReference, confirmedAt));
  }

  /**
   * O resultado ainda não é conhecido, ou deixou de ser; vazio quando isso já é assim, ou quando o
   * pagamento está encerrado. Até que se saiba o resultado, a organização não pode iniciar outra
   * cobrança: a alternativa seria cobrar duas vezes.
   */
  public Optional<Payment> startProcessing() {
    return observe(PaymentStatus.PROCESSING);
  }

  /**
   * O provedor ou o banco recusou a cobrança; vazio quando o pagamento já tinha sido encerrado sem
   * dinheiro.
   *
   * @throws InvalidPaymentTransitionException se o pagamento está confirmado
   */
  public Optional<Payment> decline() {
    return observe(PaymentStatus.DECLINED);
  }

  /**
   * O provedor mostra a cobrança como cancelada, ou está provado que ela nunca foi feita lá; vazio
   * quando o pagamento já tinha sido encerrado sem dinheiro, que é o que ocorre quando o provedor
   * cancela um Pix que já expirou aqui.
   *
   * <p>Nunca é a resposta a uma dúvida: uma cobrança de resultado desconhecido pode ter sido paga,
   * e encerrá-la libera a organização para iniciar outra.
   *
   * @throws InvalidPaymentTransitionException se o pagamento está confirmado: isso é um estorno,
   *     com tratamento próprio (ADR-012)
   */
  public Optional<Payment> cancelVerified() {
    return observe(PaymentStatus.CANCELED);
  }

  /**
   * A organização não quer mais esta cobrança; vazio quando ela já está cancelada.
   *
   * <p>Só um Pix que espera por quem paga pode ser abandonado. Em qualquer outro estado o resultado
   * é conhecido ou desconhecido, e nenhum dos dois muda por vontade: um cartão em {@link
   * PaymentStatus#PROCESSING} abandonado aqui e cobrado lá seria pago duas vezes. O código do Pix
   * ainda pode ser pago no provedor; {@link #settle} relata então o dinheiro como atrasado.
   *
   * @throws InvalidPaymentTransitionException se o pagamento não está esperando por quem paga
   */
  public Optional<Payment> giveUp() {
    if (status == PaymentStatus.CANCELED) {
      return Optional.empty();
    }
    if (status != PaymentStatus.AWAITING_PAYMENT) {
      throw new InvalidPaymentTransitionException();
    }
    return Optional.of(with(PaymentStatus.CANCELED, expiresAt, providerReference, confirmedAt));
  }

  /**
   * O prazo passou sem pagamento; vazio quando o pagamento já está encerrado.
   *
   * <p>O relógio sozinho não sabe se o Pix foi pago. Quando a referência é conhecida, quem chama
   * pergunta antes ao provedor e só expira o que ele não mostra como pago; do contrário, um
   * dinheiro que chegou a tempo seria relatado como atrasado. A menos que o próprio provedor diga
   * que a cobrança terminou, quem chama também espera por {@link #unpaidFrom}.
   *
   * @param now o instante atual, que não pode ser anterior ao prazo: até lá ainda se pode pagar
   * @throws InvalidPaymentTransitionException se o pagamento nunca teve notícia do provedor
   * @throws IllegalStateException para um cartão que não está encerrado, ou antes do prazo
   */
  public Optional<Payment> expire(Instant now) {
    Objects.requireNonNull(now, "now");
    Optional<Payment> expired = observe(PaymentStatus.EXPIRED);
    require(expired.isEmpty() || !now.isBefore(expiresAt), "The payment can still be paid");
    return expired;
  }

  /**
   * Compara o dinheiro que o provedor mostra como recebido com esta cobrança, e diz o que ele faz
   * ao pagamento ({@link Settlement}). É o único caminho para um pagamento confirmado.
   *
   * <p>O dinheiro de uma segunda cobrança feita para este mesmo pagamento é relatado antes de
   * qualquer outra coisa, sejam quais forem o estado e o valor: isso ocorre quando a criação é
   * repetida e o provedor faz duas cobranças, e a que não nos cabe acompanhar precisa voltar.
   *
   * <p>O dinheiro de uma cobrança encerrada sem pagamento é atrasado seja qual for o valor, porque
   * nada dele vai comprar coisa alguma. Para as demais, o valor precisa ser o preço exato: menos
   * não é um pagamento, e mais é o dinheiro de alguém que precisa voltar. Um pagamento já
   * confirmado também é comparado, para que um provedor que passe a mostrar outro valor seja notado
   * em vez de ser tomado por repetição.
   *
   * <p>Uma cobrança que ainda está aberta aqui é confirmada mesmo depois do prazo: o provedor
   * aceitou o dinheiro, e o prazo existe para parar de esperar, não para recusá-lo.
   *
   * <p>Quem chama registra o que ouviu antes de liquidar, na mesma transação: a referência ({@link
   * #identifyAs}) e, para um pagamento que ainda está {@link PaymentStatus#CREATED} porque a
   * notificação chegou antes da resposta, {@link #startProcessing}. As exceções abaixo são defeitos
   * de quem chama, não situações do cliente.
   *
   * @param received o que o provedor mostrou, quando perguntado sobre a cobrança
   * @param now o instante da confirmação, quando começa o período comprado
   * @throws InvalidPaymentTransitionException se o pagamento ainda está {@link
   *     PaymentStatus#CREATED}
   * @throws IllegalArgumentException se o dinheiro é de outro pagamento
   * @throws IllegalStateException se a referência deste pagamento não é conhecida
   */
  public Settlement settle(ReceivedMoney received, Instant now) {
    Objects.requireNonNull(received, "received");
    Objects.requireNonNull(now, "now");
    if (!received.payment().equals(id)) {
      throw new IllegalArgumentException("The money received is of another payment");
    }
    require(providerReference != null, "The charge of this payment is not known");
    if (!received.reference().equals(providerReference)) {
      return new Settlement.Divergent(DivergenceReason.ANOTHER_CHARGE, received);
    }
    boolean confirmed = status == PaymentStatus.CONFIRMED;
    if (status.isTerminal() && !confirmed) {
      return new Settlement.Divergent(DivergenceReason.LATE_PAYMENT, received);
    }
    if (!confirmed && !status.allowsTransitionTo(PaymentStatus.CONFIRMED)) {
      throw new InvalidPaymentTransitionException();
    }
    if (!received.amount().equals(terms.price())) {
      return new Settlement.Divergent(DivergenceReason.AMOUNT_MISMATCH, received);
    }
    return confirmed
        ? new Settlement.AlreadyConfirmed()
        : new Settlement.Confirmed(
            with(PaymentStatus.CONFIRMED, expiresAt, providerReference, now));
  }

  /**
   * Leva uma observação pela máquina de estados. Privado: cada chamador diz o que foi visto, e uma
   * confirmação só pode ser pedida com o dinheiro em mãos.
   */
  private Optional<Payment> observe(PaymentStatus next) {
    boolean moneyLeaving =
        status == PaymentStatus.CONFIRMED
            && (next == PaymentStatus.DECLINED || next == PaymentStatus.CANCELED);
    if (next == status || (status.isTerminal() && !moneyLeaving)) {
      return Optional.empty();
    }
    if (!status.allowsTransitionTo(next)) {
      throw new InvalidPaymentTransitionException();
    }
    return Optional.of(with(next, expiresAt, providerReference, confirmedAt));
  }

  /** A mesma compra; só o que a vida de uma cobrança muda é parâmetro. */
  private Payment with(
      PaymentStatus newStatus,
      Instant newExpiresAt,
      ProviderReference newReference,
      Instant newConfirmedAt) {
    return new Payment(
        tenantId,
        id,
        requestedBy,
        terms,
        method,
        newStatus,
        newExpiresAt,
        newReference,
        newConfirmedAt);
  }

  public TenantId tenantId() {
    return tenantId;
  }

  public PaymentId id() {
    return id;
  }

  /** A pessoa que pediu a cobrança, um OWNER naquele momento. */
  public IdentityId requestedBy() {
    return requestedBy;
  }

  public PurchaseTerms terms() {
    return terms;
  }

  public PaymentMethod method() {
    return method;
  }

  public PaymentStatus status() {
    return status;
  }

  /** Até quando um Pix pode ser pago; vazio para um cartão. */
  public Optional<Instant> expiresAt() {
    return Optional.ofNullable(expiresAt);
  }

  /**
   * A partir de quando um Pix que não aparece como pago pode ser dado como não pago: o prazo dele e
   * uma margem. Vazio para um cartão, que nenhuma passagem de tempo encerra: ele pode ter sido
   * cobrado.
   */
  public Optional<Instant> unpaidFrom() {
    return expiresAt().map(deadline -> deadline.plus(UNPAID_MARGIN));
  }

  /** A cobrança no provedor; vazio até que se tenha notícia dele. */
  public Optional<ProviderReference> providerReference() {
    return Optional.ofNullable(providerReference);
  }

  /**
   * Quando o pagamento foi confirmado; vazio a menos que ele esteja {@link
   * PaymentStatus#CONFIRMED}.
   */
  public Optional<Instant> confirmedAt() {
    return Optional.ofNullable(confirmedAt);
  }
}
