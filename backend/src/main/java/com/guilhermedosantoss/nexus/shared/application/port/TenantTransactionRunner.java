package com.guilhermedosantoss.nexus.shared.application.port;

import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import java.util.function.Supplier;

/**
 * Executa uma unidade de trabalho dentro de uma transação de banco vinculada a exatamente um
 * tenant.
 *
 * <p>Esta porta é a única fronteira de transação do código que depende de um tenant. Um caso de uso
 * autoriza a operação e depois chama esta porta; tudo o que o trabalho lê ou grava pelos
 * adaptadores de persistência acontece em uma transação, em uma conexão, na qual a Row-Level
 * Security só mostra as linhas de {@link TenantContext#tenantId()}.
 *
 * <p><strong>Garantias de toda implementação</strong>
 *
 * <ul>
 *   <li>O tenant é vinculado no banco antes de o trabalho executar e é local à transação: some no
 *       commit e no rollback, e uma conexão do pool nunca o leva para quem vier depois.
 *   <li>O trabalho é gravado quando retorna, e desfeito quando lança qualquer exceção.
 *   <li>Um contexto ausente falha antes de uma conexão ser tomada (falha fechado).
 *   <li>Uma falha prova que nada foi gravado, com uma única exceção: {@link
 *       TransactionOutcomeUnknownException}, em que a confirmação foi pedida e não se sabe se
 *       aconteceu (R-19).
 * </ul>
 *
 * <p><strong>Chamadas aninhadas.</strong> Uma chamada feita na mesma thread enquanto uma transação
 * de tenant está ativa participa dela quando cita o mesmo tenant. Nunca abre uma transação
 * independente. Uma chamada aninhada que cita outro tenant, que pede para gravar dentro de uma
 * transação de leitura ou que encontra uma transação que esta porta não abriu falha com {@link
 * TenantTransactionViolationException}, e a transação externa só pode então ser desfeita, mesmo que
 * quem chamou capture a exceção. O mesmo vale quando o trabalho aninhado lança: a transação inteira
 * está condenada, não há sucesso parcial.
 *
 * <p><strong>O que o trabalho não pode fazer.</strong> Não pode chamar sistemas externos (HTTP,
 * mensageria): um provedor lento manteria abertos uma conexão e os locks das linhas. Também não
 * pode entregar a transação a outra thread. Um trabalho assíncrono recebe o tenant na própria
 * mensagem e abre a própria transação por esta porta.
 *
 * <p>Esta porta não autoriza nada. Vincular um tenant faz o banco impor o isolamento a um trabalho
 * que já foi autorizado; não é uma verificação de permissão.
 */
public interface TenantTransactionRunner {

  /**
   * Executa um trabalho de leitura e escrita e devolve o resultado.
   *
   * @param context quem age em qual tenant; nunca tirado diretamente da entrada do cliente
   * @param work a unidade de trabalho; executa exatamente uma vez
   * @param <T> tipo do resultado
   * @return o que o trabalho devolver, inclusive {@code null}
   * @throws TenantTransactionViolationException se o contexto está ausente ou a chamada misturaria
   *     tenants, como descrito na documentação da classe
   * @throws TransactionOutcomeUnknownException se o trabalho terminou e o banco não confirmou a
   *     gravação; ela pode existir, e quem chama não pode repetir o trabalho nem dizer que nada
   *     mudou
   */
  <T> T execute(TenantContext context, Supplier<T> work);

  /**
   * Executa um trabalho que só lê, em uma transação que o próprio banco trata como de leitura: uma
   * escrita tentada pelo trabalho é recusada pelo banco, em vez de aceita em silêncio.
   *
   * <p>Participar de uma transação ativa de escrita do mesmo tenant é permitido, e não a torna de
   * leitura.
   *
   * @param context quem age em qual tenant; nunca tirado diretamente da entrada do cliente
   * @param work a unidade de trabalho; executa exatamente uma vez
   * @param <T> tipo do resultado
   * @return o que o trabalho devolver, inclusive {@code null}
   * @throws TenantTransactionViolationException se o contexto está ausente ou a chamada misturaria
   *     tenants, como descrito na documentação da classe
   */
  <T> T read(TenantContext context, Supplier<T> work);

  /**
   * Executa um trabalho de leitura e escrita que não produz resultado. Valem as regras de {@link
   * #execute}.
   *
   * @param context quem age em qual tenant; nunca tirado diretamente da entrada do cliente
   * @param work a unidade de trabalho; executa exatamente uma vez
   */
  default void run(TenantContext context, Runnable work) {
    execute(
        context,
        () -> {
          work.run();
          return null;
        });
  }
}
