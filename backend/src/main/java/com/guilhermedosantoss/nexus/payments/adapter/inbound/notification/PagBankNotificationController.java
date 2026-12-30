package com.guilhermedosantoss.nexus.payments.adapter.inbound.notification;

import com.guilhermedosantoss.nexus.payments.application.dto.NotificationOutcome;
import com.guilhermedosantoss.nexus.payments.application.dto.PaymentNotification;
import com.guilhermedosantoss.nexus.payments.application.usecase.ReceivePaymentNotificationUseCase;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.swagger.v3.oas.annotations.Hidden;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.InsufficientAuthenticationException;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Onde o PagBank avisa que uma cobrança mudou ({@code UC-PAY-04}, {@code PAY-05}, ADR-007, seção
 * 6). Tem uma cadeia de segurança própria, sem sessão, cookie nem token de CSRF: o que prova quem
 * envia está na própria requisição ({@link PagBankAuthenticity}). Uma sessão aberta no navegador
 * não dá autoridade nenhuma aqui.
 *
 * <p>O que responde, sempre sem corpo quando não é erro:
 *
 * <ul>
 *   <li>{@code 204} quando o aviso é gravado, e também quando não há aqui nada a que ele pudesse se
 *       referir: o provedor não deve enviá-lo de novo. A resposta não distingue os dois casos;
 *   <li>{@code 401 auth.authentication_required} quando nada prova quem enviou, qualquer que seja a
 *       mensagem. Nenhum pagamento é procurado;
 *   <li>{@code 5xx} quando não foi possível gravar. Se o provedor reenvia, é escolha dele. Um
 *       pagamento em aberto que conhece a sua cobrança é consultado de qualquer forma; para os
 *       outros (a resposta da criação se perdeu, uma segunda cobrança, uma mudança depois do
 *       pagamento) este era o único caminho automático, e resta uma pessoa.
 * </ul>
 *
 * <p><b>As mensagens sobre o que acontece depois da venda</b>, como uma contestação, vêm em outro
 * formato, que não diz de qual cobrança se trata, e sem mecanismo de prova documentado. Precisam da
 * mesma prova que as outras para serem aceitas. Aceitas ou não, são contadas à parte e anunciadas
 * no log, porque só uma pessoa, no painel do provedor, descobre do que se trata ({@code GOV-39}).
 * Não mudam nada aqui.
 *
 * <p><b>O que nunca vai para o log</b>: o corpo, os valores dos cabeçalhos e a nossa leitura de uma
 * mensagem sem prova. Uma recusa diz só qual mecanismo está em vigor e quais provas vieram, que é o
 * que precisa saber quem configura a conta.
 *
 * <p>Fora do contrato da API ({@code openapi/nexus-api.yaml}): não é para os nossos clientes, o
 * formato não é nosso, e o provedor não lê o nosso contrato.
 */
@Hidden
@RestController
class PagBankNotificationController {

  static final String PATH = "/webhooks/payments/pagbank";

  static final String NOTIFICATIONS_METER = "nexus.payments.notifications";

  private static final Logger LOG = LoggerFactory.getLogger(PagBankNotificationController.class);

  /** O que pode ser feito de uma requisição além do que o caso de uso responde. */
  private enum Dropped {
    /** Nada prova quem enviou. */
    REFUSED,
    /** Provada, e sem uma cobrança que se possa consultar. */
    UNRECOGNIZED,
    /** Sobre algo depois da venda, com ou sem prova. */
    POST_TRANSACTIONAL,
    /** Provada, e não foi possível gravar. */
    FAILED
  }

  private final PagBankAuthenticity authenticity;
  private final ReceivePaymentNotificationUseCase receiveNotification;
  private final MeterRegistry meters;

  /** Toda série existe desde o início, em zero, para que o primeiro evento não se perca. */
  PagBankNotificationController(
      PagBankAuthenticity authenticity,
      ReceivePaymentNotificationUseCase receiveNotification,
      MeterRegistry meters) {
    this.authenticity = Objects.requireNonNull(authenticity, "authenticity");
    this.receiveNotification = Objects.requireNonNull(receiveNotification, "receiveNotification");
    this.meters = Objects.requireNonNull(meters, "meters");
    Stream.of(NotificationOutcome.values(), Dropped.values())
        .flatMap(Stream::of)
        .forEach(this::notifications);
  }

