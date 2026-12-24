package com.guilhermedosantoss.nexus.organizations.application.usecase;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditRecord;
import com.guilhermedosantoss.nexus.audit.application.usecase.RecordAuditEventUseCase;
import com.guilhermedosantoss.nexus.organizations.application.dto.OrganizationDetails;
import com.guilhermedosantoss.nexus.organizations.application.dto.UpdateOrganizationSettingsCommand;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationRepository;
import com.guilhermedosantoss.nexus.organizations.domain.organization.Organization;
import com.guilhermedosantoss.nexus.organizations.domain.organization.OrganizationName;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantNotFoundException;
import com.guilhermedosantoss.nexus.shared.domain.authorization.Permission;
import com.guilhermedosantoss.nexus.shared.domain.authorization.ResourceFacts;
import java.util.Objects;

/**
 * Default {@link UpdateOrganizationSettingsUseCase}.
 *
 * <p><b>Order, and why.</b>
 *
 * <ol>
 *   <li>Before any connection: the permission matrix ({@code ORGANIZATION_UPDATE_SETTINGS}, the
 *       OWNER only) and the name's own rules. A refused role or an invalid name never touches the
 *       database.
 *   <li>In one read-write tenant transaction, the caller's membership is locked and read again,
 *       with the same statement member administration uses ({@link MemberAdministration}): an OWNER
 *       demoted or removed after the request was resolved is refused ({@code 409} or {@code 404}),
 *       and cannot be demoted until this transaction ends.
 *   <li>The organization is read and the precondition evaluated, only now, after the permission and
 *       the membership: a request refused without it is refused the same way with it (RFC 9110
 *       section 13.2.1). Absent or {@code *}: {@code 428}; invalid: {@code 400}; a version it does
 *       not accept: {@code 412}. A name equal to the current one ends here: nothing to store or
 *       audit.
 *   <li>The name is written with {@code update ... where version = :read}, the version just read
 *       and accepted: if another change committed in between, nothing is written and the answer is
 *       {@code 412}. This statement, not the read before it, is what guarantees that no change is
 *       silently lost.
 *   <li>The audit event {@code organization.renamed}, last. It names the organization, never the
 *       old or the new name. Any failure rolls the whole transaction back.
 * </ol>
 *
 * <p><b>Locks.</b> Membership rows first (the lock statement of member administration), then the
 * organization row by the update. Member administration takes no lock on {@code tenants} beyond the
 * key share of its audit insert, which an update of the name does not conflict with, so the two
 * cannot wait for each other in a cycle.
 */
public final class DefaultUpdateOrganizationSettingsUseCase
    implements UpdateOrganizationSettingsUseCase {

  static final String RENAMED_ACTION = "organization.renamed";
  static final String RESOURCE_TYPE = "organization";

  private final PermissionGuard guard;
  private final TenantTransactionRunner transactions;
  private final OrganizationRepository organizations;
  private final RecordAuditEventUseCase audit;
  private final MemberAdministration administration;

  public DefaultUpdateOrganizationSettingsUseCase(
      PermissionGuard guard,
      TenantTransactionRunner transactions,
      OrganizationRepository organizations,
      MembershipRepository memberships,
      RecordAuditEventUseCase audit) {
    this.guard = Objects.requireNonNull(guard, "guard");
    this.transactions = Objects.requireNonNull(transactions, "transactions");
    this.organizations = Objects.requireNonNull(organizations, "organizations");
    this.audit = Objects.requireNonNull(audit, "audit");
    this.administration = new MemberAdministration(guard, memberships);
  }

  @Override
  public OrganizationDetails execute(UpdateOrganizationSettingsCommand command) {
    Objects.requireNonNull(command, "command");
    TenantAccess access = command.access();
    guard.require(access, Permission.ORGANIZATION_UPDATE_SETTINGS, ResourceFacts.none());
    OrganizationName requested = OrganizationName.of(command.name());
    return transactions.execute(
        access.context(),
        () -> {
          administration.lock(access, access.context().identityId());
          Organization organization =
              organizations
                  .findById(access.context().tenantId())
                  .orElseThrow(TenantNotFoundException::new);
          command
              .condition()
              .requireMatch(organization.version(), StaleOrganizationVersionException::new);
          if (!organization.rename(requested)) {
            return OrganizationViews.details(organization, organization.version(), access.role());
          }
          long version =
              organizations
                  .rename(organization.id(), requested, organization.version())
                  .orElseThrow(StaleOrganizationVersionException::new);
          audit.execute(
              new AuditRecord(
                  access.context(), RENAMED_ACTION, RESOURCE_TYPE, organization.id().toString()));
          return OrganizationViews.details(organization, version, access.role());
        });
  }
}
