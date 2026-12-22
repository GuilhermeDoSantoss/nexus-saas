/**
 * JDBC adapters of {@code entitlements}: the plan catalog (global, read-only for the runtime role)
 * and the tenant-scoped subscription and usage tables. Every tenant-scoped statement first asks the
 * {@link com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionGuard} for the
 * transaction of the same organization; Row-Level Security is the second barrier, not the only one.
 */
package com.guilhermedosantoss.nexus.entitlements.adapter.outbound.persistence;
