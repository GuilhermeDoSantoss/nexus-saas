package com.guilhermedosantoss.nexus.shared.domain.tenant;

/**
 * Papel de uma identidade dentro de uma organização, como o contrato de autorização o nomeia.
 *
 * <p>São os cinco papéis do blueprint. Um papel é sempre relativo a uma organização: a mesma
 * identidade pode ser {@link #OWNER} de uma e {@link #VIEWER} de outra, e nada que um papel concede
 * passa para outra organização.
 *
 * <p>Este tipo só nomeia o papel. O que cada um pode fazer é decidido pela matriz de permissões do
 * módulo {@code access} ({@code ACC-01}), que nega por padrão; nada aqui concede permissão.
 *
 * <p>Por que fica no núcleo compartilhado: o resolvedor de acesso à organização entrega o papel a
 * quem chama em todo módulo, e a matriz que o interpreta é código de domínio de {@code access}, que
 * só pode depender de tipos de domínio. O módulo {@code organizations} mantém o próprio papel da
 * membership e o mapeia para este explicitamente; um teste falha se os dois conjuntos divergirem.
 */
public enum TenantRole {
  OWNER,
  ADMIN,
  MANAGER,
  MEMBER,
  VIEWER
}
