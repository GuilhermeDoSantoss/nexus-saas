package com.guilhermedosantoss.nexus.shared.application.usecase;

import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;

/**
 * A precondição com que uma mudança foi enviada, nas versões que ela aceita ({@code API-04},
 * ADR-006). O adaptador web a monta a partir de {@code If-Match}; o caso de uso a avalia com {@link
 * #requireMatch(long, Supplier)}. Nenhum tipo de HTTP entra na aplicação.
 *
 * <p><b>Por que quem a avalia é o caso de uso, e não o adaptador.</b> RFC 9110, seção 13.2.1: um
 * servidor avalia as precondições depois das conferências normais e as ignora quando a requisição
 * seria recusada sem elas. Assim, quem a matriz de permissões recusa recebe {@code 403}, e quem
 * teve a membership revogada recebe {@code 404}, diga o que disser o {@code If-Match}. Ler o
 * cabeçalho cedo e decidir tarde mantém essa ordem em todo caso de uso que recebe este valor.
 *
 * <p><b>Garantia.</b> {@link #requireMatch(long, Supplier)} compara com uma versão lida na mesma
 * transação. Sozinho, isso não evita a atualização perdida: a escrita seguinte só pode valer para
 * essa mesma versão ({@code update ... where version = :read}) e tem de tratar zero linhas como a
 * mesma falha.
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

  /** Nenhuma precondição foi enviada. A avaliação dá {@code 428}. */
  public static VersionCondition absent() {
    return ABSENT;
  }

  /** O curinga foi enviado: HTTP válido que não cita versão. A avaliação dá {@code 428}. */
  public static VersionCondition wildcard() {
    return WILDCARD;
  }

  /** A precondição não tinha sintaxe válida. A avaliação dá {@code 400}. */
  public static VersionCondition invalid() {
    return INVALID;
  }

  /**
   * As versões que a precondição aceita. Vazias quando ela só listou etiquetas que não podem ser
   * iguais (fracas, ou que esta API não emitiu): a avaliação dá então a falha de precondição do
   * recurso.
   */
  public static VersionCondition anyOf(Set<Long> versions) {
    return new VersionCondition(Kind.VERSIONS, Set.copyOf(versions));
  }

  /**
   * Passa quando {@code current} é uma versão que esta precondição aceita.
   *
   * @param current a versão lida na transação que vai escrever
   * @param stale o erro de precondição que falhou, próprio do recurso ({@code 412})
   * @throws PreconditionRequiredException se nenhuma precondição foi enviada, ou se foi o curinga
   * @throws InvalidPreconditionException se a precondição não tinha sintaxe válida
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
