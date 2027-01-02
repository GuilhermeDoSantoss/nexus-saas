package com.guilhermedosantoss.nexus.payments.adapter.outbound.provider;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.ConnectException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodySubscriber;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Flow;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.regex.Pattern;

/**
 * Uma chamada à API do PagBank, com tempo e tamanho limitados ({@code PAY-07}).
 *
 * <p><b>A pergunta que esta classe responde</b> não é só o que o provedor disse, mas se o pedido
 * pode ter chegado a ele. Uma conexão que não se abriu prova que não chegou ({@link NeverSent}).
 * Qualquer outra falha, inclusive o tempo esgotado, deixa a dúvida ({@link Lost}), porque o
 * provedor pode ter feito o que foi pedido e a resposta ter se perdido.
 *
 * <p><b>Uma chamada é uma tentativa.</b> O {@link HttpClient} do Java não repete um {@code POST}, e
 * por isso foi escolhido: o {@code HttpURLConnection}, usado no login, repete sozinho um que
 * falhou, o que aqui poderia ser outra cobrança. Ele também não segue redirecionamentos, para o
 * token nunca ir a um endereço que ninguém configurou.
 *
 * <p>Nada do que é enviado ou recebido vai para o log nem para a mensagem de um erro. Por isso o
 * token é conferido antes da primeira chamada: o JDK cita inteiro um cabeçalho que ele recusa.
 */
final class PagBankHttp {

  /** Como uma chamada terminou, vista daqui. */
  sealed interface Answer {}

  /** O provedor respondeu, seja o que for. */
  record Received(int status, byte[] body) implements Answer {

    /** Sem o corpo, que traz os dados de quem paga e o código que paga um Pix. */
    @Override
    public String toString() {
      return "Received[status=%d, body=%d bytes]".formatted(status, body.length);
    }
  }

  /** É certo que o provedor não recebeu o pedido. */
  record NeverSent() implements Answer {}

  /** O pedido pode ter chegado, e a resposta não veio inteira. */
  record Lost() implements Answer {}

  /** Um pedido inteiro, com todos os campos documentados, não passa de poucos KB. */
  static final int LARGEST_BODY = 256 * 1024;

  private static final String JSON = "application/json";

  /** O que cabe num cabeçalho sem ser espaço nem controle; um token não tem mais do que isso. */
  private static final Pattern VISIBLE = Pattern.compile("[\\x21-\\x7E]+");

  private final HttpClient client;
  private final URI baseUrl;
  private final String token;
  private final Duration patience;

  /**
   * @param client com o tempo de conexão já definido, menor do que {@code patience}
   * @param baseUrl onde a API responde, sem barra no fim
   * @param token o token da conta; um segredo
   * @param patience quanto uma chamada pode durar ao todo, do início da conexão ao último byte
   * @throws IllegalArgumentException se o token tem um caractere que não se vê, como o que vem
   *     junto ao copiar de um documento; a mensagem não o cita
   */
  PagBankHttp(HttpClient client, URI baseUrl, String token, Duration patience) {
    this.client = Objects.requireNonNull(client, "client");
    this.baseUrl = Objects.requireNonNull(baseUrl, "baseUrl");
    if (!VISIBLE.matcher(token).matches()) {
      throw new IllegalArgumentException(
          "The token of the account at the provider is empty or has a character that cannot be sent");
    }
    this.token = token;
    this.patience = Objects.requireNonNull(patience, "patience");
  }

  Answer post(String path, String idempotencyKey, byte[] body) {
    return call(
        request(path)
            .header("Content-Type", JSON)
            .header("x-idempotency-key", idempotencyKey)
            .POST(BodyPublishers.ofByteArray(body))
            .build());
  }

  /** Um pedido sem corpo e sem chave: repeti-lo só cria outra coisa que também expira. */
  Answer post(String path) {
    return call(request(path).header("Content-Type", JSON).POST(BodyPublishers.noBody()).build());
  }

  Answer get(String path) {
    return call(request(path).GET().build());
  }

  private HttpRequest.Builder request(String path) {
    return HttpRequest.newBuilder(URI.create(baseUrl + path))
        .header("Authorization", "Bearer " + token)
        .header("Accept", JSON);
  }

  /**
   * O limite de tempo do próprio cliente vale só até os cabeçalhos da resposta: um provedor que
   * mandasse um byte por minuto prenderia a requisição. Por isso quem conta o tempo é quem espera.
   */
  private Answer call(HttpRequest request) {
    CompletableFuture<HttpResponse<byte[]>> pending =
        client.sendAsync(request, head -> new BoundedBody(LARGEST_BODY));
    try {
      HttpResponse<byte[]> response = pending.get(patience.toMillis(), TimeUnit.MILLISECONDS);
      return new Received(response.statusCode(), response.body());
    } catch (TimeoutException tooLong) {
      pending.cancel(true);
      return new Lost();
    } catch (InterruptedException stopping) {
      pending.cancel(true);
      Thread.currentThread().interrupt();
      return new Lost();
    } catch (ExecutionException failed) {
      return failure(failed.getCause());
    }
  }

  /**
   * Uma conexão segura recusada fica entre as dúvidas de propósito: no TLS 1.3 o servidor pode
   * recusá-la depois de já ter recebido o pedido, com o mesmo erro de quem nunca o recebeu.
   */
  private static Answer failure(Throwable cause) {
    if (cause instanceof ConnectException || cause instanceof HttpConnectTimeoutException) {
      return new NeverSent();
    }
    if (cause instanceof IOException) {
      return new Lost();
    }
    throw new IllegalStateException("The call to the payment provider broke here", cause);
  }

  /** Junta o corpo até um limite; o que passa dele é tratado como uma resposta que se perdeu. */
  private static final class BoundedBody implements BodySubscriber<byte[]> {

    private final int limit;
    private final ByteArrayOutputStream received = new ByteArrayOutputStream();
    private final CompletableFuture<byte[]> body = new CompletableFuture<>();
    private Flow.Subscription subscription;

    BoundedBody(int limit) {
      this.limit = limit;
    }

    @Override
    public CompletionStage<byte[]> getBody() {
      return body;
    }

    @Override
    public void onSubscribe(Flow.Subscription newSubscription) {
      subscription = newSubscription;
      subscription.request(Long.MAX_VALUE);
    }

    @Override
    public void onNext(List<ByteBuffer> buffers) {
      for (ByteBuffer buffer : buffers) {
        if (received.size() + buffer.remaining() > limit) {
          subscription.cancel();
          body.completeExceptionally(new IOException("The answer is larger than it could be"));
          return;
        }
        byte[] chunk = new byte[buffer.remaining()];
        buffer.get(chunk);
        received.writeBytes(chunk);
      }
    }

    @Override
    public void onError(Throwable failure) {
      body.completeExceptionally(failure);
    }

    @Override
    public void onComplete() {
      body.complete(received.toByteArray());
    }
  }
}
