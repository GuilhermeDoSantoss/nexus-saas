package com.guilhermedosantoss.nexus.payments.adapter.outbound.provider;

import com.guilhermedosantoss.nexus.payments.domain.payment.CardAuthentication;
import com.guilhermedosantoss.nexus.payments.domain.payment.EncryptedCard;
import com.guilhermedosantoss.nexus.payments.domain.payment.Payer;
import com.guilhermedosantoss.nexus.payments.domain.payment.Payment;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentId;
import com.guilhermedosantoss.nexus.payments.domain.payment.PixCode;
import com.guilhermedosantoss.nexus.payments.domain.payment.ProviderReference;
import com.guilhermedosantoss.nexus.shared.domain.money.Money;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Currency;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Um pedido na linguagem do PagBank ({@code PAY-07}): o que se escreve para criá-lo e o que se lê
 * dele. É o único lugar que conhece os nomes dos campos da API de Pedidos.
 *
 * <p><b>O que se lê</b> é o que decide um pagamento: de quem é a cobrança, em que estado está,
 * quanto foi recebido e o código que paga o Pix. O pedido também traz o nome, o documento e o
 * telefone de quem pagou; nada disso é tirado da resposta ({@code GOV-19}).
 *
 * <p><b>Nada é adivinhado</b> ({@link PagBankJson}): o que falta ou não tem a forma documentada
 * fica vazio, e quem usa decide o que isso significa.
 *
 * @param reference o identificador do pedido, que é a referência gravada no pagamento
 * @param payment o pagamento nosso de que ele prova ser; vazio quando não prova
 * @param charges as cobranças do pedido, na ordem em que vieram
 */
