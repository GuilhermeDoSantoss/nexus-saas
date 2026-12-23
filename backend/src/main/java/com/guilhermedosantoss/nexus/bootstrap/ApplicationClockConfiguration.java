package com.guilhermedosantoss.nexus.bootstrap;

import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * The single source of "now" for decisions that depend on time ({@code IAM-06}: session limits).
 *
 * <p>Injected instead of calling {@code Instant.now()} so that every time limit can be tested at
 * its exact boundary without waiting, and so that no decision depends on the time zone of the
 * machine: the clock is UTC and limits are compared as instants.
 */
@Configuration(proxyBeanMethods = false)
class ApplicationClockConfiguration {

  @Bean
  Clock clock() {
    return Clock.systemUTC();
  }
}
