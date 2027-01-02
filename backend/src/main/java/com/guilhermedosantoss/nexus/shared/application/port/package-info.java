/**
 * Portas de saída do núcleo compartilhado: a fronteira de transação restrita a uma organização que
 * todo módulo usa.
 *
 * <p>Os contratos são Java puro. A única implementação vive em {@code
 * shared.adapter.outbound.persistence}; nenhuma outra classe pode demarcar uma transação de banco,
 * o que os testes de arquitetura cobram.
 */
package com.guilhermedosantoss.nexus.shared.application.port;