record PagBankOrder(
    ProviderReference reference, Optional<PaymentId> payment, List<Charge> charges) {

  /**
   * Uma cobrança do pedido.
   *
   * @param status o estado, como o provedor o escreve
   * @param asked quanto foi cobrado
   * @param kept quanto foi pago menos o que já foi devolvido
   * @param pixCode o código que paga o Pix
   * @param deadline até quando o Pix pode ser pago
   * @param bankAnswer o código com que o banco respondeu a um cartão, aprovado ou não; só para quem
   *     lê o log de uma recusa
   */
  record Charge(
      String status,
      Optional<Money> asked,
      Optional<Money> kept,
      Optional<PixCode> pixCode,
      Optional<Instant> deadline,
      Optional<String> bankAnswer) {}

  /** Como começa o identificador de um pedido, em todo exemplo que o provedor publica. */
  private static final String ORDER = "ORDE_";

  /**
   * O caminho de um campo do pedido, como {@code charges[0].payment_method.pix}. Sem espaço e sem
   * número longo, para que um nome de pessoa ou um documento nunca passe por ele.
   */
  private static final Pattern FIELD =
      Pattern.compile("[a-z_]{1,40}(\\[\\d{1,2}])?(\\.[a-z_]{1,40}(\\[\\d{1,2}])?){0,5}");

  /**
   * A forma de um código de erro ou do nome de um motivo. Sem espaço e sem número longo, para que
   * um documento ou um texto livre do provedor nunca passe por ela.
   */
  private static final Pattern REASON = Pattern.compile("\\d{5}|[a-z_]{1,40}");

  /** O código de uma resposta do banco: cinco dígitos, e nunca o texto que a acompanha. */
  private static final Pattern BANK_ANSWER = Pattern.compile("\\d{5}");

  PagBankOrder {
    charges = List.copyOf(charges);
  }

  /**
   * O corpo de {@code POST /orders} que cria a cobrança de um pagamento.
   *
   * <p>O nosso identificador vai no pedido e na cobrança: no pedido, porque é dali que uma
   * notificação o lê; na cobrança, porque é ela que recebe o dinheiro. De quem paga vai só o
   * documento, o único campo que o provedor marca como obrigatório, e o cartão quando é com ele que
   * se paga. O que o 3DS pede a mais (e-mail, telefone e endereço) fica entre a página e ele.
   *
   * @param payment o pagamento; se for um Pix, com um prazo
   * @param payer quem paga; se for por cartão, com ele, e por débito, com a autenticação dele
   * @param notifications onde o provedor avisa que algo mudou; vazio, ele não avisa
   */
  static byte[] request(Payment payment, Payer payer, Optional<String> notifications) {
    ObjectNode order = PagBankJson.MAPPER.createObjectNode();
    order.put("reference_id", payment.id().toString());
    order.putObject("customer").put("tax_id", payer.document().value());

    ObjectNode charge = order.putArray("charges").addObject();
    charge.put("reference_id", payment.id().toString());
    charge.put(
        "description",
        "Nexus %s, %d dias".formatted(payment.terms().plan(), payment.terms().periodDays()));
    charge
        .putObject("amount")
        .put("value", payment.terms().price().cents())
        .put("currency", payment.terms().price().currency().getCurrencyCode());
    ObjectNode method = charge.putObject("payment_method");
    switch (payment.method()) {
      case PIX -> pix(method, payment);
      case CREDIT_CARD -> creditCard(method, cardOf(payer));
      case DEBIT_CARD -> debitCard(method, cardOf(payer));
    }

    notifications.ifPresent(address -> order.putArray("notification_urls").add(address));
    return PagBankJson.MAPPER.writeValueAsBytes(order);
  }

  private static void pix(ObjectNode method, Payment payment) {
    Instant deadline =
        payment.expiresAt().orElseThrow(() -> new IllegalArgumentException("A Pix has a deadline"));
    method.put("type", "PIX");
    // Sem frações de segundo, como em todo exemplo da documentação.
    method
        .putObject("pix")
        .put("expiration_date", deadline.truncatedTo(ChronoUnit.SECONDS).toString());
  }

  private static EncryptedCard cardOf(Payer payer) {
    return payer
        .card()
        .orElseThrow(() -> new IllegalArgumentException("There is no card to charge"));
  }

  /** À vista e cobrado na hora: sem captura, seria só uma reserva, que nunca viraria pagamento. */
  private static void creditCard(ObjectNode method, EncryptedCard card) {
    method.put("type", "CREDIT_CARD").put("installments", 1).put("capture", true);
    encrypted(method, card);
  }

  /**
   * Sem parcelas nem captura, que o provedor declara só para o crédito, e com a autenticação do
   * portador, que ele exige no débito.
   *
   * <p>O esquema do endpoint marca {@code eci} como obrigatório, e o exemplo do 3DS feito pelo
   * próprio provedor manda só o tipo e o identificador. Aqui se segue o exemplo; qual dos dois vale
   * é uma das provas a fazer no sandbox.
   */
  private static void debitCard(ObjectNode method, EncryptedCard card) {
    CardAuthentication authentication =
        card.authentication()
            .orElseThrow(() ->
                new IllegalArgumentException("A debit card needs an authentication of its holder"));
    method.put("type", "DEBIT_CARD");
    encrypted(method, card);
    method.putObject("authentication_method").put("type", "THREEDS").put("id", authentication.id());
  }

  /**
   * O cartão não é guardado no provedor, porque não há renovação automática que o use de novo.
   *
   * <p>O nome do portador vai dentro do cartão, onde a referência do endpoint o declara. O guia do
   * mesmo provedor o põe um nível acima; qual dos dois vale é uma das provas a fazer no sandbox.
   */
  private static void encrypted(ObjectNode method, EncryptedCard card) {
    method
        .putObject("card")
        .put("encrypted", card.value())
        .put("store", false)
        .putObject("holder")
        .put("name", card.holder());
  }

  /** O pedido que a resposta traz; vazio quando ela não é um, ou não diz qual é. */
  static Optional<PagBankOrder> read(byte[] body) {
    return PagBankJson.parse(body)
        .flatMap(order ->
            PagBankJson.text(order.path("id"))
                .flatMap(PagBankOrder::reference)
                .map(reference ->
                    new PagBankOrder(reference, owner(order), charges(order.path("charges")))));
  }

  /**
   * De qual pagamento é o pedido. O nosso identificador vai nele e na cobrança, e os dois o
   * devolvem: basta um dizer, desde que nenhum diga outra coisa. Um valor que não é um
   * identificador nosso conta como outra coisa, porque o pedido pode ser de outro sistema da mesma
   * conta.
   */
  private static Optional<PaymentId> owner(JsonNode order) {
    Set<Optional<PaymentId>> cited =
        Stream.concat(Stream.of(order), order.path("charges").valueStream())
            .map(part -> part.path("reference_id"))
            .filter(field -> !field.isMissingNode() && !field.isNull())
            .map(field -> PagBankJson.text(field).flatMap(PaymentId::parse))
            .collect(Collectors.toSet());
    return cited.size() == 1 ? cited.iterator().next() : Optional.empty();
  }

  /**
   * Um motivo com que o provedor recusou uma requisição.
   *
   * @param reason o código ou, na falta dele, o nome do motivo; é o que decide
   * @param field o campo que ele aponta, quando aponta um; só para quem lê o log
   */
  record Refusal(String reason, Optional<String> field) {

    /** O motivo e o nome de um campo, sem nenhum texto livre que o provedor tenha escrito. */
    @Override
    public String toString() {
      String shown = REASON.matcher(reason).matches() ? reason : "?";
      return field.map(name -> shown + " " + name).orElse(shown);
    }
  }

  /**
   * Por que o provedor recusou uma requisição. Vazio quando a resposta não é uma recusa como ele
   * documenta, ou quando algum dos erros vem sem motivo: uma explicação pela metade não prova nada.
   *
   * <p>Ele documenta dois formatos. No dos erros da cobrança, o código está sempre lá. No dos erros
   * do pedido, onde fica quem paga, o código é opcional e o nome do motivo vem em {@code error}.
   */
  static List<Refusal> refusals(byte[] body) {
    JsonNode errors =
        PagBankJson.parse(body)
            .map(answer -> answer.path("error_messages"))
            .orElseGet(PagBankJson.MAPPER::createArrayNode);
    List<Refusal> refusals = new ArrayList<>();
    for (JsonNode error : errors) {
      JsonNode code = error.path("code");
      Optional<String> reason =
          PagBankJson.text(code.isMissingNode() || code.isNull() ? error.path("error") : code);
      if (reason.isEmpty()) {
        return List.of();
      }
      refusals.add(
          new Refusal(
              reason.get(),
              PagBankJson.text(error.path("parameter_name"))
                  .filter(name -> FIELD.matcher(name).matches())));
    }
    return List.copyOf(refusals);
  }

  private static Optional<ProviderReference> reference(String identifier) {
    return identifier.startsWith(ORDER)
        ? PagBankJson.accepted(identifier, ProviderReference::new)
        : Optional.empty();
  }

  private static List<Charge> charges(JsonNode charges) {
    List<Charge> read = new ArrayList<>();
    for (JsonNode charge : charges) {
      JsonNode amount = charge.path("amount");
      JsonNode summary = amount.path("summary");
      Optional<String> currency = PagBankJson.text(amount.path("currency"));
      read.add(
          new Charge(
              PagBankJson.text(charge.path("status")).orElse(""),
              cents(amount.path("value")).flatMap(cents -> money(cents, currency)),
              cents(summary.path("paid"))
                  .flatMap(paid -> cents(summary.path("refunded")).map(back -> paid - back))
                  .flatMap(kept -> money(kept, currency)),
              PagBankJson.text(charge.path("qr_code").path("text"))
                  .flatMap(code -> PagBankJson.accepted(code, PixCode::new)),
              PagBankJson.text(charge.path("payment_method").path("pix").path("expiration_date"))
                  .flatMap(PagBankOrder::instant),
              PagBankJson.text(charge.path("payment_response").path("code"))
                  .filter(code -> BANK_ANSWER.matcher(code).matches())));
    }
    return read;
  }

  /** Centavos inteiros, como documentado; uma fração ou um texto não é uma quantia. */
  private static Optional<Long> cents(JsonNode field) {
    return field.isIntegralNumber() && field.canConvertToLong()
        ? Optional.of(field.longValue())
        : Optional.empty();
  }

  /**
   * Na moeda que o provedor diz, seja qual for: é o domínio que compara com o que foi cobrado. Zero
   * não é dinheiro, e um código que não é de moeda nenhuma não forma uma quantia.
   */
  private static Optional<Money> money(long cents, Optional<String> currency) {
    return cents > 0
        ? currency
            .flatMap(code -> PagBankJson.accepted(code, Currency::getInstance))
            .map(known -> new Money(cents, known))
        : Optional.empty();
  }

  /** Com o deslocamento em relação a UTC, que o provedor escreve ora como Z, ora como -03:00. */
  private static Optional<Instant> instant(String text) {
    try {
      return Optional.of(OffsetDateTime.parse(text).toInstant());
    } catch (DateTimeException notAnInstant) {
      return Optional.empty();
    }
  }
}
