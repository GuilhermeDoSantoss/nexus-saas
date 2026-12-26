package com.guilhermedosantoss.nexus.audit.application.dto;

/**
 * Which kind of author an audit event has. Every action of the application is done by an identity
 * of the platform (a member, through the browser API). The lifecycle of an organization (ORG-04) is
 * changed by a platform operator, who is not a member and whose identifier belongs to another
 * namespace; the trail says so instead of passing that identifier off as an identity.
 */
public enum AuditActorKind {
  /** A person's identity of the platform: the identifier resolves to a member and a name. */
  IDENTITY,
  /**
   * A platform operator acting through a runbook. The operator's own identifier is not shown to the
   * organization; the operator team finds it in the organization's lifecycle history.
   */
  PLATFORM_OPERATOR
}
