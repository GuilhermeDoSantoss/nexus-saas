/**
 * Vocabulário da autorização dentro de uma organização ({@code ACC-01}): as ações que um membro
 * pode pedir, os fatos que um caso de uso conhece sobre o recurso e o resultado de uma decisão.
 *
 * <p>Java puro, comum a todos os módulos, para qualquer caso de uso poder fazer a pergunta "este
 * membro pode fazer isto aqui?". A resposta só é dada pela matriz de permissões do módulo {@code
 * access}, por trás do contrato {@code PermissionGuard}.
 */
package com.guilhermedosantoss.nexus.shared.domain.authorization;
