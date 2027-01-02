/**
 * Módulo de acesso: principal autenticado (emissor + subject), matriz de permissões e resolução da
 * organização.
 *
 * <p>Não é dono de nenhuma tabela. Lê as memberships pelos casos de uso que o módulo {@code
 * organizations} publica e implementa o contrato de autorização declarado em {@code shared}.
 */
package com.guilhermedosantoss.nexus.access;
