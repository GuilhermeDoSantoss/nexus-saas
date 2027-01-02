package com.guilhermedosantoss.nexus.entitlements.application.usecase;

import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.usecase.UnitUseCase;

/**
 * Grava, na transação de tenant que já está aberta, que terminaram os períodos pagos da organização
 * que já acabaram ({@code PAY-06}, ADR-012, decisão D2).
 *
 * <p><b>Dois a chamar, um registro.</b> A rotina da plataforma faz isto para todas ({@link
 * RecordPlanExpirationUseCase}), e a compra de outro período o faz para quem compra antes de a
 * rotina chegar lá. Quem vem primeiro grava, e o outro não encontra o que gravar.
 *
 * <p><b>Por que uma compra faz isto.</b> O período que ela compra só começa na confirmação do
 * pagamento, outra transação, que pode vir antes da próxima rodada da rotina. Registrado aqui, o
 * fim de um plano está na trilha antes do começo do seguinte. Para isso, a compra pergunta
 * <em>depois</em> de saber que nenhum período pago está em vigor ({@link
 * IsPaidPlanInForceUseCase}): o relógio é lido de novo, mais tarde, então o que já tinha acabado
 * para aquela resposta também acabou aqui. A própria confirmação não poderia fazê-lo: os eventos de
 * uma transação têm o mesmo instante, e a trilha os mostraria em qualquer ordem.
 *
 * <p>Participa da transação de tenant de leitura e escrita de quem chama e nunca abre uma; chamado
 * fora de uma, falha antes de tocar no banco. A espera por um período que outra transação está
 * alterando é limitada; passado o limite, a chamada falha como erro passageiro.
 */
public interface RecordEndedPeriodsUseCase extends UnitUseCase<TenantContext> {}
