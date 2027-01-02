package com.guilhermedosantoss.nexus.bootstrap.security;

import com.nimbusds.jose.KeySourceException;
import com.nimbusds.jose.RemoteKeySourceException;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.source.JWKSetCacheRefreshEvaluator;
import com.nimbusds.jose.jwk.source.JWKSetSource;
import com.nimbusds.jose.proc.SecurityContext;
import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Guarda as chaves de assinatura do provedor de identidade e decide quando ele pode ser consultado
 * de novo.
 *
 * <p>Por que existe ({@code SEC-06}): o identificador que escolhe a chave de verificação vem do
 * cabeçalho do token, que qualquer um pode escrever. A fonte padrão do framework buscava o conjunto
 * de chaves de novo a cada identificador desconhecido, com limite HTTP de 30 segundos. Assim, um
 * cliente anônimo podia fazer a aplicação chamar o provedor uma vez por requisição e, com um
 * provedor lento, prender uma thread por token forjado. Esta fonte mantém estas invariantes:
 *
 * <ul>
 *   <li><b>No máximo uma tentativa por {@code minimumRefreshInterval}</b>, seja o que for que a
 *       provoque: chaves velhas demais, um identificador desconhecido ou uma falha anterior. Entre
 *       tentativas, responde-se com as chaves já guardadas; um token cuja chave não está entre elas
 *       é recusado como inválido (401).
 *   <li><b>No máximo uma tentativa por vez.</b> Quem tem chaves utilizáveis nunca espera a
 *       tentativa de outro. Quem não tem nada utilizável espera no máximo a duração prevista de uma
 *       tentativa.
 *   <li><b>Confiança limitada em chaves antigas.</b> Chaves mais velhas do que {@code timeToLive}
 *       são renovadas antes do uso; se a renovação falhar, continuam utilizáveis até {@code
 *       maximumStaleness}, para uma queda do provedor não barrar na hora tokens válidos. Passada
 *       essa idade, a fonte comunica o provedor como indisponível (503), em vez de aceitar chaves
 *       que ele pode ter retirado.
 * </ul>
 *
 * <p>A ordem das conferências importa: o caminho barato (chaves recentes que atendem quem chama)
 * roda sem a trava, que só é tomada para decidir uma tentativa e fazê-la. A decisão é repetida sob
 * a trava, porque outro pode ter renovado as chaves nesse meio-tempo.
 *
 * <p>Em erro: uma tentativa que falha é comunicada por {@link RemoteKeySourceException}, que o
 * decodificador transforma em "provedor indisponível". As mensagens descrevem só o tipo da falha;
 * texto escrito pelo provedor nunca chega a elas (ver {@link HttpKeySetFetcher}).
 *
 * <p>O horário vem de quem chama ({@code currentTime}, em milissegundos desde a época Unix), o que
 * torna toda regra testável sem espera.
 */
final class BoundedKeySetSource implements JWKSetSource<SecurityContext> {

  private static final Logger LOGGER = LoggerFactory.getLogger(BoundedKeySetSource.class);

  /** Uma tentativa de obter do provedor o conjunto de chaves. */
  @FunctionalInterface
  interface KeySetFetcher {
    /**
     * Busca e interpreta o conjunto de chaves.
     *
     * @throws RemoteKeySourceException se o provedor não pôde ser alcançado, não respondeu a tempo,
     *     respondeu um erro ou devolveu algo que não é um conjunto de chaves. A mensagem não pode
     *     conter texto recebido do provedor
     */
    JWKSet fetch() throws RemoteKeySourceException;
  }

  private record Snapshot(JWKSet keys, long fetchedAt) {}

  private final KeySetFetcher fetcher;
  private final long timeToLive;
  private final long minimumRefreshInterval;
  private final long maximumStaleness;
  private final long attemptBudget;
  private final ReentrantLock attempt = new ReentrantLock();

  /** O último conjunto de chaves obtido; {@code null} até a primeira tentativa que der certo. */
  private volatile Snapshot held;

