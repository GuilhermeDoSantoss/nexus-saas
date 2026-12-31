package com.guilhermedosantoss.nexus.shared.adapter.outbound.persistence;

import com.guilhermedosantoss.nexus.shared.application.dto.IntegrationAccess;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.IntegrationTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionGuard;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionViolationException;
import com.guilhermedosantoss.nexus.shared.application.port.TransactionOutcomeUnknownException;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import javax.sql.DataSource;
import org.postgresql.core.BaseConnection;
import org.postgresql.core.TransactionState;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.UnexpectedRollbackException;
import org.springframework.transaction.support.ResourceTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Abre transações do PostgreSQL vinculadas a um tenant e mantém dentro delas o código que depende
 * dele.
 *
 * <p><strong>Como o tenant chega ao banco.</strong> As políticas de Row-Level Security comparam
 * cada linha com a configuração {@code app.tenant_id} da sessão do banco. Esta classe a define com
 * {@code set_config(name, value, true)}; o terceiro argumento torna o valor local à transação, e o
 * PostgreSQL o descarta no commit e no rollback. Nada precisa ser limpo quando a conexão volta ao
 * pool, e nenhum caminho de falha deixa um tenant para trás em uma conexão reaproveitada.
 *
 * <p><strong>Ordem que não pode mudar.</strong> A transação começa primeiro, o tenant é vinculado
 * no primeiro comando dela, e só então o trabalho executa. Um comando enviado antes do vínculo
 * executaria sem tenant. Como o vínculo e o trabalho usam o mesmo {@link DataSource} dentro de uma
 * transação gerenciada pelo Spring, os dois usam a mesma conexão física.
 *
 * <p><strong>O vínculo em memória é uma proteção, não a autoridade.</strong> O tenant da transação
 * ativa também é registrado no {@link TransactionSynchronizationManager}, o mesmo registro por
 * thread em que o Spring guarda a conexão da transação. Com ele, chamadas aninhadas e repositórios
 * falham cedo, sem uma ida ao banco. Ele nunca decide o que uma consulta pode ver: quem decide é a
 * configuração do banco. Se os dois divergissem, as consultas seriam filtradas pelo valor do banco
 * e, como os repositórios também passam o tenant explicitamente nos comandos, a divergência traria
 * nenhuma linha, e não linhas de outro tenant.
 *
 * <p><strong>Chamadas aninhadas.</strong> Uma chamada que encontra uma transação ativa nunca abre
 * outra. Ela participa quando o tenant é o mesmo, e falha quando não é. Qualquer falha de uma
 * chamada aninhada condena a transação inteira: se o trabalho externo engolir a exceção, o commit é
 * recusado com a {@code UnexpectedRollbackException} do Spring, em vez de gravar em silêncio metade
 * de uma unidade de trabalho. Transações internas independentes não são oferecidas de propósito.
 * Elas precisariam de uma segunda conexão enquanto a primeira espera, o que esgota um pool pequeno
 * sob carga, e deixariam a auditoria ou os contadores de quota serem gravados separados da mudança
 * que descrevem.
 *
 * <p><strong>Retornar normalmente significa gravado.</strong> O PostgreSQL aborta a transação assim
 * que um comando falha, e responde ao {@code COMMIT} seguinte com um rollback que o driver JDBC não
 * relata. Um trabalho que engolisse a falha de um comando retornaria normalmente sem que nada fosse
 * gravado. Antes de confirmar, esta classe pergunta ao driver o estado da transação (consulta
 * local, sem ida ao banco) e falha com {@code UnexpectedRollbackException} quando o banco já a
 * abortou.
 *
 * <p><strong>Falhar significa não gravado, com uma exceção que tem nome (R-19).</strong> Toda falha
 * que sai daqui prova que nada foi gravado, menos a {@link TransactionOutcomeUnknownException}: o
 * {@code COMMIT} foi pedido e a resposta não chegou, então a gravação pode existir. Sem essa
 * distinção, perder a conexão antes e depois do {@code COMMIT} daria a mesma resposta, e ela
 * mentiria em um dos casos.
 *
 * <p><strong>Confinamento à thread.</strong> A transação e o vínculo pertencem à thread que chamou.
 * Um trabalho iniciado em outra thread não vê nenhum dos dois, e precisa abrir a própria transação,
 * com o tenant que veio na sua própria mensagem.
 *
 * <p><strong>Integrações.</strong> A mesma classe implementa {@link IntegrationTransactionRunner}:
 * uma requisição de integração tem uma organização e nenhuma pessoa, e só recebe transações de
 * leitura. Mantê-la aqui deixa um único lugar da aplicação que vincula uma organização a uma
 * conexão.
 *
 * <p>Esta classe nunca autoriza. Ela confia que o {@link TenantContext} foi produzido pelo
 * resolvedor de acesso ao tenant, e o {@link IntegrationAccess} pelo resolvedor de acesso de
 * integração; uma regra de arquitetura restringe quem pode construir um contexto.
 */
