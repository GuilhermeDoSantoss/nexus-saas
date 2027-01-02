package com.guilhermedosantoss.nexus.organizations.domain.invitation;

import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.UUID;

/**
 * Um convite para entrar numa organização com um papel ({@code ACC-03}).
 *
 * <p>Invariantes: pertence a uma organização e a um destinatário; a validade é de {@link #VALIDITY}
 * a partir da criação (GOV-28); está vencido a partir do instante exato {@code expiresAt}, diga o
 * que disser a situação gravada ({@link #effectiveStatus(Instant)}); só um convite pendente e
 * dentro da validade pode ser revogado ou aceito. Um convite não concede nada: é a aceitação
 * ({@code ACC-04}) que cria uma membership.
 *
 * <p>A hora vem do relógio de quem chama, nunca do da máquina: a mesma regra é avaliada do mesmo
 * jeito em produção e nos testes, e sem fuso horário.
 */
public final class Invitation {

  /** Por quanto tempo um convite vale (GOV-28, decidida em 2026-12-23). */
  public static final Duration VALIDITY = Duration.ofDays(7);

  private final TenantId tenantId;
  private final UUID id;
  private final InvitationEmail email;
  private final MembershipRole role;
  private final IdentityId invitedBy;
  private final Instant createdAt;
  private final Instant expiresAt;
  private final InvitationStatus status;

  private Invitation(
      TenantId tenantId,
      UUID id,
      InvitationEmail email,
      MembershipRole role,
      IdentityId invitedBy,
      Instant createdAt,
      Instant expiresAt,
      InvitationStatus status) {
    this.tenantId = Objects.requireNonNull(tenantId, "tenantId");
    this.id = Objects.requireNonNull(id, "id");
    this.email = Objects.requireNonNull(email, "email");
    this.role = Objects.requireNonNull(role, "role");
    this.invitedBy = Objects.requireNonNull(invitedBy, "invitedBy");
    this.createdAt = Objects.requireNonNull(createdAt, "createdAt");
    this.expiresAt = Objects.requireNonNull(expiresAt, "expiresAt");
    this.status = Objects.requireNonNull(status, "status");
  }

  /**
   * Um convite novo e pendente criado em {@code now}, válido por {@link #VALIDITY}. O instante é
   * truncado em microssegundos, a precisão que o banco grava, para o convite devolvido ser igual ao
   * lido depois.
   */
  public static Invitation issue(
      TenantId tenantId,
      InvitationEmail email,
      MembershipRole role,
      IdentityId invitedBy,
      Instant now) {
    Instant createdAt = now.truncatedTo(ChronoUnit.MICROS);
    return new Invitation(
        tenantId,
        UUID.randomUUID(),
        email,
        role,
        invitedBy,
        createdAt,
        createdAt.plus(VALIDITY),
        InvitationStatus.PENDING);
  }

  /** Um convite como gravado. */
  public static Invitation restore(
      TenantId tenantId,
      UUID id,
      InvitationEmail email,
      MembershipRole role,
      IdentityId invitedBy,
      Instant createdAt,
      Instant expiresAt,
      InvitationStatus status) {
    return new Invitation(tenantId, id, email, role, invitedBy, createdAt, expiresAt, status);
  }

  /** Se ele já passou da validade em {@code now}: a partir do instante exato {@code expiresAt}. */
  public boolean isExpiredAt(Instant now) {
    return !now.isBefore(expiresAt);
  }

  /**
   * A situação que quem lê deve ver em {@code now}: um convite pendente depois da validade está
   * vencido.
   */
  public InvitationStatus effectiveStatus(Instant now) {
    return status == InvitationStatus.PENDING && isExpiredAt(now)
        ? InvitationStatus.EXPIRED
        : status;
  }

  /**
   * Confere que ele pode ser revogado em {@code now}: pendente e não vencido.
   *
   * @throws InvitationNotPendingException em qualquer outro caso
   */
  public void requireRevocableAt(Instant now) {
    if (effectiveStatus(now) != InvitationStatus.PENDING) {
      throw new InvitationNotPendingException();
    }
  }

  /**
   * Confere que ele pode ser aceito em {@code now}: pendente e não vencido ({@code ACC-04}); a
   * mesma condição da revogação, que deixa de valer a partir do instante exato do vencimento.
   *
   * @throws InvitationNotPendingException em qualquer outro caso
   */
  public void requireAcceptableAt(Instant now) {
    requireRevocableAt(now);
  }

  public TenantId tenantId() {
    return tenantId;
  }

  public UUID id() {
    return id;
  }

  public InvitationEmail email() {
    return email;
  }

  public MembershipRole role() {
    return role;
  }

  public IdentityId invitedBy() {
    return invitedBy;
  }

  public Instant createdAt() {
    return createdAt;
  }

  public Instant expiresAt() {
    return expiresAt;
  }

  public InvitationStatus status() {
    return status;
  }
}
