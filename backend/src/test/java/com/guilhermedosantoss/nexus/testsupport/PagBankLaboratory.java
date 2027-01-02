package com.guilhermedosantoss.nexus.testsupport;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Um PagBank desta máquina: guarda os pedidos que recebe e responde por eles na forma documentada
 * da API de Pedidos, com os dados de quem pagou que a resposta verdadeira traz. É a documentação do
 * provedor escrita como código, e não o provedor: o que ele faz de verdade só o sandbox prova.
 */
public final class PagBankLaboratory implements AutoCloseable {

  /** Quem pagou, como o provedor o devolve: nada daqui pode ser achado depois. */
  public static final String PAYER_NAME = "Pagadora do Laboratório";

  /**
   * As pontas do cartão, que o provedor devolve em claro e que também não são de ninguém ver. Aqui
   * elas têm letras em volta: quatro números sozinhos seriam achados, por acaso, dentro de qualquer
   * identificador.
   */
  public static final String CARD_FIRST_DIGITS = "inicio411983";

  public static final String CARD_LAST_DIGITS = "fim7731";

  /** O código documentado de uma recusa do banco. */
  public static final String DECLINED_CODE = "10002";

  /** O que autoriza a página a autenticar um cartão: também não pode ser achado depois. */
  public static final String SESSION = "sessao-sintetica-do-laboratorio";

  /** O prazo da sessão, na forma em que só ela vem: milissegundos desde 1970. */
  public static final Instant SESSION_DEADLINE = Instant.parse("2099-01-02T15:00:00Z");

  private static final JsonMapper JSON = JsonMapper.builder().build();

  private final HttpServer server;
  private final String token;
  private final Map<String, Order> orders = new ConcurrentHashMap<>();
  private final List<String> bodies = new CopyOnWriteArrayList<>();
  private final List<String> questions = new CopyOnWriteArrayList<>();
  private volatile String nextCard = "PAID";
  private volatile String key = SyntheticCardKey.KEY.value();
  private final AtomicLong sessions = new AtomicLong();
  private volatile boolean authenticates = true;

  /** O pedido de um pagamento, com o estado da cobrança dele e o meio como o provedor o devolve. */
  private record Order(String id, String payment, String document, String method, String status) {

    Order now(String status) {
      return new Order(id, payment, document, method, status);
    }

    String code() {
      return "00020101021226850014br.gov.bcb.pix2563api-h.pagseguro.com/pix/v2/" + id;
    }

    long paid() {
      return status.equals("PAID") ? 4990 : 0;
    }
  }

  /**
   * @param token o da conta: uma chamada com outro é recusada, como lá
   */
  public PagBankLaboratory(String token) throws IOException {
    this.token = token;
    server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    server.setExecutor(
        Executors.newCachedThreadPool(work -> {
          Thread thread = new Thread(work, "pagbank-laboratory");
          thread.setDaemon(true);
          return thread;
        }));
    server.createContext("/orders", this::answer);
    server.createContext("/public-keys/card", this::answerWithTheKey);
    server.createContext("/checkout-sdk/sessions", this::answerWithASession);
    server.start();
  }

  public URI address() {
    return URI.create("http://127.0.0.1:" + server.getAddress().getPort());
  }

  /** Os corpos dos pedidos recebidos, como chegaram. */
  public List<String> requested() {
    return List.copyOf(bodies);
  }

  /** O código que quem comprou recebeu para pagar. */
  public String codeOf(String payment) {
    return orderOf(payment).code();
  }

  /** O identificador do pedido, que é a referência guardada com o pagamento. */
  public String referenceOf(String payment) {
    return orderOf(payment).id();
  }

  /** Quantas vezes perguntaram pela cobrança do pagamento. */
  public long questionsAbout(String payment) {
    String order = orderOf(payment).id();
    return questions.stream().filter(order::equals).count();
  }

  /** A cobrança do pagamento passa a este estado, com as palavras do provedor. */
  public void charge(String payment, String status) {
    orders.computeIfPresent(orderOf(payment).id(), (id, order) -> order.now(status));
  }

  /** O que o banco dirá das próximas compras por cartão, já na resposta da criação. */
  public void answerCardsWith(String status) {
    nextCard = status;
  }

  /** Se a conta tem a chave que cifra os cartões: numa conta nova, ninguém a criou ainda. */
  public void hasACardKey(boolean created) {
    key = created ? SyntheticCardKey.KEY.value() : null;
  }

  /** Se o provedor abre a autenticação de um cartão, ou a recusa como documenta. */
  public void authenticatesCards(boolean opens) {
    authenticates = opens;
  }

  /** Quantas vezes pediram para autenticar um cartão, com a resposta que for. */
  public long sessions() {
    return sessions.get();
  }

  /** O que o provedor manda para o endereço das notificações: o pedido como está agora. */
  public String notificationOf(String payment) {
    return text(orderOf(payment));
  }

  @Override
  public void close() {
    server.stop(0);
  }

