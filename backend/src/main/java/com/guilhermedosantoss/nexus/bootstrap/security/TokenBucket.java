package com.guilhermedosantoss.nexus.bootstrap.security;

import java.util.concurrent.atomic.AtomicReference;

/**
 * O balde de fichas de uma chave de limite de frequência (SEC-02, ADR-019): guarda até {@code
 * burst} fichas, ganha fichas continuamente no ritmo sustentado e gasta uma por requisição.
 *
 * <p>Por que um balde de fichas: ele permite as rajadas curtas que um navegador produz quando uma
 * página carrega (várias requisições de uma vez) e ainda limita o ritmo sustentado, e todo o estado
 * dele são dois números, então um balde por cliente sai barato. Uma janela fixa permitiria o dobro
 * do limite na virada de uma janela para outra; um registro deslizante guardaria um horário por
 * requisição.
 *
 * <p>Concorrência: o estado é um único valor imutável, trocado por comparação e troca
 * (compare-and-set), então requisições simultâneas do mesmo cliente nunca gastam a mesma ficha duas
 * vezes nem se bloqueiam; quem perde a corrida apenas tenta de novo com o estado atual. Nenhuma
 * trava é mantida, e nada aqui toca o banco: isto é um controle de admissão na frente da aplicação,
 * não um mecanismo de consistência (quota e autorização ficam no PostgreSQL).
 *
 * <p>O horário vem de quem chama, em nanossegundos, em qualquer escala, monotônica ou de relógio.
 * Um horário anterior ao último visto (um relógio atrasado, ou uma thread que o leu antes de outra
 * gravar) não acrescenta fichas e nunca move para trás o instante guardado, então não consegue
 * criar fichas nem fazer uma requisição posterior encher duas vezes pelo mesmo intervalo.
 */
final class TokenBucket {

  private final double burst;
  private final double tokensPerNanosecond;
  private final AtomicReference<State> state;

  /**
   * Cria um balde cheio.
   *
   * @param limit capacidade e ritmo sustentado
   * @param now horário atual em nanossegundos
   */
  TokenBucket(RateLimit limit, long now) {
    this.burst = limit.burst();
    this.tokensPerNanosecond = limit.tokensPerNanosecond();
    this.state = new AtomicReference<>(new State(burst, now));
  }

  /**
   * Gasta uma ficha, se houver.
   *
   * @param now horário atual em nanossegundos
   * @return zero quando a requisição é aceita; nos demais casos, quantos nanossegundos faltam para
   *     haver uma ficha (no mínimo um), sem gastar nada
   */
  long tryConsume(long now) {
    while (true) {
      State current = state.get();
      double available = availableAt(current, now);
      if (available < 1) {
        return Math.max(1L, (long) Math.ceil((1 - available) / tokensPerNanosecond));
      }
      State next = new State(available - 1, Math.max(now, current.refilledAt()));
      if (state.compareAndSet(current, next)) {
        return 0L;
      }
    }
  }

  /**
   * Se o balde se encheu por completo. Um balde cheio se comporta exatamente como um que ainda não
   * existe, então descartá-lo não perde nada: é isso que permite a {@link RateLimiter} limitar a
   * própria memória sem nunca dar a um cliente fichas que ele não teria.
   */
  boolean isFull(long now) {
    return availableAt(state.get(), now) >= burst;
  }

  private double availableAt(State current, long now) {
    long elapsed = Math.max(0L, now - current.refilledAt());
    return Math.min(burst, current.tokens() + elapsed * tokensPerNanosecond);
  }

  /** Fichas que restavam no instante do último enchimento. */
  private record State(double tokens, long refilledAt) {}
}
