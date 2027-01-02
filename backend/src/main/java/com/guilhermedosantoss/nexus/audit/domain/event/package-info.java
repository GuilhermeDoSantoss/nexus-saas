/**
 * A trilha de auditoria de negócio ({@code AUD-01}): quem fez o quê, em qual recurso, em qual
 * organização.
 *
 * <p>Um evento de auditoria é um fato de negócio confirmado junto com a mudança que descreve, nunca
 * uma linha de log. O vocabulário é fechado, e os valores são identificadores: não há texto livre,
 * então nenhum dado pessoal, corpo de requisição, token ou detalhe de pagamento pode passar por
 * ele.
 */
package com.guilhermedosantoss.nexus.audit.domain.event;
