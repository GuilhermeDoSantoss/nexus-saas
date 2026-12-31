package com.guilhermedosantoss.nexus.audit.application.usecase;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditEntry;
import com.guilhermedosantoss.nexus.audit.application.dto.ProjectTrailQuery;
import com.guilhermedosantoss.nexus.shared.application.dto.KeysetSlice;
import com.guilhermedosantoss.nexus.shared.application.usecase.UseCase;

/**
 * Uma página do que a trilha guarda sobre um projeto, do evento mais antigo ao mais novo ({@code
 * PRJ-06}): o que aconteceu com o projeto e quem entrou e saiu dele. Nada sobre tarefas, sobre
 * outro projeto ou sobre dinheiro.
 *
 * <p><b>Não decide quem pode ler.</b> É o contrato pelo qual o módulo {@code projects} lê a trilha,
 * e só ele sabe se a pessoa participa do projeto: quem chama já aplicou a matriz de permissões e
 * conferiu que o projeto existe. Por isso não há rota sobre este caso de uso.
 *
 * <p>Precisa ser chamado dentro da transação de tenant de quem chama; sem ela falha antes de ler. O
 * nome do autor vem vazio, para quem chama preencher em um só lote.
 */
public interface ReadProjectTrailUseCase
    extends UseCase<ProjectTrailQuery, KeysetSlice<AuditEntry>> {}
