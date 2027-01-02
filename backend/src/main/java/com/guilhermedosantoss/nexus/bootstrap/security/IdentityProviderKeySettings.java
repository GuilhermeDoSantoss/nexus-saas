package com.guilhermedosantoss.nexus.bootstrap.security;

import java.time.Duration;
import java.util.Objects;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.unit.DataSize;

/**
 * Limites de como a aplicação obtém as chaves de assinatura do provedor de identidade.
 *
 * <p>Cada valor limita um custo que um cliente anônimo poderia impor: quanto uma thread de
 * requisição pode esperar o provedor, com que frequência ele pode ser consultado, quantos dados são
 * lidos e por quanto tempo se confia nas chaves sem confirmá-las. Os padrões ficam em {@code
 * application.yaml}, ao lado das outras configurações de segurança, para uma implantação os ler num
 * lugar só.
 *
 * <p>O construtor recusa combinações incoerentes na subida, em vez de rodar com um limite que, em
 * silêncio, não vale. Em particular, uma tentativa (conexão mais leitura) tem de caber no intervalo
 * mínimo de renovação; do contrário, o intervalo não limitaria nada.
 *
 * @param connectTimeout tempo máximo para abrir a conexão com o endereço das chaves
 * @param readTimeout tempo máximo de espera por dados depois de conectado
 * @param sizeLimit maior documento de chaves aceito
 * @param timeToLive idade a partir da qual as chaves guardadas são renovadas antes de serem usadas
 *     de novo
 * @param minimumRefreshInterval tempo mínimo entre duas tentativas de buscar as chaves, seja o que
 *     for que as tenha provocado (vencimento, identificador desconhecido, falha anterior)
 * @param maximumStaleness por quanto tempo as chaves guardadas ainda podem ser usadas enquanto toda
 *     renovação falha; depois disso, tokens são recusados como "provedor indisponível", em vez de
 *     conferidos com chaves que o provedor pode ter retirado
 */
@ConfigurationProperties("nexus.security.identity-provider-keys")
record IdentityProviderKeySettings(
    Duration connectTimeout,
    Duration readTimeout,
    DataSize sizeLimit,
    Duration timeToLive,
    Duration minimumRefreshInterval,
    Duration maximumStaleness) {

  IdentityProviderKeySettings {
    requirePositive(connectTimeout, "connect-timeout");
    requirePositive(readTimeout, "read-timeout");
    requirePositive(timeToLive, "time-to-live");
    requirePositive(minimumRefreshInterval, "minimum-refresh-interval");
    requirePositive(maximumStaleness, "maximum-staleness");
    Objects.requireNonNull(sizeLimit, "size-limit");
    if (sizeLimit.toBytes() <= 0 || sizeLimit.toBytes() > Integer.MAX_VALUE) {
      throw new IllegalArgumentException("size-limit must be between 1 byte and 2 GiB");
    }
    if (attemptBudget(connectTimeout, readTimeout).compareTo(minimumRefreshInterval) >= 0) {
      throw new IllegalArgumentException(
          "connect-timeout plus read-timeout must be shorter than minimum-refresh-interval");
    }
    if (timeToLive.compareTo(maximumStaleness) > 0) {
      throw new IllegalArgumentException("time-to-live must not exceed maximum-staleness");
    }
  }

  /**
   * Limite de conexão mais limite de leitura: a duração prevista de uma busca, e a base de quanto
   * alguém espera pela renovação de outro. Não é um teto rígido da busca em si: o limite de leitura
   * vale para cada leitura, e não para a resposta inteira, e a resolução de DNS não está coberta.
   * Quem espera continua limitado mesmo assim: aguarda a trava da tentativa só por esse tempo (com
   * uma folga) e depois falha como indisponível.
   */
  Duration attemptBudget() {
    return attemptBudget(connectTimeout, readTimeout);
  }

  private static Duration attemptBudget(Duration connect, Duration read) {
    return connect.plus(read);
  }

  private static void requirePositive(Duration value, String name) {
    Objects.requireNonNull(value, name);
    if (value.isNegative() || value.isZero()) {
      throw new IllegalArgumentException(name + " must be positive");
    }
  }
}
