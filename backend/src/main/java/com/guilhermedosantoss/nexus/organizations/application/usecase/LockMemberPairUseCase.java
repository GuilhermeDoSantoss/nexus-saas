package com.guilhermedosantoss.nexus.organizations.application.usecase;

import com.guilhermedosantoss.nexus.organizations.application.dto.LockedMemberPair;
import com.guilhermedosantoss.nexus.organizations.application.dto.MemberPairQuery;
import com.guilhermedosantoss.nexus.shared.application.usecase.UseCase;

/**
 * The roles the caller and one other identity hold now in their organization, both memberships
 * locked against change until the end of the current transaction ({@code PRJ-05}).
 *
 * <p>For a capability that acts on another member and must not survive a revocation or demotion of
 * either one that commits during the request: assigning someone to a project needs the caller's
 * authority and the target's active membership to hold at commit. Both rows are locked in one
 * statement, in identity order, the same order member administration uses, so two such requests
 * never wait on each other in a cycle. {@code organizations} owns memberships; other modules ask
 * through this use case and never read the table.
 *
 * <p>Joins the caller's read-write tenant transaction and never opens one. A lock wait past the
 * bound fails as a transient error ({@code 503}).
 */
public interface LockMemberPairUseCase extends UseCase<MemberPairQuery, LockedMemberPair> {}
