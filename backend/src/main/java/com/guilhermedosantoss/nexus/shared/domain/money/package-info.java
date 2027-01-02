/**
 * Valores em dinheiro. Ficam no núcleo compartilhado porque dois módulos querem dizer a mesma coisa
 * com eles: {@code entitlements} diz quanto um plano custa, e {@code payments} o cobra e compara
 * com o que chegou.
 */
package com.guilhermedosantoss.nexus.shared.domain.money;
