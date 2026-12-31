package com.guilhermedosantoss.nexus.audit.application.dto;

import java.util.Arrays;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * O catálogo fechado das ações de auditoria (AUD-04): todo evento que a plataforma registra, com o
 * tipo do recurso de que ele trata e o formato exato do identificador desse recurso. Uma capacidade
 * só registra um evento nomeando uma destas constantes, então uma ação nova, um erro de digitação
 * ou um texto livre não chegam à trilha sem uma mudança aqui, que o teste de conformidade da
 * documentação cobra também em {@code docs/architecture/AUDIT.md}.
 *
 * <p>Por que os identificadores são UUIDs (ou um par deles) e mais nada: a trilha é imutável, então
 * qualquer dado pessoal escrito nela nunca poderia ser removido. Um formato que só admite UUIDs
 * gerados mantém de fora nomes, endereços de e-mail, tokens, números de cartão e qualquer outro
 * texto livre, por construção e não por revisão. O banco impõe o mesmo formato ({@code
 * audit_events_resource_id_identifier}), então um caminho que contorne este catálogo também é
 * recusado.
 *
 * <p>Para acrescentar uma ação: criar a constante, acrescentar a linha dela à tabela do catálogo em
 * {@code AUDIT.md} e registrá-la dentro da transação da mudança que ela descreve. Remover ou
 * renomear uma deixaria órfãos os eventos já guardados: nunca faça isso, mantenha a constante
 * antiga.
 */
public enum AuditAction {
  ORGANIZATION_PROVISIONED("organization.provisioned", "organization", IdentifierFormat.UUID),
  ORGANIZATION_RENAMED("organization.renamed", "organization", IdentifierFormat.UUID),
  // Escritas pelo procedimento do operador public.change_organization_status (ORG-04), e não por
  // código Java: estão aqui para que o catálogo, o documento e quem lê a trilha conheçam toda ação
  // que existe. O ator é o identificador do operador da plataforma, e não um membro.
  ORGANIZATION_SUSPENDED("organization.suspended", "organization", IdentifierFormat.UUID),
  ORGANIZATION_REACTIVATED("organization.reactivated", "organization", IdentifierFormat.UUID),
  MEMBERSHIP_ROLE_CHANGED("membership.role_changed", "membership", IdentifierFormat.UUID, true),
  MEMBERSHIP_REMOVED("membership.removed", "membership", IdentifierFormat.UUID),
  INVITATION_CREATED("invitation.created", "invitation", IdentifierFormat.UUID),
  INVITATION_REVOKED("invitation.revoked", "invitation", IdentifierFormat.UUID),
  INVITATION_REVOKED_ON_AUTHORITY_LOSS(
      "invitation.revoked_on_authority_loss", "invitation", IdentifierFormat.UUID),
  INVITATION_ACCEPTED("invitation.accepted", "invitation", IdentifierFormat.UUID),
  PROJECT_CREATED("project.created", "project", IdentifierFormat.UUID),
  PROJECT_UPDATED("project.updated", "project", IdentifierFormat.UUID),
  PROJECT_ARCHIVED("project.archived", "project", IdentifierFormat.UUID),
  PROJECT_MEMBER_ASSIGNED("project.member_assigned", "project_member", IdentifierFormat.UUID_PAIR),
  PROJECT_MEMBER_UNASSIGNED(
      "project.member_unassigned", "project_member", IdentifierFormat.UUID_PAIR),
  TASK_CREATED("task.created", "task", IdentifierFormat.UUID),
  TASK_UPDATED("task.updated", "task", IdentifierFormat.UUID),
  TASK_STATUS_CHANGED("task.status_changed", "task", IdentifierFormat.UUID),
  TASK_COMPLETED("task.completed", "task", IdentifierFormat.UUID),
  TASK_CANCELED("task.canceled", "task", IdentifierFormat.UUID),
  TASK_REOPENED("task.reopened", "task", IdentifierFormat.UUID),
  TASK_ASSIGNED("task.assigned", "task", IdentifierFormat.UUID),
  TASK_UNASSIGNED("task.unassigned", "task", IdentifierFormat.UUID),
  // Financeiras: registradas aqui e nunca listadas pela trilha geral (veja financial()).
  PAYMENT_CREATED("payment.created", "payment", IdentifierFormat.UUID),
  // A cobrança terminou sem comprar nada: o provedor ou o banco a recusou, o provedor a mostra
  // cancelada ou prova que ela nunca foi feita, ou um operador da plataforma constata isso lá, ou
  // trata o dinheiro errado que a mantinha aberta. Nunca porque a organização quis outra (R-20).
  PAYMENT_DECLINED("payment.declined", "payment", IdentifierFormat.UUID),
  PAYMENT_CANCELED("payment.canceled", "payment", IdentifierFormat.UUID),
  PAYMENT_EXPIRED("payment.expired", "payment", IdentifierFormat.UUID),
  PAYMENT_CONFIRMED("payment.confirmed", "payment", IdentifierFormat.UUID),
  // Chegou dinheiro que não compra nada: atrasado, de outro valor, ou de uma segunda compra
  // (GOV-39).
  PAYMENT_DIVERGENCE_DETECTED("payment.divergence_detected", "payment", IdentifierFormat.UUID),
  // O provedor passou a mostrar recusado ou cancelado um pagamento que está confirmado aqui. O
  // pagamento e o plano não mudam: uma pessoa apura o que aconteceu com o dinheiro.
  PAYMENT_CONTRADICTION_DETECTED(
      "payment.contradiction_detected", "payment", IdentifierFormat.UUID),
  // O que uma pessoa fez a respeito de um pagamento (PAY-06, GOV-39). Escritas pelos procedimentos
  // do operador no banco, com o operador da plataforma como ator, como as dos dois estados de uma
  // organização.
  PAYMENT_DIVERGENCE_TREATED("payment.divergence_treated", "payment", IdentifierFormat.UUID),
  PAYMENT_REFUND_RECORDED("payment.refund_recorded", "payment", IdentifierFormat.UUID),
  PAYMENT_CHARGEBACK_RECORDED("payment.chargeback_recorded", "payment", IdentifierFormat.UUID),
  PAYMENT_CHARGE_LOCATED("payment.charge_located", "payment", IdentifierFormat.UUID),
  PAYMENT_CONTRADICTION_DISMISSED(
      "payment.contradiction_dismissed", "payment", IdentifierFormat.UUID),
  // Sobre o plano e não sobre o dinheiro, então a trilha geral a mostra (FR-ENT-08): o recurso é o
  // período, e nunca o pagamento que o comprou.
  SUBSCRIPTION_ACTIVATED("subscription.activated", "subscription", IdentifierFormat.UUID),
  // O período chegou ao fim e a organização voltou ao FREE. Ninguém faz isso: é escrito um momento
  // depois de acontecer (ADR-012, decisão D2).
  SUBSCRIPTION_EXPIRED("subscription.expired", "subscription", IdentifierFormat.UUID),
  // O período terminou antes da hora, porque o dinheiro dele saiu. Também é escrita por um
  // procedimento, e também é mostrada: as pessoas da organização precisam saber que o plano mudou,
  // e não por quê.
  SUBSCRIPTION_SUSPENDED("subscription.suspended", "subscription", IdentifierFormat.UUID);

