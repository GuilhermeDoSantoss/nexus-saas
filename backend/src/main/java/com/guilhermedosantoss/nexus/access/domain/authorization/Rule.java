package com.guilhermedosantoss.nexus.access.domain.authorization;

import com.guilhermedosantoss.nexus.shared.domain.authorization.AuthorizationDecision;
import com.guilhermedosantoss.nexus.shared.domain.authorization.ResourceFacts;
import java.util.EnumSet;
import java.util.Set;

/**
 * One cell of the matrix: denied, allowed, or allowed only when every listed condition holds.
 *
 * <p>Immutable. An allowed cell with conditions is never satisfied by omission: every condition is
 * checked against the facts of the request.
 *
 * @param granted whether the role may perform the action at all
 * @param conditions the conditions that must all hold; empty for an unconditional grant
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
