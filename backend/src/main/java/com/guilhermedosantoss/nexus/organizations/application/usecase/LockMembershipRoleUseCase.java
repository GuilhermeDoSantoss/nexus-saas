package com.guilhermedosantoss.nexus.organizations.application.usecase;

import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.usecase.UseCase;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;
import java.util.Optional;

/**
 * The role the identity of {@code context} holds now in its organization, with the membership
 * locked against change until the end of the current transaction ({@code PRJ-01}).
 *
 * <p>The request was authorized with the role found when it was resolved. A capability whose effect
 * must not survive a revocation or a demotion that commits during the request asks this, in its own
 * transaction, and decides again with the role returned: the membership cannot change until that
 * transaction ends, so the decision holds at commit. {@code organizations} owns memberships; other
 * modules ask through this use case and never read the table.
 *
 * <p>Joins the caller's read-write tenant transaction and never opens one; called outside it, it
 * fails before reading. A lock wait past the bound fails as a transient error ({@code 503}).
 *
 * @see com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard#decideForRole
 */
public interface LockMembershipRoleUseCase extends UseCase<TenantContext, Optional<TenantRole>> {}