  /** O tipo de todo evento sobre dinheiro. O tipo, e não cada ação, para que nenhuma o esqueça. */
  public static final String FINANCIAL_RESOURCE_TYPE = "payment";

  /**
   * Os formatos que o identificador de um recurso pode ter. UUIDs canônicos em minúsculas, como
   * {@code UUID.toString()} os escreve: uma só grafia por recurso, então filtrar pelo identificador
   * é exato.
   */
  public enum IdentifierFormat {
    /** Um identificador gerado, como o de todo recurso que não é uma atribuição. */
    UUID("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"),
    /** {@code <project>:<identity>}: uma atribuição, que não tem identificador próprio. */
    UUID_PAIR(
        "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"
            + ":[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");

    private final Pattern shape;

    IdentifierFormat(String regex) {
      this.shape = Pattern.compile(regex);
    }

    /** Se {@code value} é um identificador deste formato; {@code null} nunca é. */
    public boolean accepts(String value) {
      return value != null && shape.matcher(value).matches();
    }
  }

  private final String code;
  private final String resourceType;
  private final IdentifierFormat identifierFormat;
  private final boolean carriesRoles;

  AuditAction(String code, String resourceType, IdentifierFormat identifierFormat) {
    this(code, resourceType, identifierFormat, false);
  }

  AuditAction(
      String code, String resourceType, IdentifierFormat identifierFormat, boolean carriesRoles) {
    this.code = code;
    this.resourceType = resourceType;
    this.identifierFormat = identifierFormat;
    this.carriesRoles = carriesRoles;
  }

  /**
   * O valor guardado em {@code audit_events.action}, por exemplo {@code membership.role_changed}.
   */
  public String code() {
    return code;
  }

  /** O valor guardado em {@code audit_events.resource_type}. */
  public String resourceType() {
    return resourceType;
  }

  public IdentifierFormat identifierFormat() {
    return identifierFormat;
  }

  /** Se o evento traz o papel anterior e o novo; só uma mudança de papel os traz. */
  public boolean carriesRoles() {
    return carriesRoles;
  }

  /**
   * Se o evento é sobre dinheiro. Ele é registrado como qualquer outro, e a trilha geral não o
   * mostra a ninguém: um ADMIN lê essa trilha e não pode ler pagamentos ({@code GOV-25}). Um OWNER
   * vê o que aconteceu com um pagamento no próprio pagamento.
   */
  public boolean financial() {
    return resourceType.equals(FINANCIAL_RESOURCE_TYPE);
  }

  /**
   * O identificador do recurso, conferido com o formato desta ação.
   *
   * @throws IllegalArgumentException quando não é desse formato. A mensagem não repete o valor: um
   *     identificador recusado pode ser exatamente o dado pessoal que esta verificação mantém de
   *     fora, e mensagens chegam ao log
   */
  public String requireIdentifier(String resourceId) {
    Objects.requireNonNull(resourceId, "resourceId");
    if (!identifierFormat.accepts(resourceId)) {
      throw new IllegalArgumentException(
          "The resource identifier of " + code + " must be a " + identifierFormat);
    }
    return resourceId;
  }

  /** A ação guardada como {@code code}, se o catálogo a tiver. */
  public static Optional<AuditAction> ofCode(String code) {
    return Arrays.stream(values()).filter(action -> action.code.equals(code)).findFirst();
  }
}
