package com.guilhermedosantoss.nexus.organizations.application.port;

import com.guilhermedosantoss.nexus.organizations.application.dto.InvitationCursor;
import com.guilhermedosantoss.nexus.organizations.domain.invitation.Invitation;
import com.guilhermedosantoss.nexus.organizations.domain.invitation.InvitationEmail;
import com.guilhermedosantoss.nexus.organizations.domain.invitation.InvitationStatus;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * O armazenamento dos convites de uma organização ({@code ACC-03}).
 *
 * <p>Todo método roda dentro da transação de tenant de {@code tenantId} e fica sob a política de
 * Row-Level Security de {@code invitations}: um convite de outra organização nunca é visto, travado
 * ou alterado. O hash do token é gravado uma vez e nunca é lido de volta por esta porta; só a
 * consulta da aceitação ({@code ACC-04}, {@link InvitationTokenLookup}) chega a ele.
 */
public interface InvitationRepository {

  /**
   * Marca como EXPIRED o convite pendente para {@code email} cuja validade terminou em {@code now}
   * ou antes, para um novo convite ao mesmo endereço poder ser gravado na mesma transação. Tem de
   * rodar antes de {@link #add}.
   *
   * @return quantos convites foram marcados (0 ou 1)
   */
  int expirePending(TenantId tenantId, InvitationEmail email, Instant now);

  /**
   * Grava um novo convite pendente com o SHA-256 do token dele.
   *
   * @throws
   *     com.guilhermedosantoss.nexus.organizations.domain.invitation.InvitationAlreadyPendingException
   *     se a organização já tem um convite pendente para o mesmo endereço; quem decide é o índice
   *     único, então dois convites simultâneos terminam em exatamente um
   */
  void add(Invitation invitation, byte[] tokenHash);

  /**
   * Lê e trava ({@code FOR UPDATE}) um convite da organização, para uma revogação ou aceitação
   * simultânea ({@code ACC-04}) esperar e então ver o resultado.
   */
  Optional<Invitation> lock(TenantId tenantId, UUID invitationId);

  /**
   * Lê um convite da organização sem travá-lo, para saber quem o enviou antes de os locks serem
   * pegos na ordem aprovada ({@code ACC-04}). Tudo o que se decide depois é decidido sobre a linha
   * lida de novo por {@link #lock}.
   */
  Optional<Invitation> find(TenantId tenantId, UUID invitationId);

  /**
   * Grava que um convite pendente e travado foi aceito por {@code acceptor} ({@code ACC-04}). O
   * banco só permite isso como a passagem de PENDING para ACCEPTED, com quem aceitou preenchido.
   */
  void markAccepted(TenantId tenantId, UUID invitationId, IdentityId acceptor);

  /** Grava a nova situação de um convite pendente e travado. */
  void changeStatus(TenantId tenantId, UUID invitationId, InvitationStatus status);

  /**
   * Uma página dos convites da organização, do mais recente ao mais antigo, depois de {@code
   * after}.
   *
   * @param limit quantos ler; quem chama pede um a mais do que mostra
   */
  List<Invitation> page(TenantId tenantId, Optional<InvitationCursor> after, int limit);

  /**
   * Revoga, num comando só, os convites pendentes emitidos por {@code issuer} cujo papel não está
   * em {@code stillGrantable} ({@code GOV-33}). Só convites ainda válidos em {@code now} são
   * alterados: um convite cuja validade terminou mantém o significado de vencido que se deduz dela
   * e nunca vira uma revogação administrativa; linhas aceitas, revogadas e vencidas nunca são
   * tocadas.
   *
   * <p>Tem de rodar na transação que tirou a autoridade, depois de a linha de membership de quem
   * emitiu estar travada, para nenhuma aceitação, revogação ou criação desta organização se
   * intercalar.
   *
   * @param stillGrantable os papéis que quem emitiu ainda pode conceder; vazio revoga todos os
   *     pendentes
   * @return os identificadores de fato revogados, em ordem crescente; vazio quando não houve nenhum
   */
  List<UUID> revokePendingIssuedBy(
      TenantId tenantId, IdentityId issuer, Set<MembershipRole> stillGrantable, Instant now);
}
