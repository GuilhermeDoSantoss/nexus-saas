package com.guilhermedosantoss.nexus.testsupport;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/**
 * Substitui o relógio da aplicação por um {@link MutableClock} nos testes de integração, para os
 * limites de tempo serem testados de ponta a ponta sem espera. Até um teste movê-lo, ele diz a hora
 * real.
 */
@TestConfiguration(proxyBeanMethods = false)
public class TestClockConfiguration {

  @Bean
  @Primary
  MutableClock mutableClock() {
    return new MutableClock();
  }
}
