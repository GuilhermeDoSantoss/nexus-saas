/**
 * O que o provedor de pagamento envia à plataforma sem ter sido perguntado ({@code PAY-05}). É o
 * único lugar que conhece o formato das mensagens dele e como elas provam quem as enviou; daqui
 * para dentro só existem os identificadores de uma cobrança e de um pagamento.
 *
 * <p>Fica separado da API do navegador de propósito: estas requisições não têm pessoa, sessão nem
 * organização, e uma regra da arquitetura só deixa este pacote anotar uma notificação.
 */
package com.guilhermedosantoss.nexus.payments.adapter.inbound.notification;
