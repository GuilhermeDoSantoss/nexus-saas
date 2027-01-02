package com.guilhermedosantoss.nexus.access.domain.authorization;

import com.guilhermedosantoss.nexus.shared.domain.authorization.AuthorizationDecision;
import com.guilhermedosantoss.nexus.shared.domain.authorization.ResourceFacts;
import java.util.EnumSet;
import java.util.Set;

/**
 * Uma célula da matriz: negada, permitida ou permitida só quando todas as condições listadas valem.
 *
 * <p>É imutável. Uma célula permitida com condições nunca é atendida por omissão: cada condição é
 * conferida contra os fatos da requisição.
 *
 * @param granted se o papel pode chegar a fazer a ação
 * @param conditions as condições que têm de valer todas; vazias numa concessão incondicional
 */
record Rule(boolean granted, Set<Condition> conditions) {

  private static final Rule DENY = new Rule(false, Set.of());
  private static final Rule ALLOW = new Rule(true, Set.of());

  Rule {
    conditions = Set.copyOf(conditions);
    if (!granted && !conditions.isEmpty()) {
      throw new IllegalArgumentException("A denied cell has no conditions");
    }
  }

  static Rule deny() {
    return DENY;
  }

  static Rule allow() {
    return ALLOW;
  }

  static Rule allowIf(Condition first, Condition... more) {
    return new Rule(true, EnumSet.of(first, more));
  }

  AuthorizationDecision decide(ResourceFacts facts) {
    if (!granted) {
      return AuthorizationDecision.DENIED_FOR_ROLE;
    }
    for (Condition condition : conditions) {
      if (!condition.isSatisfiedBy(facts)) {
        return AuthorizationDecision.DENIED_FOR_RESOURCE;
      }
    }
    return AuthorizationDecision.ALLOWED;
  }
}
