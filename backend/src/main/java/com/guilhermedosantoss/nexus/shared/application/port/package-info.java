/**
 * Outbound ports of the shared kernel: the tenant-scoped transaction boundary every module uses.
 *
 * <p>The contracts are plain Java. The only implementation lives in {@code
 * shared.adapter.outbound.persistence}; no other class may demarcate a database transaction, which
 * is enforced by the architecture tests.
 */
package com.guilhermedosantoss.nexus.shared.application.port;
