package com.guilhermedosantoss.nexus.entitlements.application.usecase;

import com.guilhermedosantoss.nexus.shared.application.usecase.UnitUseCase;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;

/**
 * Grava na trilha de auditoria de uma organização que o período pago dela terminou ({@code PAY-06},
 * FR-ENT-08, decisão D2 da ADR-012).
 *
 * <p><b>Não muda nada no plano.</b> A organização volta ao FREE no fim exato do período, calculado
 * das datas dele, tenha isto rodado ou não. O que faltaria sem ele é a linha da trilha que diz que
 * o plano terminou, que ninguém mais grava, porque ninguém faz nada naquele momento. O evento tem a
 * data em que foi registrado: em geral até um minuto depois do fim, e mais tarde se a aplicação
 * esteve parada.
 *
 * <p>Cada fim é registrado uma vez, por mais vezes e em mais instâncias que isto rode. Uma
 * organização sem nada a registrar é deixada como está.
 *
 * <p>É da rotina da própria plataforma: trabalha em qualquer organização que receba, sem perguntar
 * quem pede, então só o agendamento dela pode iniciá-lo (regra de arquitetura).
 */
public interface RecordPlanExpirationUseCase extends UnitUseCase<TenantId> {}
