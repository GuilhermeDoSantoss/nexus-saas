package com.guilhermedosantoss.nexus.organizations.adapter.inbound.web;

import com.guilhermedosantoss.nexus.organizations.application.dto.ChangeMemberRoleCommand;
import com.guilhermedosantoss.nexus.organizations.application.dto.ListCollaboratorsQuery;
import com.guilhermedosantoss.nexus.organizations.application.dto.ListMembersQuery;
import com.guilhermedosantoss.nexus.organizations.application.dto.RemoveMemberCommand;
import com.guilhermedosantoss.nexus.organizations.application.usecase.ChangeMemberRoleUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.ListCollaboratorsUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.ListMembersUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.RemoveMemberUseCase;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.shared.application.dto.PageRequest;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import java.util.Objects;
import java.util.Optional;
import org.springframework.web.bind.annotation.RestController;

/**
 * Thin controller of {@link MemberAPI}: converts, delegates, translates.
 *
 * <p>The organization and the caller's role come only from the resolved {@link TenantAccess}; the
 * request names the member acted upon and, for a role change, the role requested, and nothing else
 * is read from it. Who may do what, and the last-OWNER rule, are decided by the use cases.
 */
@RestController
class MemberController implements MemberAPI {

  private final ListMembersUseCase listMembers;
  private final ListCollaboratorsUseCase listCollaborators;
  private final ChangeMemberRoleUseCase changeRole;
  private final RemoveMemberUseCase remove;

  MemberController(
      ListMembersUseCase listMembers,
      ListCollaboratorsUseCase listCollaborators,
      ChangeMemberRoleUseCase changeRole,
      RemoveMemberUseCase remove) {
    this.listMembers = Objects.requireNonNull(listMembers, "listMembers");
    this.listCollaborators = Objects.requireNonNull(listCollaborators, "listCollaborators");
    this.changeRole = Objects.requireNonNull(changeRole, "changeRole");
    this.remove = Objects.requireNonNull(remove, "remove");
  }

  @Override
  public MemberPageResponse listMembers(
      TenantAccess access, MemberStatusParameter status, int limit, String cursor) {
    return MemberPageResponse.of(
        status.toStatus(),
        listMembers.execute(
            new ListMembersQuery(
                access,
                status.toStatus(),
                new PageRequest<>(
                    cursor == null
                        ? Optional.empty()
                        : Optional.of(MemberCursor.decodeMember(status.toStatus(), cursor)),
                    limit))));
  }

  @Override
  public CollaboratorPageResponse listCollaborators(TenantAccess access, int limit, String cursor) {
    return CollaboratorPageResponse.of(
        listCollaborators.execute(
            new ListCollaboratorsQuery(
                access,
                new PageRequest<>(
                    cursor == null
                        ? Optional.empty()
                        : Optional.of(MemberCursor.decodeCollaborator(cursor)),
                    limit))));
  }

  @Override
  public ChangedMemberResponse changeRole(
      TenantAccess access, String identityId, ChangeMemberRoleRequest request) {
    return ChangedMemberResponse.of(
        changeRole.execute(
            new ChangeMemberRoleCommand(
                access, IdentityId.parse(identityId), MembershipRole.parse(request.role()))));
  }

  @Override
  public void remove(TenantAccess access, String identityId) {
    remove.execute(new RemoveMemberCommand(access, IdentityId.parse(identityId)));
  }
}
