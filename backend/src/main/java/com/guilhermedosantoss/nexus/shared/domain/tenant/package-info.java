/**
 * Identifiers of the two things every tenant-scoped operation is about: the {@link
 * com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId tenant} whose data is touched and the
 * {@link com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId identity} that acts.
 *
 * <p>They live in the shared kernel because every module passes them with the same meaning. They
 * are plain values: holding one says that the identifier is well formed, never that the caller is
 * allowed to use it.
 */
package com.guilhermedosantoss.nexus.shared.domain.tenant;
