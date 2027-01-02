package com.guilhermedosantoss.nexus.projects.adapter.inbound.web;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Corpo de {@code POST .../projects/{projectId}/tasks} (TSK-02): {@code {"title": "...",
 * "description": "...", "assigneeId": "...", "dueDate": "YYYY-MM-DD"}}. Só o título é obrigatório.
 * Os tamanhos daqui só limitam o que é lido antes de o domínio decidir; as regras são dele ({@code
 * TaskTitle}, {@code TaskDescription}). Qualquer outra coisa no corpo (situação, versão, quem
 * criou, projeto) é ignorada: uma tarefa nasce {@code TODO} no projeto da rota.
 */
public record CreateTaskRequest(
    @Schema(example = "Revisar textos da home") @NotNull @Size(max = 600) String title,
    @Schema(example = "Conferir ortografia e tom") @Size(max = 8000) String description,
    @Schema(example = "2b6e9f14-8c3a-4d71-b5e2-9a0c1d2e3f4a") @Size(max = 64) String assigneeId,
    @Schema(example = "2027-01-15") @Size(max = 32) String dueDate) {}
