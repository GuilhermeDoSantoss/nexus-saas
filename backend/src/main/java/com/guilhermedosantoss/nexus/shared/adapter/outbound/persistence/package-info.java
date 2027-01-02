/**
 * Adaptador de persistência do núcleo compartilhado: a implementação, com Spring JDBC, da fronteira
 * de transação restrita a uma organização.
 *
 * <p>É o único pacote da aplicação que pode demarcar transações de banco e o único que cita a
 * configuração do banco que leva a organização. As duas restrições são cobradas por testes, porque
 * um segundo lugar fazendo qualquer das duas coisas seria um segundo lugar capaz de misturar
 * organizações.
 */
package com.guilhermedosantoss.nexus.shared.adapter.outbound.persistence;
