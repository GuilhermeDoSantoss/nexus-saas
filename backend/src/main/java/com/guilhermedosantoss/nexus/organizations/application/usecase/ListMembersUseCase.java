package com.guilhermedosantoss.nexus.organizations.application.usecase;

import com.guilhermedosantoss.nexus.organizations.application.dto.ListMembersQuery;
import com.guilhermedosantoss.nexus.organizations.application.dto.MemberPage;
import com.guilhermedosantoss.nexus.shared.application.usecase.UseCase;

/**
 * Lists the members of the organization with role and status: the administrative view ({@code
 * ACC-02}, {@code UC-ACC-02}, {@code GOV-25} A).
 *
 * <p>Allowed by {@code MEMBER_LIST} (OWNER, ADMIN and MANAGER); any other role is refused with
 * {@code 403} before the database is read. Listing grants nothing else: a MANAGER sees the list and
 * still cannot change anybody. Active memberships by default; the revoked ones are the removal
 * history, on request.
 */
public interface ListMembersUseCase extends UseCase<ListMembersQuery, MemberPage> {}
