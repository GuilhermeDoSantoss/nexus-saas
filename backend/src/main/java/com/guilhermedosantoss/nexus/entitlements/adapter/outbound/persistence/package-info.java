/**
 * Adaptadores JDBC de {@code entitlements}: o catálogo de planos (global, só de leitura para a role
 * de runtime) e as tabelas de assinatura e de consumo, restritas à organização. Todo comando
 * restrito pede antes ao {@link
 * com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionGuard} a transação da mesma
 * organização; o Row-Level Security é a segunda barreira, não a única.
 */
package com.guilhermedosantoss.nexus.entitlements.adapter.outbound.persistence;