  /**
   * O horário mais cedo da próxima tentativa. Só é lido e escrito por quem detém {@link #attempt}.
   */
  private long nextAttemptAllowedAt = Long.MIN_VALUE;

  BoundedKeySetSource(KeySetFetcher fetcher, IdentityProviderKeySettings settings) {
    this.fetcher = Objects.requireNonNull(fetcher, "fetcher");
    this.timeToLive = settings.timeToLive().toMillis();
    this.minimumRefreshInterval = settings.minimumRefreshInterval().toMillis();
    this.maximumStaleness = settings.maximumStaleness().toMillis();
    this.attemptBudget = settings.attemptBudget().plus(Duration.ofSeconds(1)).toMillis();
  }

  @Override
  public JWKSet getJWKSet(
      JWKSetCacheRefreshEvaluator refreshEvaluator, long currentTime, SecurityContext context)
      throws KeySourceException {
    Snapshot seen = held;
    if (satisfies(seen, refreshEvaluator, currentTime)) {
      return seen.keys();
    }
    // Uma renovação é desejada: ainda não há chaves, elas passaram do prazo ou falta nelas um
    // identificador.
    if (usable(seen, currentTime)) {
      if (!attempt.tryLock()) {
        // Outro já está falando com o provedor; responde com o que há, em vez de entrar na fila.
        return seen.keys();
      }
    } else if (!lockWithinBudget()) {
      throw unavailable("timed out waiting for another key set attempt to finish");
    }
    try {
      return decideUnderLock(refreshEvaluator, currentTime);
    } finally {
      attempt.unlock();
    }
  }

  private JWKSet decideUnderLock(JWKSetCacheRefreshEvaluator refreshEvaluator, long currentTime)
      throws KeySourceException {
    Snapshot latest = held;
    if (satisfies(latest, refreshEvaluator, currentTime)) {
      // Renovadas por outro enquanto este esperava a trava.
      return latest.keys();
    }
    if (currentTime < nextAttemptAllowedAt) {
      // Dentro do intervalo mínimo: nunca procura o provedor, seja o que for que tenha sido pedido.
      if (usable(latest, currentTime)) {
        return latest.keys();
      }
      throw unavailable("the previous attempt failed less than the minimum refresh interval ago");
    }
    // É escrito antes da tentativa, para uma falha também contar no intervalo.
    nextAttemptAllowedAt = currentTime + minimumRefreshInterval;
    try {
      JWKSet fetched = fetcher.fetch();
      held = new Snapshot(fetched, currentTime);
      return fetched;
    } catch (RemoteKeySourceException failure) {
      if (usable(latest, currentTime)) {
        LOGGER.warn(
            "Identity provider key set refresh failed; keeping keys fetched {} s ago: {}",
            TimeUnit.MILLISECONDS.toSeconds(currentTime - latest.fetchedAt()),
            failure.getMessage());
        return latest.keys();
      }
      throw failure;
    }
  }

  private boolean satisfies(
      Snapshot snapshot, JWKSetCacheRefreshEvaluator refreshEvaluator, long currentTime) {
    return snapshot != null
        && currentTime - snapshot.fetchedAt() < timeToLive
        && !refreshEvaluator.requiresRefresh(snapshot.keys());
  }

  private boolean usable(Snapshot snapshot, long currentTime) {
    return snapshot != null && currentTime - snapshot.fetchedAt() < maximumStaleness;
  }

  private boolean lockWithinBudget() {
    try {
      return attempt.tryLock(attemptBudget, TimeUnit.MILLISECONDS);
    } catch (InterruptedException interrupted) {
      Thread.currentThread().interrupt();
      return false;
    }
  }

  private static RemoteKeySourceException unavailable(String reason) {
    return new RemoteKeySourceException("Identity provider key set unavailable: " + reason, null);
  }

  /** Nada a liberar: o buscador abre e fecha uma conexão por tentativa. */
  @Override
  public void close() {}
}
