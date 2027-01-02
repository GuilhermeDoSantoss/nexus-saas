package com.guilhermedosantoss.nexus.organizations.adapter.inbound.web;

/**
 * Uma pessoa da visão de colaboração: o identificador público e o nome de exibição, e mais nada.
 * Não é {@link MemberResponse}, de propósito: um MEMBER lê esta visão, e ela nunca pode receber
 * papel, situação ou datas.
 *
 * @param identityId o identificador da pessoa na plataforma; a única referência sobre a qual agir
 * @param displayName o nome que o provedor de identidade deu na última entrada da pessoa, ou {@code
 *     null} quando não há; é só para mostrar, e o cliente o escapa como texto; na falta dele,
 *     mostra um rótulo neutro com um sufixo curto do identificador ({@code GOV-27})
 */
public record CollaboratorResponse(String identityId, String displayName) {}
