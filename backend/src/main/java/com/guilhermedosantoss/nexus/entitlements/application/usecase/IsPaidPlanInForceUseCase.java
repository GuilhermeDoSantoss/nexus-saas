package com.guilhermedosantoss.nexus.entitlements.application.usecase;

import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.usecase.UseCase;

/**
 * Se a organização tem um período pago em vigor agora ({@code PAY-03}, ADR-012): com um, ela não
 * pode comprar outro, porque o produto não vende renovação nem compra antecipada.
 *
 * <p>A resposta vale o momento em que é pedida. Quem chama pergunta <em>depois</em> de gravar o
 * novo pagamento, na mesma transação: gravar pode ter esperado por outro pagamento que estava sendo
 * confirmado, e uma resposta obtida antes dessa espera deixaria ser cobrada de novo a organização
 * que acabou de pagar.
 *
 * <p>Participa da transação de tenant de quem chama e nunca abre uma; chamado fora de uma, falha
 * antes de tocar no banco. Não pega lock e não pede permissão: quem pode comprar é decidido por
 * quem chama.
 *
 * @throws IllegalStateException se a organização não tem contador de consumo ou o FREE de base (uma
 *     criação defeituosa)
 */
public interface IsPaidPlanInForceUseCase extends UseCase<TenantContext, Boolean> {}