  private Order orderOf(String payment) {
    return orders.values().stream()
        .filter(order -> order.payment().equals(payment))
        .findFirst()
        .orElseThrow(() -> new AssertionError("No order was asked for payment " + payment));
  }

  private void answer(HttpExchange exchange) throws IOException {
    try (exchange) {
      byte[] body = exchange.getRequestBody().readAllBytes();
      if (!("Bearer " + token).equals(exchange.getRequestHeaders().getFirst("Authorization"))) {
        respond(exchange, 401, "{\"message\": \"Unauthorized\"}");
      } else if (exchange.getRequestMethod().equals("POST")) {
        respond(exchange, 201, text(create(new String(body, StandardCharsets.UTF_8))));
      } else {
        Order order = orders.get(exchange.getRequestURI().getPath().replace("/orders/", ""));
        respond(exchange, order == null ? 404 : 200, order == null ? "{}" : text(order));
        if (order != null) {
          questions.add(order.id());
        }
      }
    }
  }

  private void answerWithTheKey(HttpExchange exchange) throws IOException {
    String created = key;
    try (exchange) {
      if (!("Bearer " + token).equals(exchange.getRequestHeaders().getFirst("Authorization"))) {
        respond(exchange, 401, "{}");
      } else if (created == null) {
        respond(exchange, 404, "{}");
      } else {
        respond(exchange, 200, "{\"public_key\": \"%s\"}".formatted(created));
      }
    }
  }

  private void answerWithASession(HttpExchange exchange) throws IOException {
    sessions.incrementAndGet();
    try (exchange) {
      if (!("Bearer " + token).equals(exchange.getRequestHeaders().getFirst("Authorization"))) {
        respond(exchange, 401, "{}");
      } else if (!authenticates || !exchange.getRequestMethod().equals("POST")) {
        respond(exchange, 400, "{}");
      } else {
        respond(
            exchange,
            200,
            "{\"session\": \"%s\", \"expires_at\": %d}"
                .formatted(SESSION, SESSION_DEADLINE.toEpochMilli()));
      }
    }
  }

  private Order create(String body) {
    bodies.add(body);
    JsonNode request = JSON.readTree(body);
    JsonNode method = request.at("/charges/0/payment_method");
    boolean pix = method.get("type").asString().equals("PIX");
    Order order =
        new Order(
            "ORDE_" + UUID.randomUUID().toString().toUpperCase(),
            request.get("reference_id").asString(),
            request.at("/customer/tax_id").asString(),
            pix ? pix(method) : card(method),
            pix ? "WAITING" : nextCard);
    orders.put(order.id(), order);
    return order;
  }

  private static String pix(JsonNode method) {
    return """
    {
      "type": "PIX",
      "pix": {
        "expiration_date": "%s",
        "holder": {"name": "%s", "tax_id": "***456789**"}
      }
    }
    """
        .formatted(Instant.parse(method.at("/pix/expiration_date").asString()), PAYER_NAME);
  }

  /** O cartão cifrado não volta; voltam o nome, a bandeira, as pontas do número e a validade. */
  private static String card(JsonNode method) {
    return """
    {
      "type": "%s"%s,
      "card": {
        "brand": "visa",
        "first_digits": "%s",
        "last_digits": "%s",
        "exp_month": "12",
        "exp_year": "2031",
        "holder": {"name": "%s"},
        "store": false
      }
    }
    """
        .formatted(
            method.get("type").asString(),
            method.has("installments") ? ", \"installments\": 1, \"capture\": true" : "",
            CARD_FIRST_DIGITS,
            CARD_LAST_DIGITS,
            method.at("/card/holder/name").asString());
  }

  private static String text(Order order) {
    return """
    {
      "id": "%1$s",
      "reference_id": "%2$s",
      "created_at": "2026-12-31T11:30:00.000-03:00",
      "customer": {"name": "%7$s", "tax_id": "%3$s"},
      "charges": [{
        "id": "CHAR_%1$s",
        "reference_id": "%2$s",
        "status": "%4$s",
        "amount": {
          "value": 4990,
          "currency": "BRL",
          "summary": {"total": 4990, "paid": %5$d, "refunded": 0}
        },
        "payment_response": {"code": "%8$s", "message": "texto livre do banco"},
        "payment_method": %6$s%9$s
      }]
    }
    """
        .formatted(
            order.id(),
            order.payment(),
            order.document(),
            order.status(),
            order.paid(),
            order.method(),
            PAYER_NAME,
            order.status().equals("DECLINED") ? DECLINED_CODE : "20000",
            order.method().contains("PIX")
                ? ", \"qr_code\": {\"text\": \"" + order.code() + "\"}"
                : "");
  }

  private static void respond(HttpExchange exchange, int status, String body) throws IOException {
    byte[] content = body.getBytes(StandardCharsets.UTF_8);
    exchange.getResponseHeaders().set("Content-Type", "application/json");
    exchange.sendResponseHeaders(status, content.length);
    exchange.getResponseBody().write(content);
  }
}
