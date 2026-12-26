package com.guilhermedosantoss.nexus.projects.adapter.inbound.web;

import com.guilhermedosantoss.nexus.projects.application.dto.FieldChange;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.AssertTrue;
import tools.jackson.databind.JsonNode;

/**
 * The body of a project change (PRJ-03): any of {@code name} and {@code description}, as in a JSON
 * merge: a field left out keeps its value, a field sent replaces it, and {@code "description":
 * null} removes the description. {@code "name": null} is refused as an invalid name, because a
 * project always has one. Every other field ({@code id}, {@code status}, {@code version}, {@code
 * createdBy}, dates) is ignored: none of them is editable.
 *
 * <p>The fields are JSON nodes on purpose: the mapper turns an absent field and a {@code null}
 * field into the same empty value for any typed property, and those two must mean different things
 * here. A value of another JSON type (a number, an object, a list), or text longer than the bounds
 * the creation accepts before normalizing (600 and 8000 characters), fails validation ({@code 400
 * request.validation_failed}) before anything else runs; the domain then applies the real rules.
 *
 * @param name the requested name, or {@code null} when not sent
 * @param description the requested description, or {@code null} when not sent
 */
public record UpdateProjectRequest(
    @Schema(
            implementation = String.class,
            types = "string",
            description = "Novo nome; ausente mantém o atual",
            example = "Lançamento do site")
        JsonNode name,
    @Schema(
            implementation = String.class,
            types = {"string", "null"},
            description = "Nova descrição; `null` remove, ausente mantém",
            example = "Nova versão do site institucional")
        JsonNode description) {

  /** The raw bounds of {@link CreateProjectRequest}, so both routes accept the same input. */
  static final int NAME_RAW_LIMIT = 600;

  static final int DESCRIPTION_RAW_LIMIT = 8000;

  /**
   * A name, when sent, is text or {@code null}; {@code null} reaches the name rule and fails it.
   */
  // A validation rule, not a field of the JSON body: kept out of the OpenAPI schema.
  @Schema(hidden = true)
  @AssertTrue(message = "name must be a string of at most 600 characters")
  public boolean isNameTextOrNull() {
    return name == null
        || name.isNull()
        || (name.isString() && name.stringValue().length() <= NAME_RAW_LIMIT);
  }

  /** A description, when sent, is text, or {@code null} to remove it. */
  // A validation rule, not a field of the JSON body: kept out of the OpenAPI schema.
  @Schema(hidden = true)
  @AssertTrue(message = "description must be a string of at most 8000 characters, or null")
  public boolean isDescriptionTextOrNull() {
    return description == null
        || description.isNull()
        || (description.isString() && description.stringValue().length() <= DESCRIPTION_RAW_LIMIT);
  }

  FieldChange<String> nameChange() {
    if (name == null) {
      return FieldChange.keep();
    }
    return FieldChange.to(name.isNull() ? null : name.stringValue());
  }

  FieldChange<String> descriptionChange() {
    if (description == null) {
      return FieldChange.keep();
    }
    return FieldChange.to(description.isNull() ? null : description.stringValue());
  }
}
