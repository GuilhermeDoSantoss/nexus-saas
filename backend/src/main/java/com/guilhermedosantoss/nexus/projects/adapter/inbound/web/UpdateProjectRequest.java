package com.guilhermedosantoss.nexus.projects.adapter.inbound.web;

import com.guilhermedosantoss.nexus.projects.application.dto.FieldChange;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.AssertTrue;
import tools.jackson.databind.JsonNode;

/**
 * O corpo de uma mudança de projeto (PRJ-03): {@code name}, {@code description} ou os dois, como
 * numa mescla de JSON: um campo que não veio mantém o valor; um campo enviado o substitui; e {@code
 * "description": null} retira a descrição. {@code "name": null} é recusado como nome inválido,
 * porque um projeto sempre tem um. Todo outro campo ({@code id}, {@code status}, {@code version},
 * {@code createdBy}, datas) é ignorado: nenhum deles é editável.
 *
 * <p>Os campos são nós de JSON de propósito: o conversor transforma um campo ausente e um campo
 * {@code null} no mesmo valor vazio em qualquer propriedade tipada, e aqui os dois têm de
 * significar coisas diferentes. Um valor de outro tipo de JSON (número, objeto, lista), ou um texto
 * maior que os limites que a criação aceita antes de normalizar (600 e 8000 caracteres), falha na
 * validação ({@code 400 request.validation_failed}) antes de qualquer outra coisa rodar; o domínio
 * então aplica as regras de verdade.
 *
 * @param name o nome pedido, ou {@code null} quando não enviado
 * @param description a descrição pedida, ou {@code null} quando não enviada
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

  /**
   * Os limites brutos de {@link CreateProjectRequest}, para as duas rotas aceitarem a mesma
   * entrada.
   */
  static final int NAME_RAW_LIMIT = 600;

  static final int DESCRIPTION_RAW_LIMIT = 8000;

  /** Um nome enviado é texto ou {@code null}; {@code null} chega à regra do nome e falha nela. */
  // É uma regra de validação, e não um campo do corpo JSON: fica fora do esquema OpenAPI.
  @Schema(hidden = true)
  @AssertTrue(message = "name must be a string of at most 600 characters")
  public boolean isNameTextOrNull() {
    return name == null
        || name.isNull()
        || (name.isString() && name.stringValue().length() <= NAME_RAW_LIMIT);
  }

  /** Uma descrição enviada é texto, ou {@code null} para retirá-la. */
  // É uma regra de validação, e não um campo do corpo JSON: fica fora do esquema OpenAPI.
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
