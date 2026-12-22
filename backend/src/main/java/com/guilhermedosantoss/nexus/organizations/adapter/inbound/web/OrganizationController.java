package com.guilhermedosantoss.nexus.organizations.adapter.inbound.web;

import com.guilhermedosantoss.nexus.organizations.application.dto.CreateOrganizationInput;
import com.guilhermedosantoss.nexus.organizations.application.dto.CreatedOrganization;
import com.guilhermedosantoss.nexus.organizations.application.usecase.CreateOrganizationUseCase;
import com.guilhermedosantoss.nexus.shared.application.dto.AuthenticatedIdentity;
import java.net.URI;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

/**
 * Thin controller of {@link OrganizationAPI}: converts, delegates, translates.
 *
 * <p>The creator comes from the session through {@code access}; nothing in the body or headers can
 * name another person or an organization identifier. A replay is logged at INFO with the
 * organization identifier only: never the key, the name or the slug.
 */
@RestController
class OrganizationController implements OrganizationAPI {

  private static final Logger LOG = LoggerFactory.getLogger(OrganizationController.class);

  private final CreateOrganizationUseCase createOrganization;

  OrganizationController(CreateOrganizationUseCase createOrganization) {
    this.createOrganization = Objects.requireNonNull(createOrganization, "createOrganization");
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
}
