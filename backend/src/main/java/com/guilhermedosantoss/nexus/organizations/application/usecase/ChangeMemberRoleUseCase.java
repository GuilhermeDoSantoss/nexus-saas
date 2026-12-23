package com.guilhermedosantoss.nexus.organizations.application.usecase;

import com.guilhermedosantoss.nexus.organizations.application.dto.ChangeMemberRoleCommand;
import com.guilhermedosantoss.nexus.organizations.application.dto.ChangedMember;
import com.guilhermedosantoss.nexus.shared.application.usecase.UseCase;

/**
 * Gives a member another role ({@code ACC-02}, {@code UC-ACC-06}).
 *
 * <p>OWNER changes any member to any role; ADMIN changes members that are not OWNER to any role but
 * OWNER; nobody else changes roles ({@code GOV-16}, {@code GOV-25} C). The organization never stays
 * without an active OWNER, also under concurrent requests. The change and its audit event, with the
 * previous and the new role, commit together or not at all. Asking for the role the member already
 * has changes and records nothing.
 */
public interface ChangeMemberRoleUseCase extends UseCase<ChangeMemberRoleCommand, ChangedMember> {}
