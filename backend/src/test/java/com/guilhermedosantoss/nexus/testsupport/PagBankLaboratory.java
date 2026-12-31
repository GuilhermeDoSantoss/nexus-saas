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

  private static final JsonMapper JSON = JsonMapper.builder().build();

  private final HttpServer server;
  private final String token;
  private final Map<String, Order> orders = new ConcurrentHashMap<>();
  private final List<String> bodies = new CopyOnWriteArrayList<>();
  private final List<String> questions = new CopyOnWriteArrayList<>();

  /** O pedido de um pagamento, com o estado da cobrança dele. */
  private record Order(
      String id, String payment, String document, String deadline, String code, String status) {

    Order now(String status) {
      return new Order(id, payment, document, deadline, code, status);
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

  private Order create(String body) {
    bodies.add(body);
    JsonNode request = JSON.readTree(body);
    JsonNode method = request.at("/charges/0/payment_method");
    String unique = UUID.randomUUID().toString().toUpperCase();
    Order order =
        new Order(
            "ORDE_" + unique,
            request.get("reference_id").asString(),
            request.at("/customer/tax_id").asString(),
            Instant.parse(method.at("/pix/expiration_date").asString()).toString(),
            "00020101021226850014br.gov.bcb.pix2563api-h.pagseguro.com/pix/v2/" + unique,
            "WAITING");
    orders.put(order.id(), order);
    return order;
  }

  private static String text(Order order) {
    return """
    {
      "id": "%1$s",
      "reference_id": "%2$s",
      "created_at": "2026-12-31T11:30:00.000-03:00",
      "customer": {"name": "%8$s", "tax_id": "%3$s"},
      "charges": [{
        "id": "CHAR_%1$s",
        "reference_id": "%2$s",
        "status": "%4$s",
        "amount": {
          "value": 4990,
          "currency": "BRL",
          "summary": {"total": 4990, "paid": %5$d, "refunded": 0}
        },
        "payment_method": {
          "type": "PIX",
          "pix": {
            "expiration_date": "%6$s",
            "holder": {"name": "%8$s", "tax_id": "***456789**"}
          }
        },
        "qr_code": {"id": "QRCO_%1$s", "text": "%7$s"}
      }]
    }
    """
        .formatted(
            order.id(),
            order.payment(),
            order.document(),
            order.status(),
            order.paid(),
            order.deadline(),
            order.code(),
            PAYER_NAME);
  }

  private static void respond(HttpExchange exchange, int status, String body) throws IOException {
    byte[] content = body.getBytes(StandardCharsets.UTF_8);
    exchange.getResponseHeaders().set("Content-Type", "application/json");
    exchange.sendResponseHeaders(status, content.length);
    exchange.getResponseBody().write(content);
  }
}
