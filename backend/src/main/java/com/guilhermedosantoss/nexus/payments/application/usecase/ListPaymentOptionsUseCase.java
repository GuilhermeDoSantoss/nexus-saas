package com.guilhermedosantoss.nexus.payments.application.usecase;

import com.guilhermedosantoss.nexus.payments.application.dto.PaymentOption;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.usecase.UseCase;
import java.util.List;

/**
 * Por quais meios a organização pode comprar o PRO agora ({@code PAY-08}), só para quem pode
 * comprar. A lista é o que a tela de contratação oferece: um meio que não está nela seria recusado,
 * ou não teria como ser usado.
 *
 * <p>Vazia onde não há provedor. A lista diz o que existe neste instante e não promete nada: quem
 * decide é a compra ({@link CreatePaymentUseCase}).
 */
public interface ListPaymentOptionsUseCase extends UseCase<TenantAccess, List<PaymentOption>> {}
