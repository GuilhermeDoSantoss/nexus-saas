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
 * Controller fino de {@link OrganizationAPI}: converte, delega e traduz. A versão de uma
 * organização viaja como {@code ETag} nas leituras e como {@code If-Match} nas mudanças; a
 * conversão é de {@link VersionPrecondition} ({@code API-04}); a avaliação, com as respostas {@code
 * 428}, {@code 400} e {@code 412}, é do caso de uso, depois da permissão e das conferências de
 * membership, e o comando de atualização a garante. A tag também nomeia o papel de quem chama, a
 * única parte do corpo que muda conforme quem lê.
 *
 * <p>Quem cria vem da sessão, por {@code access}; nada no corpo nem nos cabeçalhos pode nomear
 * outra pessoa ou o identificador de uma organização. Uma repetição é registrada em INFO só com o
 * identificador da organização: nunca a chave, o nome ou o slug.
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
    // A tag que quem chama tem foi emitida para a representação dele, que mostra o papel: só as
    // tags do papel que ele tem agora podem corresponder. O caso de uso lê esse papel de novo, sob
    // lock, e avalia a condição depois das próprias conferências.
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
   * A parte da representação que muda conforme quem chama: o corpo mostra o papel, então a tag
   * forte também o nomeia (RFC 9110, seção 8.8.1). Dois membros com papéis diferentes veem tags
   * diferentes para a mesma versão, e uma mudança de papel muda a tag.
   */
  private static String variant(TenantRole role) {
    return role.name().toLowerCase(Locale.ROOT);
  }
}
