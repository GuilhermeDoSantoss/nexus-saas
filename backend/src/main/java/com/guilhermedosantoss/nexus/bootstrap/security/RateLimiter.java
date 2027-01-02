package com.guilhermedosantoss.nexus.bootstrap.security;

import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;

/**
 * Um limite de frequência nomeado, aplicado separadamente a cada chave (o endereço de um cliente,
 * uma pessoa, um service principal), com uma quantidade limitada de chaves em memória (SEC-02,
 * ADR-019).
 *
 * <p>Limite de memória: no máximo {@code maxKeys} baldes são guardados. Quando o mapa está cheio,
 * os baldes que se encheram por completo são descartados (um balde cheio é indistinguível de um
 * ausente, ver {@link TokenBucket#isFull}). Essa varredura roda no máximo uma vez por segundo,
 * então uma enxurrada de chaves novas não consegue transformá-la num custo de CPU por requisição.
 * Se o mapa continuar cheio depois dela (muitos clientes distintos, todos esgotados ao mesmo tempo,
 * o que só um ataque distribuído produz), uma chave nova é recusada, em vez de se remover alguém
 * que está sendo limitado: removê-lo lhe daria um balde cheio. As chaves que já existem seguem
 * funcionando normalmente nesse estado.
 *
 * <p>Os contadores vivem só nesta instância. Isso é correto para a instância única da implantação
 * do P0; com várias, cada uma limita por conta própria, e um armazenamento comum é a evolução
 * documentada (ADR-019).
 *
 * <p>Uma corrida é deixada de propósito: uma requisição que leu um balde logo antes de a varredura
 * descartá-lo gasta uma ficha do balde descartado, então a próxima do mesmo cliente começa de um
 * cheio. O balde estava cheio quando foi descartado, e por isso o efeito é no máximo uma requisição
 * a mais, num entrelaçamento raro; torná-lo exato exigiria uma trava em toda requisição.
 */
final class RateLimiter {

  private static final long SWEEP_INTERVAL_NANOS = Duration.ofSeconds(1).toNanos();

  private final String name;
  private final RateLimit limit;
  private final int maxKeys;
  private final LongSupplier nanoClock;
  private final ConcurrentHashMap<String, TokenBucket> buckets = new ConcurrentHashMap<>();
  private final AtomicLong lastSweep;

  /**
   * Cria o limitador.
   *
   * @param name nome estável, usado nos logs e na documentação, nunca uma chave
   * @param limit limite aplicado a cada chave
   * @param maxKeys máximo de chaves em memória ao mesmo tempo
   * @param nanoClock horário atual em nanossegundos
   */
  RateLimiter(String name, RateLimit limit, int maxKeys, LongSupplier nanoClock) {
    this.name = Objects.requireNonNull(name, "name");
    this.limit = Objects.requireNonNull(limit, "limit");
    if (maxKeys < 1) {
      throw new IllegalArgumentException("maxKeys must be at least 1");
    }
    this.maxKeys = maxKeys;
    this.nanoClock = Objects.requireNonNull(nanoClock, "nanoClock");
    this.lastSweep = new AtomicLong(nanoClock.getAsLong() - SWEEP_INTERVAL_NANOS);
  }

  /**
   * Aceita ou recusa uma requisição de {@code key}.
   *
   * @return {@link Duration#ZERO} quando é aceita; nos demais casos, quanto quem chama deve esperar
   */
  Duration acquire(String key) {
    long now = nanoClock.getAsLong();
    TokenBucket bucket = buckets.get(key);
    if (bucket == null) {
      if (buckets.size() >= maxKeys) {
        sweep(now);
        if (buckets.size() >= maxKeys) {
          return timeForOneToken();
        }
      }
      bucket = buckets.computeIfAbsent(key, unused -> new TokenBucket(limit, now));
    }
    long wait = bucket.tryConsume(now);
    return wait == 0L ? Duration.ZERO : Duration.ofNanos(wait);
  }

  String name() {
    return name;
  }

  /** Quantidade de chaves guardadas agora; serve aos testes do limite de memória. */
  int trackedKeys() {
    return buckets.size();
  }

  // Uma thread ganha o direito de varrer a cada intervalo; as outras seguem sem esperar.
  private void sweep(long now) {
    long previous = lastSweep.get();
    if (now - previous < SWEEP_INTERVAL_NANOS || !lastSweep.compareAndSet(previous, now)) {
      return;
    }
    buckets.values().removeIf(bucket -> bucket.isFull(now));
  }

  // O que se manda uma chave nova recusada esperar: o tempo que uma ficha leva para se formar.
  private Duration timeForOneToken() {
    return Duration.ofNanos(Math.max(1L, (long) Math.ceil(1 / limit.tokensPerNanosecond())));
  }
}
