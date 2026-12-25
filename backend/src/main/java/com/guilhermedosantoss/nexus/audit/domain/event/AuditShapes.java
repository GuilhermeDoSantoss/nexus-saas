package com.guilhermedosantoss.nexus.audit.domain.event;

import java.util.regex.Pattern;

/**
 * The closed shapes of the audit trail's words (AUD-01, AUD-03): an action is lower-case words
 * joined by dots ({@code membership.role_changed}), a resource type one such word, a resource
 * identifier a bounded token without spaces. One source for the event that is written ({@link
 * AuditEvent}), for the filters a query accepts, and for the database constraints, which say the
 * same. The shapes are what keeps free text, and with it personal data, out of the trail: an e-mail
 * address, for one, cannot be a resource identifier ({@code @} is not allowed).
 */
public final class AuditShapes {

  private static final Pattern ACTION = Pattern.compile("[a-z][a-z_]*(\\.[a-z][a-z_]*)+");
  private static final Pattern RESOURCE_TYPE = Pattern.compile("[a-z][a-z_]*");
  private static final Pattern RESOURCE_ID = Pattern.compile("[A-Za-z0-9._:-]+");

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
