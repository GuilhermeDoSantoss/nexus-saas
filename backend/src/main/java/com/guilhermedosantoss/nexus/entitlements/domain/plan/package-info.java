/**
 * Os planos do produto ({@code ENT-01}, {@code PAY-01}): quais existem, o que cada um permite e
 * quanto custa o pago.
 *
 * <p>O domínio conhece os códigos dos planos e as regras sobre eles; nunca guarda um limite, um
 * preço ou um período. Os números ficam num lugar só, o catálogo {@code plans} no banco, e são
 * lidos de lá, então mudar qualquer um é uma migration revisada, e não uma constante escondida numa
 * classe.
 */
package com.guilhermedosantoss.nexus.entitlements.domain.plan;
