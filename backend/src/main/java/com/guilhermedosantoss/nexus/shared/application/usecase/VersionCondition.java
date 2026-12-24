package com.guilhermedosantoss.nexus.shared.application.usecase;

import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;

/**
 * The precondition a change was sent with, in the versions it accepts ({@code API-04}, ADR-006).
 * The web adapter builds it from {@code If-Match}; the use case evaluates it with {@link
 * #requireMatch(long, Supplier)}. No HTTP type crosses into the application.
 *
 * <p><b>Why the use case evaluates it, and not the adapter.</b> RFC 9110 section 13.2.1: a server
 * evaluates preconditions after its normal checks, and ignores them when the request would have
 * been refused without them. So a caller the permission matrix refuses gets {@code 403}, and a
 * caller whose membership was revoked gets {@code 404}, whatever {@code If-Match} says. Reading the
 * header early and deciding late keeps that order in every use case that receives this value.
 *
 * <p><b>Guarantee.</b> {@link #requireMatch(long, Supplier)} compares against a version read in the
 * same transaction. It does not, alone, prevent a lost update: the write that follows must apply
 * only to that same version ({@code update ... where version = :read}) and report zero rows as the
 * same failure.
 */
public final class VersionCondition {

  private enum Kind {
    ABSENT,
    WILDCARD,
    INVALID,
    VERSIONS
  }

  private static final VersionCondition ABSENT = new VersionCondition(Kind.ABSENT, Set.of());
  private static final VersionCondition WILDCARD = new VersionCondition(Kind.WILDCARD, Set.of());
  private static final VersionCondition INVALID = new VersionCondition(Kind.INVALID, Set.of());

  private final Kind kind;
  private final Set<Long> versions;

  private VersionCondition(Kind kind, Set<Long> versions) {
    this.kind = kind;
    this.versions = versions;
  }

  /** No precondition was sent. Evaluates to {@code 428}. */
  public static VersionCondition absent() {
    return ABSENT;
  }

  /** The wildcard was sent: valid HTTP that names no version. Evaluates to {@code 428}. */
  public static VersionCondition wildcard() {
    return WILDCARD;
  }

  /** The precondition was not valid syntax. Evaluates to {@code 400}. */
  public static VersionCondition invalid() {
    return INVALID;
  }

  /**
   * The versions the precondition accepts. Empty when it listed only tags that cannot match (weak
   * tags, tags this API did not issue): it then evaluates to the resource's failed precondition.
   */
  public static VersionCondition anyOf(Set<Long> versions) {
    return new VersionCondition(Kind.VERSIONS, Set.copyOf(versions));
  }

  /**
   * Passes when {@code current} is a version this precondition accepts.
   *
   * @param current the version read in the transaction that will write
   * @param stale the resource's failed-precondition error ({@code 412})
   * @throws PreconditionRequiredException if no precondition, or the wildcard, was sent
   * @throws InvalidPreconditionException if the precondition was not valid syntax
   */
  public void requireMatch(long current, Supplier<? extends NexusException> stale) {
    Objects.requireNonNull(stale, "stale");
    switch (kind) {
      case ABSENT -> throw PreconditionRequiredException.missing();
      case WILDCARD -> throw PreconditionRequiredException.wildcard();
      case INVALID -> throw new InvalidPreconditionException();
      case VERSIONS -> {
        if (!versions.contains(current)) {
          throw stale.get();
        }
      }
    }
  }

  @Override
  public boolean equals(Object other) {
    return other instanceof VersionCondition that
        && kind == that.kind
        && versions.equals(that.versions);
  }

  @Override
  public int hashCode() {
    return Objects.hash(kind, versions);
  }

  @Override
  public String toString() {
    return kind == Kind.VERSIONS ? "VersionCondition" + versions : "VersionCondition." + kind;
  }
}
