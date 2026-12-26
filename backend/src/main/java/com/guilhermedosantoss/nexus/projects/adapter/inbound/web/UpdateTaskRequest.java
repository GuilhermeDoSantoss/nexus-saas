package com.guilhermedosantoss.nexus.projects.adapter.inbound.web;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.AssertTrue;
import tools.jackson.databind.JsonNode;

/**
 * The body of a task change (TSK-03): any of {@code title}, {@code description}, {@code status},
 * {@code assigneeId} and {@code dueDate}, as in a JSON merge. A field left out keeps its value; a
 * field sent replaces it; {@code null} removes the description, the assignee or the due date, and
 * is refused for the title (a task always has one) and for the status. Every other field ({@code
 * id}, {@code projectId}, {@code version}, {@code createdBy}, dates) is ignored.
 *
 * <p>The fields are JSON nodes for the reason given in {@link UpdateProjectRequest}: an absent
 * field and a {@code null} one must mean different things. A value that is not text (or {@code
 * null}), or text longer than the raw bounds of {@link CreateTaskRequest}, fails validation ({@code
 * 400 request.validation_failed}) before anything else runs.
 */
public record UpdateTaskRequest(
    @Schema(
            implementation = String.class,
            types = "string",
            description = "Novo título; ausente mantém",
            example = "Revisar textos da home")
        JsonNode title,
    @Schema(
            implementation = String.class,
            types = {"string", "null"},
            description = "Nova descrição; `null` remove, ausente mantém")
        JsonNode description,
    @Schema(
            implementation = String.class,
            types = "string",
            description = "Novo estado: TODO, IN_PROGRESS, BLOCKED, DONE ou CANCELED",
            example = "IN_PROGRESS")
        JsonNode status,
    @Schema(
            implementation = String.class,
            types = {"string", "null"},
            description = "Novo responsável (participante, nunca VIEWER); `null` desatribui",
            example = "2b6e9f14-8c3a-4d71-b5e2-9a0c1d2e3f4a")
        JsonNode assigneeId,
    @Schema(
            implementation = String.class,
            types = {"string", "null"},
            description = "Novo prazo `AAAA-MM-DD`; `null` remove",
            example = "2027-01-15")
        JsonNode dueDate) {

  static final int TITLE_RAW_LIMIT = 600;
  static final int DESCRIPTION_RAW_LIMIT = 8000;
  static final int IDENTIFIER_RAW_LIMIT = 64;
  static final int STATUS_RAW_LIMIT = 32;
  static final int DATE_RAW_LIMIT = 32;

  // A validation rule, not a field of the JSON body: kept out of the OpenAPI schema.
  @Schema(hidden = true)
  @AssertTrue(message = "title must be a string of at most 600 characters")
  public boolean isTitleTextOrNull() {
    return textOrNull(title, TITLE_RAW_LIMIT);
  }

  // A validation rule, not a field of the JSON body: kept out of the OpenAPI schema.
  @Schema(hidden = true)
  @AssertTrue(message = "description must be a string of at most 8000 characters, or null")
  public boolean isDescriptionTextOrNull() {
    return textOrNull(description, DESCRIPTION_RAW_LIMIT);
  }

  // A validation rule, not a field of the JSON body: kept out of the OpenAPI schema.
  @Schema(hidden = true)
  @AssertTrue(message = "status must be a string of at most 32 characters")
  public boolean isStatusTextOrNull() {
    return textOrNull(status, STATUS_RAW_LIMIT);
  }

  // A validation rule, not a field of the JSON body: kept out of the OpenAPI schema.
  @Schema(hidden = true)
  @AssertTrue(message = "assigneeId must be a string of at most 64 characters, or null")
  public boolean isAssigneeTextOrNull() {
    return textOrNull(assigneeId, IDENTIFIER_RAW_LIMIT);
  }

  // A validation rule, not a field of the JSON body: kept out of the OpenAPI schema.
  @Schema(hidden = true)
  @AssertTrue(message = "dueDate must be a string of at most 32 characters, or null")
  public boolean isDueDateTextOrNull() {
    return textOrNull(dueDate, DATE_RAW_LIMIT);
  }

  private static boolean textOrNull(JsonNode node, int limit) {
    return node == null
        || node.isNull()
        || (node.isString() && node.stringValue().length() <= limit);
  }
}
