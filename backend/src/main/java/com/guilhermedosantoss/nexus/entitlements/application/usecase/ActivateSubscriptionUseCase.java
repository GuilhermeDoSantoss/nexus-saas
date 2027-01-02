package com.guilhermedosantoss.nexus.entitlements.application.usecase;

import com.guilhermedosantoss.nexus.entitlements.application.dto.ActivateSubscriptionCommand;
import com.guilhermedosantoss.nexus.shared.application.usecase.UseCase;

/**
 * Começa o período PRO que um pagamento comprou ({@code UC-ENT-04}, {@code PAY-04}). É o único
 * caminho para o plano PRO: não há operador, rota ou script que o dê sem um pagamento.
 *
 * <p>A resposta é se um período foi começado. É {@code false} quando a organização já tem um
 * período pago em vigor: um segundo pagamento não o prolonga nem começa outro ({@code GOV-39}), e
 * quem chama, que é quem sabe do dinheiro, registra que ele tem de voltar. Um período que já
 * terminou não atrapalha. Um suspenso também não, e hoje nada grava um: se um estorno deve impedir
 * outra compra ainda está por decidir (ADR-012).
 *
 * <p>Participa da transação de tenant de quem chama e nunca abre uma: a confirmação do pagamento, o
 * período e os eventos de auditoria deles são confirmados juntos ou não são. Quem chama já travou o
 * estado do plano com {@link LockProjectQuotaUseCase} nessa transação. É o lock que faz a pergunta
 * "há um período em vigor?" ter uma resposta só para dois pagamentos confirmados ao mesmo tempo, e
 * é por ele que a criação de um projeto espera antes de ler o novo limite.
 *
 * <p>O mesmo pagamento pedido duas vezes falha no índice único do banco e leva a transação junto:
 * quem chama só chega aqui uma vez por pagamento, porque só a primeira confirmação o altera.
 *
 * <p>Não pede permissão nenhuma. Ninguém faz isto em nome próprio; quem podia começar uma compra
 * foi decidido quando ela começou.
 */
public interface ActivateSubscriptionUseCase
    extends UseCase<ActivateSubscriptionCommand, Boolean> {}
