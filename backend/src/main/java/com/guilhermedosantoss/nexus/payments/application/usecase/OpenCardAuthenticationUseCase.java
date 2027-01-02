package com.guilhermedosantoss.nexus.payments.application.usecase;

import com.guilhermedosantoss.nexus.payments.application.dto.CardAuthenticationSession;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.usecase.UseCase;

/**
 * Abre a autenticação 3DS de um cartão, que a página conduz com o provedor antes de comprar por
 * débito ({@code PAY-09}). Só para quem pode comprar.
 *
 * <p>Não cobra, não grava e não reserva nada. O resultado da autenticação chega com a compra
 * ({@link CreatePaymentUseCase}), e é o provedor que o confere.
 *
 * <p>Falha com {@link PurchasesUnavailableException} onde não há provedor, {@link
 * PaymentMethodUnavailableException} onde nenhum meio exige autenticação e {@link
 * CardAuthenticationUnavailableException} quando o provedor não a abriu.
 */
public interface OpenCardAuthenticationUseCase
    extends UseCase<TenantAccess, CardAuthenticationSession> {}
