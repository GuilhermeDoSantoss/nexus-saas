package com.guilhermedosantoss.nexus.payments.application.usecase;

import com.guilhermedosantoss.nexus.payments.application.dto.GetPaymentQuery;
import com.guilhermedosantoss.nexus.payments.application.dto.PaymentDetails;
import com.guilhermedosantoss.nexus.shared.application.usecase.UseCase;

/**
 * Lê um pagamento da organização como ele está gravado agora ({@code PAY-03}, UC-PAY-02), com o
 * código de um Pix sem desfecho, para quem recarrega a página poder pagá-lo. Depois da validade ele
 * não pode mais ser pago, e quem lê fica sabendo por {@code expiresAt}.
 *
 * <p>Só um OWNER. Ele não pergunta nada ao provedor: com que frequência isso acontece é a
 * plataforma que decide ({@code PAY-06}), e nunca um navegador que recarrega.
 *
 * @throws PaymentNotFoundException se a organização não tem esse pagamento, que é também a resposta
 *     para o pagamento de outra organização
 */
public interface GetPaymentUseCase extends UseCase<GetPaymentQuery, PaymentDetails> {}
