package com.guilhermedosantoss.nexus.payments.adapter.outbound.provider;

import com.guilhermedosantoss.nexus.payments.application.dto.CardAuthenticationSession;
import com.guilhermedosantoss.nexus.payments.application.dto.CardPublicKey;
import com.guilhermedosantoss.nexus.payments.application.dto.PaymentEnvironment;
import com.guilhermedosantoss.nexus.payments.application.port.ChargeObservation;
import com.guilhermedosantoss.nexus.payments.application.port.ChargeOutcome;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentGateway;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentProvider;
import com.guilhermedosantoss.nexus.payments.domain.payment.Payer;
import com.guilhermedosantoss.nexus.payments.domain.payment.Payment;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentId;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentMethod;
import com.guilhermedosantoss.nexus.payments.domain.payment.ProviderReference;
import com.guilhermedosantoss.nexus.payments.domain.payment.ReceivedMoney;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.JsonNode;

/**
 * O PagBank, pela API de Pedidos (ADR-007): o Pix ({@code PAY-07}), o cartão de crédito à vista
 * ({@code PAY-08}) e, onde for ligado, o de débito com 3DS ({@code PAY-09}).
 *
 * <p><b>A cobrança de um pagamento é o pedido</b> ({@code ORDE_…}), e não a cobrança que ele contém
 * ({@code CHAR_…}): o pedido existe desde a criação, é por ele que se pergunta e é ele que uma
 * notificação cita.
 *
 * <p><b>Uma recusa precisa ser provada.</b> Dizer que nada foi cobrado libera a organização para
 * comprar de novo, então só vale como recusa o que o provedor documenta como tal, pelo código de
 * erro dele ou pelo nome do motivo, ou uma credencial recusada, que ele não processa. Uma resposta
 * que não se reconhece é uma dúvida.
 *
 * <p><b>Um pedido também precisa provar de quem é.</b> A referência gravada num pagamento é
 * definitiva: a de um pedido alheio o prenderia para sempre a uma cobrança que nunca vai decidi-lo.
 *
 * <p><b>O pedido não é repetido</b> quando a resposta não chega. A chave de idempotência já vai
 * nele, derivada do pagamento, mas a página do endpoint não a declara; repetir só passa a ser
 * seguro depois de provado no sandbox (ADR-007, seção 3).
 *
 * <p><b>Um cartão aprovado na criação ainda não é um pagamento confirmado.</b> A resposta só diz
 * que a cobrança existe; quem confirma é a consulta autenticada, com o valor na mão, como em
 * qualquer outro meio.
 *
 * <p>O contrato foi lido na documentação oficial e está provado aqui com respostas iguais às dela.
 * <strong>Isso não é homologação</strong>, que depende do sandbox do provedor.
 */
public final class PagBankPaymentGateway implements PaymentGateway {

  private static final Logger LOG = LoggerFactory.getLogger(PagBankPaymentGateway.class);

  private static final String ORDERS = "/orders";

  /** A chave com que a página cifra cartões; o provedor tem outras, para outros fins. */
  private static final String CARD_KEY = "/public-keys/card";

  /** Onde se abre a autenticação de um cartão, em outro endereço que não o da API de Pedidos. */
  private static final String AUTHENTICATIONS = "/checkout-sdk/sessions";

  private static final int UNAUTHORIZED = 401;
  private static final int FORBIDDEN = 403;

  /** Quanto o prazo do provedor pode diferir do pedido sem que valha a pena olhar. */
  private static final Duration SAME_DEADLINE = Duration.ofMinutes(1);

  /**
   * Os status em que uma recusa documentada vem. O segundo é o do limite de uso, que o provedor
   * descreve ora com um, ora com o outro. O status sozinho não prova nada: quem prova é o código.
   */
  private static final Set<Integer> REFUSED = Set.of(400, 429);

  /**
   * As recusas documentadas para a criação de um pedido que vêm antes de qualquer cobrança: campo
   * que falta, inválido ou desconhecido, limite de uso, conta sem chave Pix e Open Finance. Cada
   * código está ao lado do nome que a mesma tabela dá a ele, que vem sozinho em um dos formatos.
   *
   * <p>O {@code 40005} fica de fora de propósito: ele diz que a chave de idempotência já foi usada,
   * ou seja, que um pedido deste pagamento pode existir.
   */
  private static final Set<String> NOTHING_WAS_CREATED =
      Set.of(
          "40001", "required_parameter",
          "40002", "invalid_parameter",
          "40003", "parameter_unknow",
          "40004", "rate_limit",
          "40010", "pix_key_not_found",
          "40011", "open_finance_unsupported");

