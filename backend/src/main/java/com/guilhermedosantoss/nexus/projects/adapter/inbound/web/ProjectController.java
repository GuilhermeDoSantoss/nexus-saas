package com.guilhermedosantoss.nexus.projects.adapter.inbound.web;

import com.guilhermedosantoss.nexus.projects.application.dto.CreateProjectCommand;
import com.guilhermedosantoss.nexus.projects.application.dto.CreatedProject;
import com.guilhermedosantoss.nexus.projects.application.usecase.CreateProjectUseCase;
import com.guilhermedosantoss.nexus.shared.adapter.inbound.web.VersionPrecondition;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import java.net.URI;
import java.util.Objects;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

/**
 * Thin controller of {@link ProjectAPI}: converts, delegates, translates. Authorization, quota and
 * audit are the use case's; nothing here inspects the role.
 */
@RestController
class ProjectController implements ProjectAPI {

  private final CreateProjectUseCase create;

  ProjectController(CreateProjectUseCase create) {
    this.create = Objects.requireNonNull(create, "create");
  }

  @Override
  public ResponseEntity<ProjectResponse> create(TenantAccess access, CreateProjectRequest request) {
    CreatedProject created =
        create.execute(new CreateProjectCommand(access, request.name(), request.description()));
    URI location =
        URI.create(
            PROJECTS_PATH.replace("{tenantId}", access.context().tenantId().toString())
                + "/"
                + created.id());
    return ResponseEntity.created(location)
        .eTag(VersionPrecondition.entityTag(created.version()))
        .body(ProjectResponse.of(created));
  }
}
