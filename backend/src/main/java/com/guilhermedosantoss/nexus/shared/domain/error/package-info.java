/**
 * Vocabulário de falhas que não depende do transporte: um {@link
 * com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode código} estável, uma {@link
 * com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory categoria} e a exceção base que
 * todo módulo estende.
 *
 * <p>Nada aqui conhece HTTP. A tradução para um status e para um corpo de resposta é feita uma vez,
 * na raiz de composição, então o código de domínio e de aplicação nunca depende do transporte.
 */
package com.guilhermedosantoss.nexus.shared.domain.error;
