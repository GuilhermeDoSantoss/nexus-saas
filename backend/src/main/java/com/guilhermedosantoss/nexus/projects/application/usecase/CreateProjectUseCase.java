package com.guilhermedosantoss.nexus.projects.application.usecase;

import com.guilhermedosantoss.nexus.projects.application.dto.CreateProjectCommand;
import com.guilhermedosantoss.nexus.projects.application.dto.CreatedProject;
import com.guilhermedosantoss.nexus.shared.application.usecase.UseCase;

/**
 * Cria um projeto dentro da quota do plano da organização (PRJ-01, ENT-02, FR-PRJ-01).
 *
 * <p>É permitido a OWNER, ADMIN e MANAGER pela matriz de permissões ({@code PROJECT_CREATE}). O
 * projeto, a vaga da quota, a participação de quem cria e o evento de auditoria são gravados numa
 * transação de tenant: todos existem, ou nenhum existe.
 *
 * <p><b>Resultados.</b> {@code 403 authorization.permission_denied} para um papel sem a permissão,
 * inclusive um perdido durante a requisição; {@code 404 tenant.not_found} quando a membership foi
 * revogada durante a requisição; {@code 400 project.invalid_name} ou {@code
 * project.invalid_description}; {@code 409 entitlements.quota_exceeded} no limite do plano; {@code
 * 503} quando a linha da quota continua travada além do limite de espera ou o banco está
 * indisponível.
 *
 * <p>Não é idempotente: duas requisições iguais criam dois projetos, cada um com a vaga dele.
 * Nenhum contrato pede ainda uma chave de criação; as alternativas estão registradas no checklist.
 */
public interface CreateProjectUseCase extends UseCase<CreateProjectCommand, CreatedProject> {}
