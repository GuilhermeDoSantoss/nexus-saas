/**
 * Persistence adapter of the shared kernel: the Spring JDBC implementation of the tenant-scoped
 * transaction boundary.
 *
 * <p>This is the only package of the application allowed to demarcate database transactions and the
 * only one that names the database setting that carries the tenant. Both restrictions are enforced
 * by tests, because a second place doing either would be a second place able to mix tenants.
 */
package com.guilhermedosantoss.nexus.shared.adapter.outbound.persistence;
