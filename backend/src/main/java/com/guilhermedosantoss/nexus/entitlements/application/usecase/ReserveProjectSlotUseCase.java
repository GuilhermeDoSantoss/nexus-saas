package com.guilhermedosantoss.nexus.entitlements.application.usecase;

import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.usecase.UnitUseCase;

/**
 * Ocupa uma vaga de projeto ativo do plano em vigor da organização (ENT-02), ou recusa com {@code
 * entitlements.quota_exceeded}. É o único jeito de outro módulo consumir a quota de projetos: o
 * limite, o plano e o contador ficam dentro de {@code entitlements}.
 *
 * <p><b>Participa da transação de quem chama, nunca abre uma.</b> A vaga tem de ser ocupada na
 * mesma transação que cria o projeto, para que desfazer um dos dois a devolva: não há reserva a
 * liberar depois, e nenhuma pode ser abandonada. Chamado fora de uma transação de tenant de leitura
 * e escrita, falha antes de tocar no contador.
 *
 * <p><b>Concorrência.</b> A linha do contador fica travada pelo resto da transação: criações
 * simultâneas numa organização são serializadas, e cada uma vê a contagem confirmada pela anterior;
 * organizações nunca esperam umas pelas outras. Uma espera maior que o limite falha como erro
 * passageiro ({@code 503}), não como recusa de quota.
 */
public interface ReserveProjectSlotUseCase extends UnitUseCase<TenantContext> {}
