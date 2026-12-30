package com.guilhermedosantoss.nexus.bootstrap;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Lets the modules run their routines on a schedule: the reconciliation of payments and the record
 * of the plans that ended ({@code PAY-06}). Enabled once, here, because it is a capability of the
 * process and belongs to no module.
 *
 * <p>The routines share <b>one thread</b>, the framework's default: they never run at the same time
 * in one instance, and a long round delays the other. Nothing depends on the exact instant of a
 * round, so more threads would only take connections from the requests.
 */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
class SchedulingConfiguration {}
