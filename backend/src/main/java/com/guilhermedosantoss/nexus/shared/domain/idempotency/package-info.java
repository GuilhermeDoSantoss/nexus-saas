/**
 * O que torna segura a repetição de uma criação: a chave que identifica uma tentativa e a impressão
 * que identifica o que ela pediu. Fica no núcleo compartilhado porque {@code organizations} e
 * {@code payments} querem dizer a mesma coisa com elas; cada módulo mantém o próprio registro das
 * tentativas e a própria forma canônica.
 */
package com.guilhermedosantoss.nexus.shared.domain.idempotency;
