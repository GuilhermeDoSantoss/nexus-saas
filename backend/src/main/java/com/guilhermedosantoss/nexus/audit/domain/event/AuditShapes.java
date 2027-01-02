package com.guilhermedosantoss.nexus.audit.domain.event;

import java.util.regex.Pattern;

/**
 * As formas fechadas das palavras da trilha de auditoria (AUD-01, AUD-03, AUD-04): uma ação são
 * palavras minúsculas ligadas por pontos ({@code membership.role_changed}); um tipo de recurso, uma
 * dessas palavras; um identificador de recurso, um UUID canônico em minúsculas ou dois deles
 * ligados por dois-pontos (um par, como projeto e participante). É uma fonte só para o evento que é
 * gravado ({@link AuditEvent}) e para os filtros que uma consulta aceita, e são as mesmas formas
 * que as constraints do banco impõem ({@code audit_events_resource_id_identifier}): um filtro com
 * outra forma é recusado, em vez de ir ao banco para não encontrar nada. São elas que mantêm texto
 * livre, e com ele dados pessoais, fora da trilha: um endereço de e-mail, por exemplo, não pode ser
 * um identificador de recurso.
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
