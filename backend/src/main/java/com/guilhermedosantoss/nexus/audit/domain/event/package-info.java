/**
 * The business audit trail ({@code AUD-01}): who did what to which resource, in which organization.
 *
 * <p>An audit event is a business fact committed with the change it describes, never a log line.
 * Its vocabulary is closed and its values are identifiers: no free text, so no personal data,
 * request body, token or payment detail can travel through it.
 */
package com.guilhermedosantoss.nexus.audit.domain.event;
