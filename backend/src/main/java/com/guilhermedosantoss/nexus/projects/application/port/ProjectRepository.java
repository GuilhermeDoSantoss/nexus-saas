package com.guilhermedosantoss.nexus.projects.application.port;

import com.guilhermedosantoss.nexus.projects.domain.project.Project;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectStatus;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.time.Instant;

/**
 * O armazenamento dos projetos e de quem participa deles ({@code projects}, {@code
 * project_members}).
 *
 * <p>Todo método roda dentro da transação de tenant de escrita da organização do projeto; o
 * Row-Level Security e as chaves estrangeiras compostas mantêm cada linha nessa organização.
 */
public interface ProjectRepository {

  /**
   * Insere um projeto novo. Situação, versão e datas são os valores padrão do banco: quem chama não
   * pode escolhê-los.
   *
   * @return o que o banco atribuiu
   */
  Stored add(Project project);

  /**
   * Grava que {@code member} participa do projeto. O membro tem de ter uma membership na mesma
   * organização (chave estrangeira); gravar duas vezes falha na chave primária.
   */
  void assignMember(TenantId tenantId, ProjectId projectId, IdentityId member);

  /**
   * O que o banco atribuiu a um projeto novo.
   *
   * @param status a situação gravada
   * @param version a versão gravada
   * @param createdAt a hora do banco na transação
   */
  record Stored(ProjectStatus status, long version, Instant createdAt) {}
}
