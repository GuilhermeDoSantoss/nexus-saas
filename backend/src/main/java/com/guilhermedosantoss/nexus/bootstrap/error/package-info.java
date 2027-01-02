/**
 * O único lugar onde falhas viram respostas HTTP: problemas da RFC 9457 (Problem Details), enviados
 * como são a um programa e como uma página da interface a quem abriu um endereço.
 *
 * <p>Os módulos lançam exceções que não conhecem o transporte; este pacote é dono do catálogo de
 * tipos de problema, do mapeamento para os status e da regra de que nada interno (pilha de
 * chamadas, SQL, mensagem de exceção, dado de outra organização) chega a quem chama. Nenhum módulo
 * declara tratador de exceções próprio.
 */
package com.guilhermedosantoss.nexus.bootstrap.error;
