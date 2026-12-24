package com.guilhermedosantoss.nexus.organizations.adapter.inbound.web;

import com.guilhermedosantoss.nexus.organizations.application.dto.CreateOrganizationInput;
import com.guilhermedosantoss.nexus.organizations.application.dto.CreatedOrganization;
import com.guilhermedosantoss.nexus.organizations.application.dto.OrganizationDetails;
import com.guilhermedosantoss.nexus.organizations.application.dto.UpdateOrganizationSettingsCommand;
import com.guilhermedosantoss.nexus.organizations.application.usecase.CreateOrganizationUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.GetOrganizationUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.ListMyOrganizationsUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.UpdateOrganizationSettingsUseCase;
import com.guilhermedosantoss.nexus.shared.adapter.inbound.web.VersionPrecondition;
import com.guilhermedosantoss.nexus.shared.application.dto.AuthenticatedIdentity;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.usecase.VersionCondition;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;
import java.net.URI;
import java.util.Locale;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

/**
 * Thin controller of {@link OrganizationAPI}: converts, delegates, translates. The version of an
 * organization travels as an {@code ETag} on reads and as {@code If-Match} on changes; the
 * conversion is {@link VersionPrecondition}'s ({@code API-04}); the evaluation, with its {@code
 * 428}, {@code 400} and {@code 412} answers, is the use case's, after the permission and the
 * membership checks, and its update statement guarantees it. The tag also names the caller's role,
 * the one part of the body that differs by caller.
 *
 * <p>The creator comes from the session through {@code access}; nothing in the body or headers can
 * name another person or an organization identifier. A replay is logged at INFO with the
 * organization identifier only: never the key, the name or the slug.
 */
@RestController
class OrganizationController implements OrganizationAPI {

  private static final Logger LOG = LoggerFactory.getLogger(OrganizationController.class);

  private final CreateOrganizationUseCase createOrganization;
  private final ListMyOrganizationsUseCase listMyOrganizations;
  private final GetOrganizationUseCase getOrganization;
  private final UpdateOrganizationSettingsUseCase updateSettings;

  OrganizationController(
      CreateOrganizationUseCase createOrganization,
      ListMyOrganizationsUseCase listMyOrganizations,
      GetOrganizationUseCase getOrganization,
      UpdateOrganizationSettingsUseCase updateSettings) {
    this.createOrganization = Objects.requireNonNull(createOrganization, "createOrganization");
    this.listMyOrganizations = Objects.requireNonNull(listMyOrganizations, "listMyOrganizations");
    this.getOrganization = Objects.requireNonNull(getOrganization, "getOrganization");
    this.updateSettings = Objects.requireNonNull(updateSettings, "updateSettings");
  }

  @Override
  public ResponseEntity<OrganizationResponse> create(
      AuthenticatedIdentity creator, String idempotencyKey, CreateOrganizationRequest request) {
    CreatedOrganization created =
        createOrganization.execute(
            new CreateOrganizationInput(creator, idempotencyKey, request.name(), request.slug()));
    if (created.replayed()) {
      LOG.info("Organization provisioning replayed for organization {}", created.id());
    }
    return ResponseEntity.created(URI.create(PATH + "/" + created.id()))
        .body(OrganizationResponse.of(created));
  }

  @Override
  public MyOrganizationsResponse listMine(AuthenticatedIdentity person) {
    return MyOrganizationsResponse.of(listMyOrganizations.execute(person));
  }

  @Override
  public ResponseEntity<OrganizationDetailsResponse> get(TenantAccess access) {
    return withVersion(getOrganization.execute(access));
  }

  @Override
  public ResponseEntity<OrganizationDetailsResponse> updateSettings(
      TenantAccess access, String ifMatch, UpdateOrganizationSettingsRequest request) {
    // The tag the caller holds was issued for its own representation, which shows its role: only
    // tags of the role it holds now can match. The use case re-reads that role under lock and
    // evaluates the condition after its own checks.
    VersionCondition condition = VersionPrecondition.condition(ifMatch, variant(access.role()));
    return withVersion(
        updateSettings.execute(
            new UpdateOrganizationSettingsCommand(access, request.name(), condition)));
  }

  private static ResponseEntity<OrganizationDetailsResponse> withVersion(
      OrganizationDetails organization) {
    return ResponseEntity.ok()
        .eTag(VersionPrecondition.entityTag(organization.version(), variant(organization.role())))
        .body(OrganizationDetailsResponse.of(organization));
  }

  /**
   * The part of the representation that differs by caller: the body shows the caller's role, so the
   * strong tag names it too (RFC 9110 section 8.8.1). Two members with different roles see
   * different tags for the same version, and a change of role changes the tag.
   */
  private static String variant(TenantRole role) {
    return role.name().toLowerCase(Locale.ROOT);
  }
}