  private final PagBankHttp http;
  private final Optional<PagBankHttp> authentications;
  private final Optional<String> notifications;

  /**
   * @param client o cliente HTTP, com o tempo de conexão definido e sem seguir redirecionamentos
   * @param baseUrl onde a API responde, sem barra no fim
   * @param token o token da conta; um segredo
   * @param patience quanto uma chamada pode durar ao todo
   * @param authentications onde se abre a autenticação de um cartão; vazio, o débito não é
   *     oferecido, porque não há débito sem ela
   * @param notifications o endereço público em que as notificações são recebidas, quando há um
   */
  public PagBankPaymentGateway(
      HttpClient client,
      URI baseUrl,
      String token,
      Duration patience,
      Optional<URI> authentications,
      Optional<URI> notifications) {
    this.http = new PagBankHttp(client, baseUrl, token, patience);
    this.authentications =
        authentications.map(address -> new PagBankHttp(client, address, token, patience));
    this.notifications = notifications.map(URI::toString);
  }

  @Override
  public PaymentProvider provider() {
    return PaymentProvider.PAGBANK;
  }

  /**
   * Sempre o de testes: a configuração não aceita o endereço de produção, e a autorização para
   * cobrar de verdade muda os dois lugares juntos.
   */
  @Override
  public PaymentEnvironment environment() {
    return PaymentEnvironment.SANDBOX;
  }

  @Override
  public Set<PaymentMethod> methods() {
    return authentications.isPresent()
        ? EnumSet.of(PaymentMethod.PIX, PaymentMethod.CREDIT_CARD, PaymentMethod.DEBIT_CARD)
        : EnumSet.of(PaymentMethod.PIX, PaymentMethod.CREDIT_CARD);
  }

  @Override
  public boolean needsCard(PaymentMethod method) {
    return method.usesCard();
  }

  /**
   * Uma conta sem chave é respondida com um erro, e não com uma chave nova: criá-la é uma mudança
   * na conta, que cabe a quem cuida dela.
   */
  @Override
  public Optional<CardPublicKey> cardPublicKey() {
    if (!(http.get(CARD_KEY) instanceof PagBankHttp.Received answer)) {
      LOG.warn("The provider did not answer when asked for the key that protects cards");
      return Optional.empty();
    }
    if (!isSuccess(answer)) {
      if (!refusedOurCredential(answer.status())) {
        LOG.warn(
            "The provider answered HTTP {} when asked for the key that protects cards",
            answer.status());
      }
      return Optional.empty();
    }
    Optional<CardPublicKey> key =
        PagBankJson.parse(answer.body())
            .flatMap(body -> PagBankJson.text(body.path("public_key")))
            .flatMap(value -> PagBankJson.accepted(value, CardPublicKey::new));
    if (key.isEmpty()) {
      LOG.error("The provider answered a key that cannot protect a card");
    }
    return key;
  }

  /**
   * O prazo é o que o provedor disser. Ele não é comparado com o relógio daqui: se os dois
   * discordassem, uma sessão boa pareceria vencida, e o débito pararia sem motivo.
   */
  @Override
  public Optional<CardAuthenticationSession> openCardAuthentication() {
    PagBankHttp address =
        authentications.orElseThrow(
            () -> new IllegalStateException("No card is authenticated where debit is not offered"));
    if (!(address.post(AUTHENTICATIONS) instanceof PagBankHttp.Received answer)) {
      LOG.warn("The provider did not answer when asked to authenticate a card");
      return Optional.empty();
    }
    if (!isSuccess(answer)) {
      if (!refusedOurCredential(answer.status())) {
        LOG.warn(
            "The provider answered HTTP {} when asked to authenticate a card", answer.status());
      }
      return Optional.empty();
    }
    Optional<CardAuthenticationSession> session =
        PagBankJson.parse(answer.body()).flatMap(PagBankPaymentGateway::session);
    if (session.isEmpty()) {
      LOG.error("The provider answered a session that cannot authenticate a card");
    }
    return session;
  }

  /** O prazo vem em milissegundos desde 1970, diferente de toda data da API de Pedidos. */
  private static Optional<CardAuthenticationSession> session(JsonNode body) {
    JsonNode deadline = body.path("expires_at");
    return deadline.canConvertToLong()
        ? PagBankJson.text(body.path("session"))
            .flatMap(value ->
                PagBankJson.accepted(
                    value,
                    accepted ->
                        new CardAuthenticationSession(
                            accepted, Instant.ofEpochMilli(deadline.longValue()))))
        : Optional.empty();
  }

