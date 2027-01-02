package com.guilhermedosantoss.nexus.bootstrap;

import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * A única fonte de "agora" para as decisões que dependem do tempo ({@code IAM-06}: limites da
 * sessão).
 *
 * <p>É injetado, em vez de chamar {@code Instant.now()}, para que todo prazo possa ser testado no
 * limite exato sem esperar, e para que nenhuma decisão dependa do fuso da máquina: o relógio é UTC,
 * e os limites são comparados como instantes.
 */
@Configuration(proxyBeanMethods = false)
class ApplicationClockConfiguration {

  @Bean
  Clock clock() {
    return Clock.systemUTC();
  }
}
