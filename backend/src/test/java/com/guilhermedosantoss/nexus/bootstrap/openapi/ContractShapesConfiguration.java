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
import com.guilhermedosantoss.nexus.payments.application.dto.Reversal;
import com.guilhermedosantoss.nexus.payments.domain.payment.DivergenceReason;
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
 * Shapes of the contract's documents that the generator cannot infer from the code (API-05): what a
 * client may rely on in a response, and the real limits of each request field.
 *
 * <p>Responses:
 *
 * <ul>
 *   <li><strong>every field is required</strong>: the application serializes every component of a
 *       response record, {@code null} included (Jackson's default inclusion, which the application
 *       does not change), so a field is never absent;
 *   <li><strong>the fields that can be {@code null} are listed here</strong> ({@link #NULLABLE})
 *       and declared as {@code [type, "null"]}; every other field is never {@code null};
 *   <li>formats by meaning: identifiers are UUIDs, instants are ISO-8601 date-times, a due date is
 *       a date; and the values of every enumerated field, taken from the domain's own enums so the
 *       contract cannot drift from the code.
 * </ul>
 *
 * <p>Requests: the generator publishes the raw bounds Bean Validation applies before normalization
 * (a name up to 600 characters, so the domain can answer with its own code). Clients need the real
 * rule, so the contract publishes the domain's limits, read from the domain's constants: a request
 * within them is accepted, one outside them is refused with {@code 400}.
 *
 * <p>{@code OpenApiResponseConformanceIntegrationTest} checks real responses of every route against
 * these shapes, so a field that turns out nullable, or a value outside its enum or format, fails
 * the build instead of surprising a client.
 */
// The swagger model exposes its maps of schemas with a raw Schema type; reading and editing them
// cannot be done without raw types and unchecked conversions.
@SuppressWarnings({"rawtypes", "unchecked"})
@Configuration(proxyBeanMethods = false)
class ContractShapesConfiguration {

  private static final String UUID_FORMAT = "uuid";
  private static final String DATE_TIME_FORMAT = "date-time";

  /** Fields that may be {@code null}, per schema; each with the reason in the response record. */
  static final Map<String, Set<String>> NULLABLE =
      Map.ofEntries(
          // The last page of every listing.
          Map.entry("AuditPageResponse", Set.of("nextCursor")),
          Map.entry("CollaboratorPageResponse", Set.of("nextCursor")),
          Map.entry("InvitationPageResponse", Set.of("nextCursor")),
          Map.entry("MemberPageResponse", Set.of("nextCursor")),
          Map.entry("PaymentPageResponse", Set.of("nextCursor")),
          Map.entry("ProjectMemberPageResponse", Set.of("nextCursor")),
          Map.entry("ProjectPageResponse", Set.of("nextCursor")),
          Map.entry("TaskPageResponse", Set.of("nextCursor")),
          // Optional content of projects and tasks.
          Map.entry("ProjectResponse", Set.of("description")),
          Map.entry("TaskResponse", Set.of("description", "assigneeId", "dueDate")),
          // A person without a name from the identity provider, or a removed member.
          Map.entry("CollaboratorResponse", Set.of("displayName")),
          Map.entry("MemberResponse", Set.of("displayName", "revokedAt")),
          Map.entry("SessionResponse", Set.of("displayName")),
          // Roles only on role changes; an operator has no identifier or name.
          Map.entry("AuditEventResponse", Set.of("previousRole", "newRole")),
          Map.entry("Actor", Set.of("identityId", "currentDisplayName")),
          // A role that may not see the collaborators is not told how many there are.
          Map.entry("OrganizationSummaryResponse", Set.of("activeMembers")),
          // Only a Pix that can still be paid has a code, only a Pix has a deadline, and only a
          // confirmed payment has the instant of its confirmation.
          Map.entry("PaymentResponse", Set.of("pixCode", "expiresAt", "confirmedAt")),
          Map.entry("PaymentHistoryEntryResponse", Set.of("expiresAt", "confirmedAt")),
          // Money that did not fit has no outcome until somebody deals with it.
          Map.entry("PaymentDivergence", Set.of("outcome", "treatedAt")),
          // The FREE baseline has no period.
          Map.entry("SubscriptionResponse", Set.of("period")));

  /** Fields whose values are a closed set, per schema. */
  static final Map<String, Map<String, List<String>>> ENUMERATED =
      Map.ofEntries(
          Map.entry("AcceptedInvitationResponse", Map.of("role", names(MembershipRole.values()))),
          Map.entry(
              "AuditEventResponse",
              Map.of(
                  // A financial event is never in this answer, so its names are not promised.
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
          // Its currency is any one: money in another currency is precisely a divergence.
          Map.entry(
              "PaymentDivergence",
              Map.of(
                  "reason", names(DivergenceReason.values()),
                  "outcome", names(DivergentMoney.Outcome.values()))),
          Map.entry("PaymentReversal", Map.of("kind", names(Reversal.Kind.values()))),
          Map.entry("ProjectResponse", Map.of("status", names(ProjectStatus.values()))),
          Map.entry("SubscriptionResponse", Map.of("plan", names(PlanCode.values()))),
          Map.entry("TaskResponse", Map.of("status", names(TaskStatus.values()))),
          Map.entry("UsageResponse", Map.of("plan", names(PlanCode.values()))),
          // Requests.
          Map.entry("ChangeMemberRoleRequest", Map.of("role", names(MembershipRole.values()))),
          Map.entry("CreateInvitationRequest", Map.of("role", names(MembershipRole.values()))),
          Map.entry(
              "CreatePaymentRequest",
              Map.of("plan", names(PaidPlan.values()), "method", names(PaymentMethod.values()))),
          Map.entry("UpdateTaskRequest", Map.of("status", names(TaskStatus.values()))));

  /** Real limits of the request fields: minimum and maximum length, from the domain. */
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
                  new int[] {InvitationEmail.MINIMUM_LENGTH, InvitationEmail.MAXIMUM_LENGTH})));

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

  // Every field required, the listed ones nullable, formats by meaning, enums from the domain.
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

  // The header that creating an organization and starting a purchase require: the domain's accepted
  // shape (a UUID fits).
  private static void shapeIdempotencyKey(OpenAPI openApi) {
    openApi.getPaths().values().stream()
        .flatMap(path -> path.readOperations().stream())
        .filter(operation -> operation.getParameters() != null)
        .flatMap(operation -> operation.getParameters().stream())
        .filter(parameter -> "Idempotency-Key".equals(parameter.getName()))
        .map(Parameter::getSchema)
        .forEach(schema -> schema.setPattern("^" + IdempotencyKey.FORMAT_PATTERN + "$"));
  }

  /** The schemas reachable from a response body, nested ones included. */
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

  // A nullable string becomes [string, null]; a nullable object reference becomes anyOf.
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
    // JSON Schema checks enum on its own: a nullable enumerated field needs null among its values,
    // otherwise a valid null would fail validation.
    if (property.getEnum() != null && !property.getEnum().contains(null)) {
      List<Object> values = new ArrayList<>(property.getEnum());
      values.add(null);
      property.setEnum(values);
    }
  }

  private static String formatOf(String field) {
    // resourceId is a UUID or a pair of them (a project member), so it has no single format.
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

  /** The actions that the general audit trail can answer with. */
  private static Stream<AuditAction> listed() {
    return Arrays.stream(AuditAction.values()).filter(action -> !action.financial());
  }

  private static List<String> names(Enum<?>[] values) {
    return Arrays.stream(values).map(Enum::name).toList();
  }
}
