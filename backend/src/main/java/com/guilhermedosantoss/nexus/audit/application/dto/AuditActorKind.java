package com.guilhermedosantoss.nexus.audit.application.dto;

/**
 * Which kind of author an audit event has. What a member does through the browser API is done by an
 * identity of the platform. The lifecycle of an organization (ORG-04) is changed by a platform
 * operator, who is not a member and whose identifier belongs to another namespace. The confirmation
 * of a payment and what follows from it (PAY-04) is done by nobody: the platform asked the provider
 * and acted on the answer. The trail says which of the three it was, instead of passing an operator
 * or the last person involved off as the author.
 */
public enum AuditActorKind {
  /** A person's identity of the platform: the identifier resolves to a member and a name. */
  IDENTITY,
  /**
   * A platform operator acting through a runbook. The operator's own identifier is not shown to the
   * organization; the operator team finds it in the organization's lifecycle history.
   */
  PLATFORM_OPERATOR,
  /** The platform itself, with no person behind the change; there is no identifier to show. */
  SYSTEM
}
