package com.guilhermedosantoss.nexus.projects.domain.project;

import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.Objects;
import java.util.Optional;

/**
 * Um projeto de uma organização (PRJ-01, PRJ-03, PRJ-04).
 *
 * <p><b>Invariantes.</b> Um projeto pertence a exatamente uma organização e nunca passa para outra;
 * o identificador dele é gerado pelo servidor; ele é criado {@link ProjectStatus#ACTIVE}, então
 * conta na quota do plano desde o primeiro instante; quem o criou é um membro da mesma organização
 * e nunca muda. A organização vem do contexto autorizado da requisição, nunca do corpo dela. Só o
 * nome e a descrição de um projeto ativo podem ser revistos; o arquivamento é definitivo (não há
 * reativação no escopo), e um projeto arquivado é só de leitura (FR-PRJ-08).
 *
 * <p>A versão e as datas são do banco (versão 0 e a hora da transação na criação; uma a mais e a
 * hora da transação em toda revisão) e não fazem parte deste valor: são lidas de volta quando o
 * projeto é gravado ou revisto.
 */
public final class Project {

  private final TenantId tenantId;
  private final ProjectId id;
  private final ProjectName name;
  private final ProjectDescription description;
  private final ProjectStatus status;
  private final IdentityId createdBy;

  private Project(
      TenantId tenantId,
      ProjectId id,
      ProjectName name,
      ProjectDescription description,
      ProjectStatus status,
      IdentityId createdBy) {
    this.tenantId = Objects.requireNonNull(tenantId, "tenantId");
    this.id = Objects.requireNonNull(id, "id");
    this.name = Objects.requireNonNull(name, "name");
    this.description = description;
    this.status = Objects.requireNonNull(status, "status");
    this.createdBy = Objects.requireNonNull(createdBy, "createdBy");
  }

  /**
   * Um projeto novo e ativo.
   *
   * @param tenantId a organização do contexto autorizado
   * @param id um identificador gerado pelo servidor
   * @param name o nome validado
   * @param description a descrição validada, se houver
   * @param createdBy o membro que o cria
   */
  public static Project create(
      TenantId tenantId,
      ProjectId id,
      ProjectName name,
      Optional<ProjectDescription> description,
      IdentityId createdBy) {
    Objects.requireNonNull(description, "description");
    return new Project(
        tenantId, id, name, description.orElse(null), ProjectStatus.ACTIVE, createdBy);
  }

  /**
   * Um projeto como gravado, lido de volta para ser revisto. Só os adaptadores de persistência
   * montam um: todo valor vem de uma linha que as constraints de {@code projects} já aceitaram.
   */
  public static Project stored(
      TenantId tenantId,
      ProjectId id,
      ProjectName name,
      Optional<ProjectDescription> description,
      ProjectStatus status,
      IdentityId createdBy) {
    Objects.requireNonNull(description, "description");
    return new Project(tenantId, id, name, description.orElse(null), status, createdBy);
  }

  /**
   * Este projeto com {@code name} e {@code description}, ou nada quando os dois são iguais aos
   * atuais: uma edição que não muda nada não é uma revisão, então não avança a versão nem deixa
   * evento de auditoria. Todo o resto (organização, identificador, situação, quem criou) fica como
   * está.
   *
   * @param name o nome que o projeto deve ter
   * @param description a descrição que ele deve ter; vazio para nenhuma
   * @return o projeto revisto, ou vazio quando nada mudaria
   * @throws ProjectArchivedException se o projeto está arquivado, sejam quais forem os valores
   *     pedidos
   */
  public Optional<Project> revise(ProjectName name, Optional<ProjectDescription> description) {
    Objects.requireNonNull(name, "name");
    Objects.requireNonNull(description, "description");
    if (status == ProjectStatus.ARCHIVED) {
      throw new ProjectArchivedException();
    }
    if (this.name.equals(name) && description().equals(description)) {
      return Optional.empty();
    }
    return Optional.of(
        new Project(tenantId, id, name, description.orElse(null), status, createdBy));
  }

  /**
   * Só segue enquanto o projeto está ativo: um projeto arquivado é só de leitura, não recebe
   * participante novo e não perde nenhum a pedido (FR-PRJ-08, PRJ-05).
   *
   * @throws ProjectArchivedException se o projeto está arquivado
   */
  public void requireActive() {
    if (status == ProjectStatus.ARCHIVED) {
      throw new ProjectArchivedException();
    }
  }

  /**
   * Este projeto arquivado, ou nada quando já está: arquivar duas vezes dá no mesmo que arquivar
   * uma (UC-PRJ-06, A1), então a segunda vez não muda nada, não devolve vaga da quota e não deixa
   * evento de auditoria. Todo o resto fica como está.
   */
  public Optional<Project> archive() {
    if (status == ProjectStatus.ARCHIVED) {
      return Optional.empty();
    }
    return Optional.of(
        new Project(tenantId, id, name, description, ProjectStatus.ARCHIVED, createdBy));
  }

  public TenantId tenantId() {
    return tenantId;
  }

  public ProjectId id() {
    return id;
  }

  public ProjectName name() {
    return name;
  }

  public Optional<ProjectDescription> description() {
    return Optional.ofNullable(description);
  }

  public ProjectStatus status() {
    return status;
  }

  public IdentityId createdBy() {
    return createdBy;
  }
}