  @Override
  public ChargeOutcome requestCharge(Payment payment, Payer payer) {
    if (!methods().contains(payment.method())) {
      throw new IllegalArgumentException("This provider does not charge by this method here");
    }
    byte[] order = PagBankOrder.request(payment, payer, notifications);
    return switch (http.post(ORDERS, idempotencyKey(payment.id()), order)) {
      case PagBankHttp.NeverSent unsent -> new ChargeOutcome.NotCreated();
      case PagBankHttp.Lost lost -> new ChargeOutcome.Unknown();
      case PagBankHttp.Received answer when isSuccess(answer) ->
          PagBankOrder.read(answer.body())
              .map(created -> outcome(created, payment))
              .orElseGet(ChargeOutcome.Unknown::new);
      case PagBankHttp.Received answer -> refusal(payment.id(), answer);
    };
  }

  /** Sempre a mesma para o mesmo pagamento; sem hífens, como nos exemplos do provedor. */
  private static String idempotencyKey(PaymentId payment) {
    return payment.toString().replace("-", "");
  }

  private static boolean isSuccess(PagBankHttp.Received answer) {
    return answer.status() / 100 == 2;
  }

  /**
   * O que um pedido criado significa. O identificador de um pedido nosso nunca é perdido: sem o
   * código, ou com um estado que não se conhece, a cobrança existe e a rotina de reconciliação
   * pergunta por ela.
   */
  private static ChargeOutcome outcome(PagBankOrder order, Payment payment) {
    if (order.payment().filter(payment.id()::equals).isEmpty()) {
      // Num Pix, ninguém recebeu o código e ninguém o paga. Num cartão, pode ter havido cobrança.
      // Nos dois é uma dúvida, e a referência fica no log para quem opera conferir.
      LOG.error(
          "The provider answered the charge of payment {} with order {}, which does not prove to be"
              + " of it",
          payment.id(),
          order.reference().value());
      return new ChargeOutcome.Unknown();
    }
    return onlyCharge(order)
        .<ChargeOutcome>flatMap(charge ->
            switch (charge.status()) {
              case "WAITING" -> waiting(order.reference(), charge, payment);
              case "DECLINED" -> {
                noticeRefusal(order.reference(), charge);
                yield Optional.of(new ChargeOutcome.Declined(Optional.of(order.reference())));
              }
              default -> Optional.empty();
            })
        .orElseGet(() -> new ChargeOutcome.InProgress(order.reference()));
  }

  /**
   * O código só é entregue a quem paga se cobra exatamente o preço da compra. Um cartão que espera
   * não espera por quem comprou, e por isso não entrega nada.
   */
  private static Optional<ChargeOutcome> waiting(
      ProviderReference reference, PagBankOrder.Charge charge, Payment payment) {
    if (!payment.method().waitsForPayer()) {
      return Optional.empty();
    }
    if (charge.asked().filter(payment.terms().price()::equals).isEmpty()) {
      LOG.error("The provider asks for another amount for payment {}", payment.id());
      return Optional.empty();
    }
    return charge
        .pixCode()
        .flatMap(code ->
            charge
                .deadline()
                .map(deadline -> {
                  noticeAnother(deadline, payment);
                  return new ChargeOutcome.AwaitingPayer(reference, code, deadline);
                }));
  }

  /**
   * Por que o banco recusou o cartão. Fica só no log, para quem atende um cliente: na resposta, um
   * programa que testa cartões roubados leria nele o que corrigir no próximo.
   */
  private static void noticeRefusal(ProviderReference reference, PagBankOrder.Charge charge) {
    LOG.info(
        "Charge {} was declined at the provider, reason {}",
        reference.value(),
        charge.bankAnswer().orElse("unknown"));
  }

  /**
   * O prazo que vale é o do provedor, porque é ele que aceita ou recusa o pagamento. Uma diferença
   * grande fica no log: pode ser um limite dele que ninguém conhecia, ou um fuso trocado, que
   * venceria aqui um Pix ainda pagável lá.
   */
  private static void noticeAnother(Instant deadline, Payment payment) {
    payment
        .expiresAt()
        .filter(asked -> Duration.between(asked, deadline).abs().compareTo(SAME_DEADLINE) > 0)
        .ifPresent(asked ->
            LOG.warn(
                "The provider set another deadline for payment {}: {} instead of {}",
                payment.id(),
                deadline,
                asked));
  }

