package com.guilhermedosantoss.nexus.bootstrap.migration;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.binder.MeterBinder;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Informa se a trava de migração está tomada ({@code nexus_migration_lock_held}, OBS-07): 1
 * enquanto a do Liquibase estiver tomada, 0 nos demais casos.
 *
 * <p>Por que é a aplicação que informa: um job de migração encerrado no meio deixa a trava tomada,
 * e o job seguinte a espera sem limite de tempo. O job é um processo de vida curta, sem telemetria
 * própria, e a versão nova não sobe enquanto ele não termina, então durante essa espera a aplicação
 * da versão anterior é o único processo que pode avisar. Numa primeira instalação ainda não há
 * aplicação rodando; ali, o sinal é o alerta de telemetria ausente.
 *
 * <p>O valor diz só que a trava está tomada, não há quanto tempo: uma migração saudável também a
 * toma por alguns segundos, e é a regra do alerta que decide quanto é demais.
 *
 * <p>O banco é consultado a cada exportação da métrica (a cada 15 segundos, e só onde a exportação
 * está ligada), pela função de consulta restrita: a role de execução não lê as tabelas do
 * Liquibase. Quando o banco não pode responder, o valor é "não é um número", nunca 0: 0 afirmaria
 * que a trava está livre. Outros alertas avisam que o banco está fora do ar.
 */
@Component
final class MigrationLockGauge implements MeterBinder {

  static final String METER = "nexus.migration.lock.held";

  private static final Logger LOGGER = LoggerFactory.getLogger(MigrationLockGauge.class);

  private final JdbcClient jdbc;

  MigrationLockGauge(JdbcClient jdbc) {
    this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
  }

  @Override
  public void bindTo(MeterRegistry registry) {
    Gauge.builder(METER, this, MigrationLockGauge::value)
        .description("1 while the Liquibase migration lock is held, 0 otherwise")
        .register(registry);
  }

  double value() {
    try {
      boolean held = jdbc.sql("select lookup.migration_lock_held()").query(Boolean.class).single();
      return held ? 1 : 0;
    } catch (DataAccessException unavailable) {
      // DEBUG: o exportador pergunta a cada 15 segundos, e a queda do banco já é comunicada uma vez
      // pela sonda de saúde e pelas requisições que falham.
      LOGGER.debug("The migration lock could not be read", unavailable);
      return Double.NaN;
    }
  }
}
