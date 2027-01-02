package com.guilhermedosantoss.nexus.bootstrap.openapi;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditAction;
import com.guilhermedosantoss.nexus.audit.application.dto.AuditActorKind;
import com.guilhermedosantoss.nexus.entitlements.domain.plan.PlanCode;
import com.guilhermedosantoss.nexus.organizations.domain.invitation.InvitationEmail;
import com.guilhermedosantoss.nexus.organizations.domain.invitation.InvitationStatus;
import com.guilhermedosantoss.nexus.organizations.domain.invitation.InvitationToken;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipStatus;
import com.guilhermedosantoss.nexus.organizations.domain.organization.OrganizationName;
import com.guilhermedosantoss.nexus.organizations.domain.organization.OrganizationSlug;
import com.guilhermedosantoss.nexus.organizations.domain.organization.OrganizationStatus;
import com.guilhermedosantoss.nexus.payments.application.dto.DivergentMoney;
import com.guilhermedosantoss.nexus.payments.application.dto.PaymentEnvironment;
import com.guilhermedosantoss.nexus.payments.application.dto.Reversal;
import com.guilhermedosantoss.nexus.payments.domain.payment.CardAuthentication;
import com.guilhermedosantoss.nexus.payments.domain.payment.DivergenceReason;
import com.guilhermedosantoss.nexus.payments.domain.payment.EncryptedCard;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaidPlan;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentMethod;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentStatus;
import com.guilhermedosantoss.nexus.projects.application.dto.ProjectReadScope;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectDescription;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectName;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectStatus;
import com.guilhermedosantoss.nexus.projects.domain.task.TaskDescription;
import com.guilhermedosantoss.nexus.projects.domain.task.TaskStatus;
import com.guilhermedosantoss.nexus.projects.domain.task.TaskTitle;
import com.guilhermedosantoss.nexus.shared.domain.idempotency.IdempotencyKey;
import com.guilhermedosantoss.nexus.shared.domain.money.Money;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.parameters.Parameter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Formas dos documentos do contrato que o gerador não consegue deduzir do código (API-05): com o
 * que um cliente pode contar em uma resposta, e os limites reais de cada campo de requisição.
 *
 * <p>Respostas:
 *
 * <ul>
 *   <li><strong>todo campo é obrigatório</strong>: a aplicação serializa todo componente de um
 *       record de resposta, inclusive {@code null} (a inclusão padrão do Jackson, que a aplicação
 *       não muda), então um campo nunca falta;
 *   <li><strong>os campos que podem ser {@code null} estão listados aqui</strong> ({@link
 *       #NULLABLE}) e são declarados como {@code [type, "null"]}; nenhum outro campo é {@code
 *       null};
 *   <li>formatos pelo significado: identificadores são UUIDs, instantes são data e hora ISO-8601,
 *       um prazo é uma data; e os valores de cada campo enumerado, tirados dos próprios enums do
 *       domínio, para o contrato não se afastar do código.
 * </ul>
 *
 * <p>Requisições: o gerador publica os limites brutos que o Bean Validation aplica antes da
 * normalização (um nome de até 600 caracteres, para o domínio poder responder com o seu próprio
 * código). Um cliente precisa da regra real, então o contrato publica os limites do domínio, lidos
 * das constantes dele: uma requisição dentro deles é aceita, uma fora é recusada com {@code 400}.
 *
 * <p>{@code OpenApiResponseConformanceIntegrationTest} confere respostas reais de toda rota contra
 * estas formas, então um campo que se revela nulo, ou um valor fora do enum ou do formato, falha o
 * build em vez de surpreender um cliente.
 */
// O modelo do swagger expõe os mapas de schemas com um tipo Schema cru; lê-los e editá-los não é
// possível sem tipos crus e conversões não verificadas.
@SuppressWarnings({"rawtypes", "unchecked"})
@Configuration(proxyBeanMethods = false)
class ContractShapesConfiguration {

  private static final String UUID_FORMAT = "uuid";
  private static final String DATE_TIME_FORMAT = "date-time";

  /** Campos que podem ser {@code null}, por schema; cada um com o motivo no record da resposta. */
  static final Map<String, Set<String>> NULLABLE =
      Map.ofEntries(
          // A última página de toda listagem.
          Map.entry("AuditPageResponse", Set.of("nextCursor")),
          Map.entry("CollaboratorPageResponse", Set.of("nextCursor")),
          Map.entry("InvitationPageResponse", Set.of("nextCursor")),
          Map.entry("MemberPageResponse", Set.of("nextCursor")),
          Map.entry("PaymentPageResponse", Set.of("nextCursor")),
          Map.entry("ProjectHistoryPageResponse", Set.of("nextCursor")),
          Map.entry("ProjectMemberPageResponse", Set.of("nextCursor")),
          Map.entry("ProjectPageResponse", Set.of("nextCursor")),
          Map.entry("TaskPageResponse", Set.of("nextCursor")),
          // Conteúdo opcional de projetos e tarefas.
          Map.entry("ProjectResponse", Set.of("description")),
          Map.entry("TaskResponse", Set.of("description", "assigneeId", "dueDate")),
          // Uma pessoa sem nome no provedor de identidade, ou um membro removido.
          Map.entry("CollaboratorResponse", Set.of("displayName")),
          Map.entry("MemberResponse", Set.of("displayName", "revokedAt")),
          Map.entry("SessionResponse", Set.of("displayName")),
          // Papéis só em mudanças de papel; um operador não tem identificador nem nome.
          Map.entry("AuditEventResponse", Set.of("previousRole", "newRole")),
          Map.entry("Actor", Set.of("identityId", "currentDisplayName")),
          // Só quem entra ou sai do projeto é um membro no histórico, e quem não tem nome atual
          // fica só com o identificador.
          Map.entry("ProjectHistoryEvent", Set.of("member")),
          Map.entry("ProjectHistoryActor", Set.of("identityId", "currentDisplayName")),
          Map.entry("ProjectHistoryMember", Set.of("currentDisplayName")),
          // Um papel que não pode ver os colaboradores não é informado de quantos são.
          Map.entry("OrganizationSummaryResponse", Set.of("activeMembers")),
          // Só um Pix que ainda pode ser pago tem código, só um Pix tem prazo, e só um pagamento
          // confirmado tem o instante da confirmação.
          Map.entry("PaymentResponse", Set.of("pixCode", "expiresAt", "confirmedAt")),
          Map.entry("PaymentHistoryEntryResponse", Set.of("expiresAt", "confirmedAt")),
          // Só um meio que usa cartão tem a chave que o cifra.
          Map.entry("PaymentOptionResponse", Set.of("cardPublicKey")),
          Map.entry("PaymentOptionsResponse", Set.of("environment")),
          // Dinheiro que não conferiu não tem desfecho até alguém tratá-lo.
          Map.entry("PaymentDivergence", Set.of("outcome", "treatedAt")),
          // A base FREE não tem período.
          Map.entry("SubscriptionResponse", Set.of("period")));

  /** Campos cujos valores são um conjunto fechado, por schema. */
  static final Map<String, Map<String, List<String>>> ENUMERATED =
      Map.ofEntries(
          Map.entry("AcceptedInvitationResponse", Map.of("role", names(MembershipRole.values()))),
          Map.entry(
              "AuditEventResponse",
              Map.of(
                  // Um evento financeiro nunca está nesta resposta, então os nomes deles não são
                  // prometidos.
                  "action", listed().map(AuditAction::code).toList(),
                  "resourceType",
                      listed().map(AuditAction::resourceType).distinct().sorted().toList(),
                  "previousRole", names(TenantRole.values()),
                  "newRole", names(TenantRole.values()))),
          Map.entry("Actor", Map.of("kind", names(AuditActorKind.values()))),
          Map.entry("ChangedMemberResponse", Map.of("role", names(MembershipRole.values()))),
          Map.entry(
              "CreatedInvitationResponse",
              Map.of(
                  "role", names(MembershipRole.values()),
                  "status", names(InvitationStatus.values()))),
          Map.entry(
              "InvitationResponse",
              Map.of(
                  "role", names(MembershipRole.values()),
                  "status", names(InvitationStatus.values()))),
          Map.entry(
              "MemberResponse",
              Map.of(
                  "role", names(MembershipRole.values()),
                  "status", names(MembershipStatus.values()))),
          Map.entry(
              "MyOrganization",
              Map.of(
                  "role", names(MembershipRole.values()),
                  "status", names(OrganizationStatus.values()))),
          Map.entry(
              "OrganizationDetailsResponse",
              Map.of(
                  "role", names(MembershipRole.values()),
                  "status", names(OrganizationStatus.values()))),
          Map.entry(
              "OrganizationSummaryResponse", Map.of("scope", names(ProjectReadScope.values()))),
          Map.entry(
              "PaymentResponse",
              Map.of(
                  "plan", names(PaidPlan.values()),
                  "method", names(PaymentMethod.values()),
                  "status", names(PaymentStatus.values()),
                  "currency", List.of(Money.BRL.getCurrencyCode()))),
          Map.entry(
              "PaymentHistoryEntryResponse",
              Map.of(
                  "plan", names(PaidPlan.values()),
                  "method", names(PaymentMethod.values()),
                  "status", names(PaymentStatus.values()),
                  "currency", List.of(Money.BRL.getCurrencyCode()))),
          Map.entry("PaymentOptionResponse", Map.of("method", names(PaymentMethod.values()))),
          Map.entry(
              "PaymentOptionsResponse", Map.of("environment", names(PaymentEnvironment.values()))),
          // A moeda é qualquer uma: dinheiro em outra moeda é justamente uma divergência.
          Map.entry(
              "PaymentDivergence",
              Map.of(
                  "reason", names(DivergenceReason.values()),
                  "outcome", names(DivergentMoney.Outcome.values()))),
          Map.entry("PaymentReversal", Map.of("kind", names(Reversal.Kind.values()))),
          Map.entry("ProjectHistoryEvent", Map.of("action", inAProjectHistory())),
          Map.entry("ProjectHistoryActor", Map.of("kind", names(AuditActorKind.values()))),
          Map.entry("ProjectResponse", Map.of("status", names(ProjectStatus.values()))),
          Map.entry("SubscriptionResponse", Map.of("plan", names(PlanCode.values()))),
          Map.entry("TaskResponse", Map.of("status", names(TaskStatus.values()))),
          Map.entry("UsageResponse", Map.of("plan", names(PlanCode.values()))),
          // Requisições.
          Map.entry("ChangeMemberRoleRequest", Map.of("role", names(MembershipRole.values()))),
          Map.entry("CreateInvitationRequest", Map.of("role", names(MembershipRole.values()))),
          Map.entry(
              "CreatePaymentRequest",
              Map.of("plan", names(PaidPlan.values()), "method", names(PaymentMethod.values()))),
          Map.entry("UpdateTaskRequest", Map.of("status", names(TaskStatus.values()))));

  /** Limites reais dos campos de requisição: comprimento mínimo e máximo, do domínio. */
  private static final Map<String, Map<String, int[]>> REQUEST_LENGTHS =
      Map.ofEntries(
          Map.entry(
              "CreateOrganizationRequest",
              Map.of(
                  "name", new int[] {1, OrganizationName.MAXIMUM_LENGTH},
                  "slug",
                      new int[] {
                        OrganizationSlug.MINIMUM_LENGTH, OrganizationSlug.MAXIMUM_LENGTH
                      })),
          Map.entry(
              "UpdateOrganizationSettingsRequest",
              Map.of("name", new int[] {1, OrganizationName.MAXIMUM_LENGTH})),
          Map.entry(
              "CreateProjectRequest",
              Map.of(
                  "name", new int[] {1, ProjectName.MAXIMUM_LENGTH},
                  "description", new int[] {0, ProjectDescription.MAXIMUM_LENGTH})),
          Map.entry(
              "UpdateProjectRequest",
              Map.of(
                  "name", new int[] {1, ProjectName.MAXIMUM_LENGTH},
                  "description", new int[] {0, ProjectDescription.MAXIMUM_LENGTH})),
          Map.entry(
              "CreateTaskRequest",
              Map.of(
                  "title", new int[] {1, TaskTitle.MAXIMUM_LENGTH},
                  "description", new int[] {0, TaskDescription.MAXIMUM_LENGTH})),
          Map.entry(
              "UpdateTaskRequest",
              Map.of(
                  "title", new int[] {1, TaskTitle.MAXIMUM_LENGTH},
                  "description", new int[] {0, TaskDescription.MAXIMUM_LENGTH})),
          Map.entry(
              "CreateInvitationRequest",
              Map.of(
                  "email",
                  new int[] {InvitationEmail.MINIMUM_LENGTH, InvitationEmail.MAXIMUM_LENGTH})),
          Map.entry(
              "EncryptedCardRequest",
              Map.of(
                  "encrypted",
                      new int[] {EncryptedCard.SHORTEST_VALUE, EncryptedCard.LONGEST_VALUE},
                  "holderName", new int[] {1, EncryptedCard.LONGEST_HOLDER},
                  "authenticationId",
                      new int[] {CardAuthentication.LONGEST_ID, CardAuthentication.LONGEST_ID})));

  @Bean
  OpenApiCustomizer contractShapes() {
    return openApi -> {
      Map<String, Schema> schemas = openApi.getComponents().getSchemas();
      for (String name : responseSchemas(openApi)) {
        shapeResponse(name, schemas.get(name));
      }
      shapeRequests(schemas);
      shapeIdempotencyKey(openApi);
    };
  }

  // Todo campo obrigatório, os listados podendo ser nulos, formatos pelo significado, enums do
  // domínio.
  private static void shapeResponse(String name, Schema schema) {
    Map<String, Schema> properties = schema.getProperties();
    if (properties == null) {
      return;
    }
    schema.setRequired(new ArrayList<>(new TreeSet<>(properties.keySet())));
    Set<String> nullable = NULLABLE.getOrDefault(name, Set.of());
    Map<String, List<String>> enumerated = ENUMERATED.getOrDefault(name, Map.of());
    properties.forEach((field, property) -> {
      if (isString(property)) {
        String format = formatOf(field);
        if (format != null && property.getFormat() == null) {
          property.setFormat(format);
        }
        if (enumerated.containsKey(field)) {
          property.setEnum(new ArrayList<>(enumerated.get(field)));
        }
      }
      if (nullable.contains(field)) {
        makeNullable(properties, field, property);
      }
    });
  }

  private static void shapeRequests(Map<String, Schema> schemas) {
    REQUEST_LENGTHS.forEach((name, fields) -> {
      Map<String, Schema> properties = schemas.get(name).getProperties();
      fields.forEach((field, bounds) -> {
        Schema<?> property = properties.get(field);
        property.setMinLength(bounds[0]);
        property.setMaxLength(bounds[1]);
      });
    });
    ENUMERATED.forEach((name, fields) -> {
      if (name.endsWith("Request")) {
        fields.forEach((field, values) ->
            ((Schema) property(schemas, name, field)).setEnum(new ArrayList<>(values)));
      }
    });
    property(schemas, "CreateOrganizationRequest", "slug")
        .setPattern(OrganizationSlug.FORMAT_PATTERN);
    property(schemas, "CreateInvitationRequest", "email").setFormat("email");
    Schema<?> token = property(schemas, "AcceptInvitationRequest", "token");
    token.setMinLength(43);
    token.setMaxLength(43);
    token.setPattern("^" + InvitationToken.SHAPE_PATTERN + "$");
    for (String name : List.of("CreateTaskRequest", "UpdateTaskRequest")) {
      Schema<?> assignee = property(schemas, name, "assigneeId");
      assignee.setFormat(UUID_FORMAT);
      assignee.setMaxLength(null);
      assignee.setMinLength(null);
      Schema<?> dueDate = property(schemas, name, "dueDate");
      dueDate.setFormat("date");
      dueDate.setMaxLength(null);
      dueDate.setMinLength(null);
    }
  }

  // O cabeçalho que criar uma organização e iniciar uma compra exigem: a forma que o domínio aceita
  // (um UUID serve).
  private static void shapeIdempotencyKey(OpenAPI openApi) {
    openApi.getPaths().values().stream()
        .flatMap(path -> path.readOperations().stream())
        .filter(operation -> operation.getParameters() != null)
        .flatMap(operation -> operation.getParameters().stream())
        .filter(parameter -> "Idempotency-Key".equals(parameter.getName()))
        .map(Parameter::getSchema)
        .forEach(schema -> schema.setPattern("^" + IdempotencyKey.FORMAT_PATTERN + "$"));
  }

  /** Os schemas alcançáveis a partir do corpo de uma resposta, inclusive os aninhados. */
  private static Set<String> responseSchemas(OpenAPI openApi) {
    Map<String, Schema> schemas = openApi.getComponents().getSchemas();
    Deque<String> pending = new ArrayDeque<>();
    openApi.getPaths().values().stream()
        .flatMap(path -> path.readOperations().stream())
        .flatMap(operation -> operation.getResponses().values().stream())
        .filter(response -> response.getContent() != null)
        .flatMap(response -> response.getContent().values().stream())
        .map(media -> media.getSchema())
        .forEach(schema -> referencesOf(schema).forEach(pending::add));
    Set<String> reached = new LinkedHashSet<>();
    while (!pending.isEmpty()) {
      String name = pending.pop();
      if (name.equals(OpenApiConfiguration.PROBLEM_SCHEMA) || !reached.add(name)) {
        continue;
      }
      Schema<?> schema = schemas.get(name);
      if (schema.getProperties() != null) {
        schema
            .getProperties()
            .values()
            .forEach(property -> referencesOf(property).forEach(pending::add));
      }
    }
    return reached;
  }

  private static Stream<String> referencesOf(Schema<?> schema) {
    if (schema == null) {
      return Stream.empty();
    }
    Stream<String> own =
        schema.get$ref() == null
            ? Stream.empty()
            : Stream.of(schema.get$ref().substring(schema.get$ref().lastIndexOf('/') + 1));
    return Stream.concat(own, referencesOf(schema.getItems()));
  }

  // Um texto que pode ser nulo vira [string, null]; uma referência a objeto vira anyOf.
  private static void makeNullable(Map<String, Schema> properties, String field, Schema property) {
    if (property.get$ref() != null) {
      Schema reference = new Schema<>().$ref(property.get$ref());
      properties.put(
          field, new Schema<>().anyOf(List.of(reference, new Schema<>().types(Set.of("null")))));
      return;
    }
    Set<String> types = new LinkedHashSet<>(typesOf(property));
    types.add("null");
    property.setTypes(types);
    // O JSON Schema confere o enum à parte: um campo enumerado que pode ser nulo precisa de null
    // entre os valores, senão um null válido falharia na validação.
    if (property.getEnum() != null && !property.getEnum().contains(null)) {
      List<Object> values = new ArrayList<>(property.getEnum());
      values.add(null);
      property.setEnum(values);
    }
  }

  private static String formatOf(String field) {
    // resourceId é um UUID ou um par deles (um participante de projeto), então não tem um formato
    // só.
    if (field.equals("id")
        || (field.endsWith("Id") && !field.equals("resourceId"))
        || field.equals("createdBy")
        || field.equals("invitedBy")) {
      return UUID_FORMAT;
    }
    if (field.endsWith("At") || field.equals("asOf")) {
      return DATE_TIME_FORMAT;
    }
    if (field.equals("dueDate")) {
      return "date";
    }
    if (field.equals("email")) {
      return "email";
    }
    if (field.endsWith("Url")) {
      return "uri";
    }
    return null;
  }

  private static boolean isString(Schema<?> property) {
    return typesOf(property).contains("string");
  }

  private static Set<String> typesOf(Schema<?> property) {
    if (property.getTypes() != null) {
      return property.getTypes();
    }
    return property.getType() == null ? Set.of() : Set.of(property.getType());
  }

  private static Schema<?> property(Map<String, Schema> schemas, String schema, String field) {
    return (Schema<?>) schemas.get(schema).getProperties().get(field);
  }

  /** As ações com que a trilha geral de auditoria pode responder. */
  private static Stream<AuditAction> listed() {
    return Arrays.stream(AuditAction.values()).filter(action -> !action.financial());
  }

  /** As ações que o histórico de um projeto pode contar: as do projeto e as das participações. */
  private static List<String> inAProjectHistory() {
    Set<String> resources =
        Set.of(
            AuditAction.PROJECT_CREATED.resourceType(),
            AuditAction.PROJECT_MEMBER_ASSIGNED.resourceType());
    return Arrays.stream(AuditAction.values())
        .filter(action -> resources.contains(action.resourceType()))
        .map(AuditAction::code)
        .toList();
  }

  private static List<String> names(Enum<?>[] values) {
    return Arrays.stream(values).map(Enum::name).toList();
  }
}