@Component
final class JdbcTenantTransactionRunner
    implements TenantTransactionRunner, TenantTransactionGuard, IntegrationTransactionRunner {

  /**
   * Vincula o tenant à transação corrente. O valor é sempre um parâmetro: este é o comando mais
   * sensível da aplicação e nunca pode ser montado por concatenação. O argumento {@code true} é o
   * que confina o valor à transação; com {@code false} ele sobreviveria ao commit e viajaria com a
   * conexão do pool até a próxima requisição.
   */
  private static final String BIND_TENANT_SQL = "select set_config('app.tenant_id', ?, true)";

  private final DataSource dataSource;
  private final JdbcClient jdbc;
  private final TransactionTemplate readWrite;
  private final TransactionTemplate readOnly;

  /**
   * Participa da transação que já está ativa, e falha quando não há nenhuma. Uma falha dentro dela
   * condena a transação externa, e é assim que a falha de uma chamada aninhada condena a unidade de
   * trabalho inteira.
   */
  private final TransactionTemplate participation;

  /**
   * Chave do vínculo em memória; uma por executor, para dois executores nunca lerem o estado um do
   * outro.
   */
  private final Object bindingKey = new Object();

  /**
   * Cria o executor sobre o pool de conexões da aplicação.
   *
   * <p>O cliente de comandos é criado aqui, a partir do mesmo {@link DataSource} que o gerenciador
   * de transações controla. Aceitar um cliente qualquer permitiria uma configuração em que o tenant
   * é vinculado em uma conexão e o trabalho executa em outra; por isso a divergência é recusada na
   * subida, em vez de ser descoberta em produção como linhas que não aparecem.
   *
   * @param transactionManager gerenciador de transações do {@code DataSource} da aplicação
   * @param dataSource pool de conexões da aplicação, conectado com a role de menor privilégio
   * @throws IllegalStateException se o gerenciador de transações não controla {@code dataSource}
   */
  JdbcTenantTransactionRunner(
      PlatformTransactionManager transactionManager, DataSource dataSource) {
    Objects.requireNonNull(transactionManager, "transactionManager");
    Objects.requireNonNull(dataSource, "dataSource");
    if (!(transactionManager instanceof ResourceTransactionManager resourceManager)
        || resourceManager.getResourceFactory() != dataSource) {
      throw new IllegalStateException(
          "The tenant transaction runner needs the transaction manager of its own DataSource");
    }
    this.dataSource = dataSource;
    this.jdbc = JdbcClient.create(dataSource);
    this.readWrite = new TransactionTemplate(transactionManager);
    this.readOnly = new TransactionTemplate(transactionManager);
    this.readOnly.setReadOnly(true);
    this.participation = new TransactionTemplate(transactionManager);
    this.participation.setPropagationBehavior(TransactionDefinition.PROPAGATION_MANDATORY);
  }

  @Override
  public <T> T execute(TenantContext context, Supplier<T> work) {
    return inTransaction(context, false, work);
  }

  @Override
  public <T> T read(TenantContext context, Supplier<T> work) {
    return inTransaction(context, true, work);
  }

  /** Só leitura por construção: não existe um equivalente de escrita para integrações. */
  @Override
  public <T> T read(IntegrationAccess access, Supplier<T> work) {
    Objects.requireNonNull(work, "work");
    if (access == null) {
      throw violation("An integration transaction was requested without an integration access");
    }
    return inTransaction(access.tenantId(), true, work);
  }

  @Override
  public void requireActive(TenantId tenantId) {
    Objects.requireNonNull(tenantId, "tenantId");
    Binding active = activeBinding();
    if (active == null) {
      throw violation("Tenant-scoped persistence was called outside a tenant transaction");
    }
    if (!active.tenantId().equals(tenantId)) {
      throw violation(
          "Persistence for tenant %s was called inside the transaction of tenant %s"
              .formatted(tenantId, active.tenantId()));
    }
  }

  private <T> T inTransaction(TenantContext context, boolean readOnlyWork, Supplier<T> work) {
    Objects.requireNonNull(work, "work");
    if (context == null) {
      // Falha fechado antes de tomar uma conexão: não existe "tenant padrão" a que recorrer.
      throw violation("A tenant transaction was requested without a tenant context");
    }
    return inTransaction(context.tenantId(), readOnlyWork, work);
  }

  private <T> T inTransaction(TenantId tenantId, boolean readOnlyWork, Supplier<T> work) {
    if (TransactionSynchronizationManager.isActualTransactionActive()) {
      return join(tenantId, readOnlyWork, work);
    }
    return open(tenantId, readOnlyWork, work);
  }

  /**
   * Abre a transação e diz, quando ela não termina bem, o que se sabe do que foi gravado (R-19).
   *
   * <p>O que separa os casos é um ponto só: se o {@code COMMIT} chegou a ser pedido. Ele é marcado
   * aqui dentro, e não deduzido da exceção, porque depois de perder a conexão o Spring entrega a
   * falha do rollback, que é a mesma nos dois casos.
   */
  private <T> T open(TenantId tenantId, boolean readOnlyWork, Supplier<T> work) {
    TransactionTemplate transaction = readOnlyWork ? readOnly : readWrite;
    AtomicReference<RuntimeException> interruption = new AtomicReference<>();
    AtomicBoolean commitRequested = new AtomicBoolean();
    try {
      return transaction.execute(status -> {
        try {
          T result = runBound(tenantId, readOnlyWork, work);
          // Uma chamada aninhada que falhou já condenou a transação: o Spring vai desfazê-la, e o
          // COMMIT nunca será enviado.
          commitRequested.set(!status.isRollbackOnly());
          return result;
        } catch (RuntimeException failure) {
          interruption.set(failure);
          throw failure;
        }
      });
    } catch (RuntimeException failure) {
      if (!commitRequested.get()) {
        throw beforeTheCommit(interruption.get(), failure);
      }
      throw readOnlyWork ? lostWhileReading(failure) : duringTheCommit(failure);
    } catch (Error failure) {
      // Falta de memória ou uma classe que não carrega também podem interromper a confirmação, e
      // provam tão pouco quanto uma conexão perdida.
      if (commitRequested.get() && !readOnlyWork) {
        throw new TransactionOutcomeUnknownException(failure);
      }
      throw failure;
    }
  }

  /** Vincula o tenant, executa o trabalho e confere se o banco ainda aceita a confirmação. */
  private <T> T runBound(TenantId tenantId, boolean readOnlyWork, Supplier<T> work) {
    bindInDatabase(tenantId);
    TransactionSynchronizationManager.bindResource(bindingKey, new Binding(tenantId, readOnlyWork));
    try {
      T result = work.get();
      requireCommittable();
      return result;
    } finally {
      // Retirada antes de a transação terminar, seja qual for o desfecho, para a thread nunca levar
      // o vínculo de uma transação encerrada para a sua próxima unidade de trabalho.
      TransactionSynchronizationManager.unbindResource(bindingKey);
    }
  }

  /**
   * Nada foi gravado: o {@code COMMIT} não chegou a ser enviado, e o PostgreSQL desfaz a transação
   * de uma conexão que cai.
   *
   * <p>Quando a conexão caiu, o rollback também falha, e o Spring entrega a falha do rollback no
   * lugar da que interrompeu o trabalho. Esta é a que diz o que houve, e volta a ser a resposta; a
   * outra segue junto dela, para o log.
   *
   * @param interruption o que interrompeu o trabalho, ou {@code null} se ele não chegou a começar
   *     ou terminou em uma transação já condenada
   * @param failure o que o Spring entregou
   */
  private static RuntimeException beforeTheCommit(
      RuntimeException interruption, RuntimeException failure) {
    if (interruption == null || interruption == failure) {
      return failure;
    }
    interruption.addSuppressed(failure);
    return interruption;
  }

  /** Uma leitura não tem o que gravar: perder a conexão no fim dela só pede uma nova tentativa. */
  private static RuntimeException lostWhileReading(RuntimeException failure) {
    return new DataAccessResourceFailureException(
        "The connection was lost while a read-only tenant transaction was ending", failure);
  }

  /**
   * O {@code COMMIT} foi pedido e não houve confirmação. Só a resposta do próprio banco, dizendo
   * por que recusou, prova que nada foi gravado; sem ela, a gravação pode existir.
   *
   * <p>A lista é do que se sabe, e o que não está nela é dúvida: um estado novo, ou uma mudança na
   * forma como o Spring relata a falha, no pior caso faz a pessoa conferir algo que não foi
   * gravado. O contrário faria a aplicação negar uma gravação que existe.
   */
  private static RuntimeException duringTheCommit(RuntimeException failure) {
    for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
      if (cause instanceof SQLException refusal && provesRollback(refusal.getSQLState())) {
        return failure;
      }
    }
    return new TransactionOutcomeUnknownException(failure);
  }

  /**
   * Os estados com que o PostgreSQL recusa um {@code COMMIT} e continua atendendo a conexão: uma
   * constraint adiada (classe 23), um conflito entre transações (classe 40), uma transação que já
   * estava abortada ({@code 25P02}) e um cancelamento enquanto a confirmação ainda podia ser
   * desfeita ({@code 57014}). Da classe 40 fica de fora o {@code 40003}, que o padrão SQL reserva
   * justamente para "conclusão desconhecida".
   */
  private static boolean provesRollback(String state) {
    return state != null
        && (state.startsWith("23")
            || (state.startsWith("40") && !state.equals("40003"))
            || state.equals("25P02")
            || state.equals("57014"));
  }

  private <T> T join(TenantId tenantId, boolean readOnlyWork, Supplier<T> work) {
    Binding active = activeBinding();
    if (active == null) {
      // Alguém abriu uma transação sem passar por esta classe, então nenhum tenant foi vinculado
      // nela. Adotá-la executaria código que depende do tenant em uma transação sem tenant.
      throw violation("A transaction that the tenant transaction runner did not open is active");
    }
    if (!active.tenantId().equals(tenantId)) {
      throw violation(
          "A transaction of tenant %s cannot continue as tenant %s"
              .formatted(active.tenantId(), tenantId));
    }
    if (active.readOnly() && !readOnlyWork) {
      // O banco recusaria a escrita de qualquer jeito; falhar aqui dá o nome do erro real.
      throw violation("Read-write work was requested inside a read-only tenant transaction");
    }
    return participation.execute(status -> work.get());
  }

  /**
   * Define o tenant na sessão do banco e confere o valor que o banco devolve.
   *
   * <p>A comparação não custa nada, porque {@code set_config} devolve o valor que guardou. Ela
   * transforma em rollback imediato qualquer mudança futura que tire o efeito do comando, em vez de
   * deixar a transação executar sem tenant.
   */
  private void bindInDatabase(TenantId tenantId) {
    String requested = tenantId.toString();
    String stored = jdbc.sql(BIND_TENANT_SQL).param(requested).query(String.class).single();
    if (!requested.equals(stored)) {
      throw new TenantTransactionViolationException(
          "The database session did not store the tenant of the transaction");
    }
  }

  /**
   * Recusa confirmar uma transação que o PostgreSQL já abortou.
   *
   * <p>Só é chamado quando o trabalho retornou normalmente. Se um comando falhou e o trabalho
   * engoliu a exceção, o servidor transformaria o commit em rollback e o driver ficaria calado, e
   * quem chamou seria informado de que as escritas foram gravadas. O estado é lido do driver, que o
   * acompanha pelas respostas do servidor: nenhum comando é enviado.
   *
   * <p>A consulta precisa da API do driver do PostgreSQL. Esta classe já é específica do PostgreSQL
   * (o vínculo do tenant é), e uma conexão que não seja do PostgreSQL falha aqui, em vez de
   * executar sem esta proteção.
   */
  private void requireCommittable() {
    // Dentro de uma transação, devolve a conexão já ligada a ela, nunca uma nova.
    Connection connection = DataSourceUtils.getConnection(dataSource);
    try {
      TransactionState state = connection.unwrap(BaseConnection.class).getTransactionState();
      if (state == TransactionState.FAILED) {
        throw new UnexpectedRollbackException(
            "A statement failed inside the tenant transaction and the failure was not propagated;"
                + " the database has aborted the transaction and nothing can be committed");
      }
    } catch (SQLException notAPostgresConnection) {
      throw new IllegalStateException(
          "The tenant transaction runner requires a PostgreSQL connection", notAPostgresConnection);
    } finally {
      DataSourceUtils.releaseConnection(connection, dataSource);
    }
  }

  private Binding activeBinding() {
    return (Binding) TransactionSynchronizationManager.getResource(bindingKey);
  }

  /**
   * Monta a falha e, quando há uma transação ativa, condena-a primeiro.
   *
   * <p>Marcar a transação por um escopo participante liga a marca global de rollback: mesmo que
   * quem chamou capture a exceção, o commit mais externo é recusado. Uma troca de tenant não pode
   * ser algo de que o código se recupere por acidente.
   */
  private TenantTransactionViolationException violation(String message) {
    TenantTransactionViolationException failure = new TenantTransactionViolationException(message);
    if (TransactionSynchronizationManager.isActualTransactionActive()) {
      try {
        participation.executeWithoutResult(TransactionStatus::setRollbackOnly);
      } catch (TransactionException undoomable) {
        // A transação ativa pertence a outro gerenciador e não pode ser marcada daqui. A violação é
        // relatada do mesmo jeito; quem abriu aquela transação a vê falhar.
        failure.addSuppressed(undoomable);
      }
    }
    return failure;
  }

  /**
   * Tenant e modo da transação ativa na thread corrente.
   *
   * @param tenantId tenant vinculado no banco para esta transação
   * @param readOnly se a transação foi aberta só para leitura
   */
  private record Binding(TenantId tenantId, boolean readOnly) {}
}