  /**
   * A cobrança do pedido. Um pedido nosso tem uma só; com duas não há como dizer qual delas decide,
   * e ninguém além de uma pessoa resolve.
   */
  private static Optional<PagBankOrder.Charge> onlyCharge(PagBankOrder order) {
    if (order.charges().size() > 1) {
      LOG.error("Order {} has {} charges", order.reference().value(), order.charges().size());
    }
    return order.charges().size() == 1 ? Optional.of(order.charges().getFirst()) : Optional.empty();
  }

  private static ChargeOutcome refusal(PaymentId payment, PagBankHttp.Received answer) {
    int status = answer.status();
    if (refusedOurCredential(status)) {
      return new ChargeOutcome.NotCreated();
    }
    List<PagBankOrder.Refusal> refusals = PagBankOrder.refusals(answer.body());
    if (REFUSED.contains(status)
        && !refusals.isEmpty()
        && refusals.stream()
            .map(PagBankOrder.Refusal::reason)
            .allMatch(NOTHING_WAS_CREATED::contains)) {
      LOG.warn("The provider refused the charge of payment {}: {}", payment, refusals);
      return new ChargeOutcome.NotCreated();
    }
    LOG.warn(
        "The provider answered HTTP {} for the charge of payment {}: {}",
        status,
        payment,
        refusals);
    return new ChargeOutcome.Unknown();
  }

  /**
   * Se o provedor não aceitou quem somos. É um erro no log, e não um aviso: nenhuma compra passa e
   * nenhum pagamento é confirmado até alguém corrigir a credencial ou a permissão da conta.
   */
  private static boolean refusedOurCredential(int status) {
    if (status != UNAUTHORIZED && status != FORBIDDEN) {
      return false;
    }
    LOG.error("The provider refused the credential of this installation: HTTP {}", status);
    return true;
  }

  @Override
  public ChargeObservation findCharge(ProviderReference reference) {
    if (!(http.get(ORDERS + "/" + reference.value()) instanceof PagBankHttp.Received answer)) {
      return new ChargeObservation.Unknown();
    }
    if (!isSuccess(answer)) {
      if (!refusedOurCredential(answer.status())) {
        LOG.warn(
            "The provider answered HTTP {} when asked about charge {}",
            answer.status(),
            reference.value());
      }
      return new ChargeObservation.Unknown();
    }
    return PagBankOrder.read(answer.body())
        // Outro pedido no lugar do que foi perguntado não diz nada sobre este.
        .filter(order -> order.reference().equals(reference))
        .flatMap(order -> onlyCharge(order).map(charge -> observation(order, charge)))
        .orElseGet(ChargeObservation.Unknown::new);
  }

  /**
   * O que o pedido mostra. O pagamento é o que ele prova ser, e não o que quem perguntou esperava:
   * é a comparação entre os dois que protege um cliente do pagamento de outro.
   */
  private static ChargeObservation observation(PagBankOrder order, PagBankOrder.Charge charge) {
    return order
        .payment()
        .<ChargeObservation>map(payment ->
            switch (charge.status()) {
              case "PAID" -> paid(order.reference(), payment, charge);
              case "WAITING", "IN_ANALYSIS" -> new ChargeObservation.Pending(payment);
              case "DECLINED" -> {
                noticeRefusal(order.reference(), charge);
                yield new ChargeObservation.Declined(payment);
              }
              case "CANCELED" -> new ChargeObservation.Canceled(payment);
              // Entre eles AUTHORIZED: uma pré-autorização, que esta plataforma nunca pede.
              default -> new ChargeObservation.Unknown();
            })
        .orElseGet(ChargeObservation.Unknown::new);
  }

  /**
   * O dinheiro recebido é o que ficou: o pago menos o já devolvido. Uma devolução parcial mantém a
   * cobrança como paga no provedor, e é o valor menor que a mostra como divergência. Isso só
   * acontece se alguém perguntar: por um pagamento já confirmado, só depois de um aviso do
   * provedor.
   */
  private static ChargeObservation paid(
      ProviderReference reference, PaymentId payment, PagBankOrder.Charge charge) {
    return charge
        .kept()
        .<ChargeObservation>map(
            money -> new ChargeObservation.Paid(new ReceivedMoney(payment, reference, money)))
        .orElseGet(ChargeObservation.Unknown::new);
  }
}
