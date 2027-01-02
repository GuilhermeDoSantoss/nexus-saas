package com.guilhermedosantoss.nexus.entitlements.application.usecase;

import com.guilhermedosantoss.nexus.entitlements.application.dto.PlanOffer;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.usecase.UseCase;

/**
 * As condições do plano PRO para uma compra, com o estado do plano da organização travado até o fim
 * da transação de quem chama ({@code PAY-03}, ADR-006).
 *
 * <p>Por que o lock vem com o preço: o primeiro passo de uma compra tem de ser o primeiro da ordem
 * global de locks. O contador de consumo é a linha que toda mudança de plano pega primeiro, então
 * duas compras da mesma organização, ou uma compra e uma ativação, são decididas uma depois da
 * outra, e nenhuma pode esperar pela outra em ciclo.
 *
 * <p>Participa da transação de tenant de leitura e escrita de quem chama e nunca abre uma; chamado
 * fora de uma, falha antes de tocar no banco. A espera é limitada; passado o limite, a chamada
 * falha como erro passageiro, nunca como recusa de negócio. Se a organização pode comprar não é
 * decidido aqui: ver {@link IsPaidPlanInForceUseCase}.
 *
 * @throws IllegalStateException se a organização não tem contador (uma criação defeituosa) ou o
 *     catálogo não tem preço para o plano
 */
public interface LockProPlanOfferUseCase extends UseCase<TenantContext, PlanOffer> {}
