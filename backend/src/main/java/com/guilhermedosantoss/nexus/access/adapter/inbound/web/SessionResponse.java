package com.guilhermedosantoss.nexus.access.adapter.inbound.web;

import java.util.UUID;

/**
 * Corpo de {@code GET /app/api/v1/session}: quem entrou, como o navegador precisa saber.
 *
 * <p>É um tipo de transporte próprio, nunca um objeto do framework: o principal da sessão tem o ID
 * token e as claims dele, e nenhuma claim bruta faz parte deste contrato. O único valor que nasce
 * numa claim é o nome de exibição, publicado como a plataforma o registrou nesta entrada ({@code
 * GOV-27}): limpo, só para mostrar, o mesmo texto que os colegas já veem nas listas de membros. Nem
 * e-mail, nem subject, nem emissor. As organizações da identidade não são listadas aqui, de
 * propósito: o navegador as lê de {@code GET /app/api/v1/organizations} ({@code OrganizationAPI},
 * {@code ORG-03}).
 *
 * @param identityId a identidade da plataforma da pessoa que entrou
 * @param displayName o nome da pessoa como registrado nesta entrada; {@code null} quando o provedor
 *     de identidade não enviou nenhum, e a interface mostra então um rótulo neutro
 * @param firstAccess verdadeiro quando a entrada desta sessão registrou a identidade
 * @param identityProviderLogoutUrl aonde o navegador vai para encerrar também a sessão do provedor,
 *     depois de {@code POST /app/logout} ter encerrado a local
 */
public record SessionResponse(
    UUID identityId, String displayName, boolean firstAccess, String identityProviderLogoutUrl) {}
