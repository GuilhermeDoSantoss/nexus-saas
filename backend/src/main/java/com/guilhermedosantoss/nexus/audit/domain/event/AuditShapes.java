package com.guilhermedosantoss.nexus.audit.domain.event;

import java.util.regex.Pattern;

/**
 * The closed shapes of the audit trail's words (AUD-01, AUD-03, AUD-04): an action is lower-case
 * words joined by dots ({@code membership.role_changed}), a resource type one such word, a resource
 * identifier a canonical lower-case UUID or two of them joined by a colon (a pair such as project
 * and participant). One source for the event that is written ({@link AuditEvent}) and for the
 * filters a query accepts, and the same shapes the database constraints enforce ({@code
 * audit_events_resource_id_identifier}): a filter of another shape is refused rather than sent to
 * the database to match nothing. The shapes are what keeps free text, and with it personal data,
 * out of the trail: an e-mail address, for one, cannot be a resource identifier.
 */
public final class AuditShapes {

  private static final Pattern ACTION = Pattern.compile("[a-z][a-z_]*(\\.[a-z][a-z_]*)+");
  private static final Pattern RESOURCE_TYPE = Pattern.compile("[a-z][a-z_]*");
  private static final String UUID = "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}";
  private static final Pattern RESOURCE_ID = Pattern.compile(UUID + "(:" + UUID + ")?");

  static final int MAX_NAME = 64;
  static final int MAX_RESOURCE_ID = 128;

  private AuditShapes() {}

  public static boolean isAction(String value) {
    return matches(value, ACTION, MAX_NAME);
  }

  public static boolean isResourceType(String value) {
    return matches(value, RESOURCE_TYPE, MAX_NAME);
  }

  public static boolean isResourceId(String value) {
    return matches(value, RESOURCE_ID, MAX_RESOURCE_ID);
  }

  private static boolean matches(String value, Pattern shape, int maxLength) {
    return value != null && value.length() <= maxLength && shape.matcher(value).matches();
  }
}
