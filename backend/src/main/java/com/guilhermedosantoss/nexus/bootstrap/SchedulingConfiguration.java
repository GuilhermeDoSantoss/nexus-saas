package com.guilhermedosantoss.nexus.bootstrap;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Permite que os módulos rodem as suas rotinas agendadas: a reconciliação dos pagamentos e o
 * registro dos planos que terminaram ({@code PAY-06}). É ligado uma vez, aqui, porque é uma
 * capacidade do processo e não pertence a nenhum módulo.
 *
 * <p>As rotinas dividem <b>uma thread</b>, o padrão do framework: nunca rodam ao mesmo tempo na
 * mesma instância, e uma rodada longa atrasa a outra. Nada depende do instante exato de uma rodada,
 * então mais threads só tirariam conexões das requisições.
 */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
class SchedulingConfiguration {}
