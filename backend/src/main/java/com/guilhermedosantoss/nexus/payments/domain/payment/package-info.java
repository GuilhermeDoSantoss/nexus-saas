/**
 * A cobrança que compra o plano pago ({@code PAY-01}, ADR-007).
 *
 * <p>Dois fatos são mantidos separados aqui, porque um nunca pode apagar o outro ({@code GOV-39}):
 * o <b>status</b> diz o que o Nexus concluiu sobre uma cobrança, e o <b>dinheiro recebido</b> diz o
 * que o provedor mostrou quando foi perguntado. {@link
 * com.guilhermedosantoss.nexus.payments.domain.payment.Payment#settle} compara os dois e responde
 * com um {@link com.guilhermedosantoss.nexus.payments.domain.payment.Settlement}: um dinheiro que
 * não serve à cobrança nunca a confirma e nunca desaparece.
 *
 * <p>Nada aqui conhece um provedor. Nomes, status e formatos de um provedor são traduzidos pelo
 * adaptador da porta de saída, e nenhum deles chega a estes tipos.
 */
package com.guilhermedosantoss.nexus.payments.domain.payment;
