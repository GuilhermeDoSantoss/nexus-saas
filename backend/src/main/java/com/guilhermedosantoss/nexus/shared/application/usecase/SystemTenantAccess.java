package com.guilhermedosantoss.nexus.shared.application.usecase;

import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;

/**
 * Dá à plataforma um contexto de tenant para o trabalho que ninguém pediu ({@code PAY-06}).
 *
 * <p>O problema que resolve: toda transação de tenant precisa de um {@link TenantContext}, e só o
 * módulo {@code access} cria um, depois de provar quem é a pessoa e que ela pertence à organização
 * ({@link TenantAccessResolver}). Uma rotina periódica não tem pessoa, nem uma mensagem do provedor
 * de pagamentos. Como {@link TenantProvisioning} e {@link TenantJoining}, esta é uma exceção
 * estreita e nomeada.
 *
 * <p>O que a limita:
 *
 * <ul>
 *   <li>O contexto <b>não tem identidade</b>. O que registra ou decide em nome de uma pessoa falha
 *       com ele ({@link TenantContext#identityId}), então o trabalho não pode ser atribuído a
 *       alguém.
 *   <li>Ele não leva papel nem concede permissão, e o Row-Level Security o confina àquela
 *       organização como qualquer outro.
 *   <li>A organização tem de vir dos dados da própria plataforma, nunca de uma requisição: nada
 *       aqui confere quem pergunta. Regras de arquitetura nomeiam os casos de uso que podem usar
 *       este contrato e de onde cada um pode ser iniciado: uma rotina, só pelo agendamento dela; a
 *       notificação do provedor de pagamentos ({@code PAY-05}), só pelo adaptador que prova quem a
 *       enviou. A organização de uma notificação é a do pagamento que a plataforma encontra, nunca
 *       uma que a mensagem cite. Nenhuma operação de uma pessoa está entre eles.
 * </ul>
 *
 * <p>Uma organização suspensa não é recusada. A suspensão impede as pessoas dela de trabalhar, e o
 * que a plataforma lhe deve segue: um pagamento feito antes ainda é confirmado ({@code GOV-39}).
 */
@FunctionalInterface
public interface SystemTenantAccess {

  /** O contexto de {@code tenantId}, sem nenhuma pessoa nele. */
  TenantContext contextOf(TenantId tenantId);
}