  /**
   * Lê o corpo por conta própria em vez de pedi-lo ao framework: a prova é sobre os bytes como
   * vieram, e um formulário chegaria já desmontado. O tamanho é limitado antes daqui, para todo
   * tipo de corpo ({@code RequestBodyLimitFilter}).
   *
   * <p>A prova vem antes de qualquer decisão sobre a mensagem. A única coisa olhada antes dela é o
   * formato, e só para contar.
   */
  @PostMapping(PATH)
  ResponseEntity<Void> receive(HttpServletRequest request) throws IOException {
    byte[] body = request.getInputStream().readAllBytes();
    if (PagBankMessage.isPostTransactional(body)) {
      return receiveAfterTheSale(request, body);
    }
    if (!isProven(request, body)) {
      notifications(Dropped.REFUSED).increment();
      LOG.warn(
          "A payment notification was refused: nothing proves who sent it"
              + " (proof in use: {}, signature sent: {}, digest sent: {})",
          authenticity.mechanism(),
          !headers(request, PagBankAuthenticity.SIGNATURE_HEADER).isEmpty(),
          !headers(request, PagBankAuthenticity.DIGEST_HEADER).isEmpty());
      throw notProven();
    }
    Optional<PaymentNotification> notification = PagBankMessage.read(body);
    if (notification.isEmpty()) {
      notifications(Dropped.UNRECOGNIZED).increment();
      LOG.warn("A notification of the payment provider names no charge that can be asked about");
      return received();
    }
    report(notification.get(), store(notification.get()));
    return received();
  }

  /**
   * Conta e anuncia mesmo sem prova, porque o provedor não documenta nenhuma para este formato: uma
   * recusa muda esconderia de quem opera uma contestação com prazo para responder. O efeito é uma
   * linha no log, e ela diz se a origem foi provada.
   */
  private ResponseEntity<Void> receiveAfterTheSale(HttpServletRequest request, byte[] body) {
    boolean proven = isProven(request, body);
    notifications(Dropped.POST_TRANSACTIONAL).increment();
    LOG.info(
        "Something after a sale was announced (sender proven: {})."
            + " See it in the panel of the payment provider",
        proven);
    if (!proven) {
      throw notProven();
    }
    return received();
  }

  private static ResponseEntity<Void> received() {
    return ResponseEntity.noContent().build();
  }

  private boolean isProven(HttpServletRequest request, byte[] body) {
    return authenticity.proves(
        headers(request, PagBankAuthenticity.SIGNATURE_HEADER),
        headers(request, PagBankAuthenticity.DIGEST_HEADER),
        body);
  }

  private static InsufficientAuthenticationException notProven() {
    return new InsufficientAuthenticationException("The sender of the notification is not proven");
  }

  private static List<String> headers(HttpServletRequest request, String name) {
    return Collections.list(request.getHeaders(name));
  }

  private NotificationOutcome store(PaymentNotification notification) {
    try {
      return receiveNotification.execute(notification);
    } catch (RuntimeException failure) {
      notifications(Dropped.FAILED).increment();
      throw failure;
    }
  }

  /** A cobrança é um identificador do provedor, de alfabeto fechado, e não diz mais nada. */
  private void report(PaymentNotification notification, NotificationOutcome outcome) {
    notifications(outcome).increment();
    String charge = notification.charge().value();
    switch (outcome) {
      case RECORDED -> LOG.info("The payment provider announced something about charge {}", charge);
      case UNKNOWN_CHARGE ->
          LOG.warn("The payment provider announced charge {}, which no payment here has", charge);
      case TOO_MANY_CHARGES ->
          LOG.warn(
              "Charge {} was announced for a payment with too many charges waiting already",
              charge);
    }
  }

  private Counter notifications(Enum<?> result) {
    return Counter.builder(NOTIFICATIONS_METER)
        .description("Notifications received from the payment provider, by what became of them")
        .tag("result", result.name().toLowerCase(Locale.ROOT))
        .register(meters);
  }
}
