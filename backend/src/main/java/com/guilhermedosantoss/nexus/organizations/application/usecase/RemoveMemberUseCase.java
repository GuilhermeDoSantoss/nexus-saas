package com.guilhermedosantoss.nexus.organizations.application.usecase;

import com.guilhermedosantoss.nexus.organizations.application.dto.RemoveMemberCommand;
import com.guilhermedosantoss.nexus.shared.application.usecase.UnitUseCase;

/**
 * Removes a member from the organization ({@code ACC-02}, {@code UC-ACC-07}).
 *
 * <p>The membership is revoked, not deleted: the row stays as history and the person loses access
 * from the next request on. The global identity and the person's memberships in other organizations
 * are untouched. OWNER removes anybody; ADMIN removes members that are not OWNER; nobody else
 * removes. The last active OWNER is never removed, also under concurrent requests. The removal and
 * its audit event commit together or not at all.
 */
public interface RemoveMemberUseCase extends UnitUseCase<RemoveMemberCommand> {}
