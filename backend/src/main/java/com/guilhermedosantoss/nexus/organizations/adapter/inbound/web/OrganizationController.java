package com.guilhermedosantoss.nexus.organizations.adapter.inbound.web;

import com.guilhermedosantoss.nexus.organizations.application.dto.CreateOrganizationInput;
import com.guilhermedosantoss.nexus.organizations.application.dto.CreatedOrganization;
import com.guilhermedosantoss.nexus.organizations.application.dto.OrganizationDetails;
import com.guilhermedosantoss.nexus.organizations.application.dto.UpdateOrganizationSettingsCommand;
import com.guilhermedosantoss.nexus.organizations.application.usecase.CreateOrganizationUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.GetOrganizationUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.ListMyOrganizationsUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.StaleOrganizationVersionException;
import com.guilhermedosantoss.nexus.organizations.application.usecase.UpdateOrganizationSettingsUseCase;
import com.guilhermedosantoss.nexus.shared.adapter.inbound.web.VersionPrecondition;
import com.guilhermedosantoss.nexus.shared.application.dto.AuthenticatedIdentity;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import java.net.URI;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

/**
 * Thin controller of {@link OrganizationAPI}: converts, delegates, translates. The version of an
 * organization travels as an {@code ETag} on reads and as {@code If-Match} on changes; the
 * conversion and the 428 and 400 answers are {@link VersionPrecondition}'s ({@code API-04}), and
 * the comparison is the update statement's, through the use case.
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
    long expected =
        VersionPrecondition.expectedVersion(ifMatch, StaleOrganizationVersionException::new);
    return withVersion(
        updateSettings.execute(
            new UpdateOrganizationSettingsCommand(access, request.name(), expected)));
  }

  private static ResponseEntity<OrganizationDetailsResponse> withVersion(
      OrganizationDetails organization) {
    return ResponseEntity.ok()
        .eTag(VersionPrecondition.entityTag(organization.version()))
        .body(OrganizationDetailsResponse.of(organization));
  }
}
