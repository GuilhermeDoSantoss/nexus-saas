package com.guilhermedosantoss.nexus.organizations.application.usecase;

import com.guilhermedosantoss.nexus.organizations.application.dto.ActiveMembership;
import com.guilhermedosantoss.nexus.organizations.application.dto.ActiveMembershipQuery;
import com.guilhermedosantoss.nexus.shared.application.usecase.UseCase;
import java.util.Optional;

/**
 * The active membership of an authenticated principal in one organization, if any ({@code ISO-06},
 * on the lookup of {@code ISO-03}).
 *
 * <p>Published by {@code organizations}, the owner of memberships, for the tenant access resolver
 * of {@code access}; no other module reads the membership tables. It runs before any tenant context
 * exists and needs none: the answer comes from the restricted lookup functions, which can only ever
 * describe the principal named in the query.
 *
 * <p>An empty result covers every case in which the principal may not act in the organization (no
 * membership, revoked, unknown organization, unknown principal). A failure of the store propagates;
 * it is never reported as an empty result.
 */
public interface FindActiveMembershipUseCase
    extends UseCase<ActiveMembershipQuery, Optional<ActiveMembership>> {}
