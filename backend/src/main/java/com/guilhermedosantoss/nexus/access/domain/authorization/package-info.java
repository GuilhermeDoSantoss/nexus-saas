/**
 * A matriz de permissões da plataforma ({@code ACC-01}): qual papel pode fazer qual ação, e sob
 * qual condição do recurso.
 *
 * <p>Java puro, fixa no código e revisada como código. Não fica no banco nem é configurável em
 * execução: mudar a matriz é mudar a segurança do produto, por um pull request com os testes dele.
 */
package com.guilhermedosantoss.nexus.access.domain.authorization;
