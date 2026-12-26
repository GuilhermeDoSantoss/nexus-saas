package com.guilhermedosantoss.nexus.projects.adapter.inbound.web;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Body of {@code POST .../projects/{projectId}/tasks} (TSK-02): {@code {"title": "...",
 * "description": "...", "assigneeId": "...", "dueDate": "YYYY-MM-DD"}}. Only the title is required.
 * The sizes here only bound what is read before the domain decides; the rules are the domain's
 * ({@code TaskTitle}, {@code TaskDescription}). Anything else in the body (status, version,
 * creator, project) is ignored: a task is born {@code TODO} in the route's project.
 */
public record CreateTaskRequest(
    @Schema(example = "Revisar textos da home") @NotNull @Size(max = 600) String title,
    @Schema(example = "Conferir ortografia e tom") @Size(max = 8000) String description,
    @Schema(example = "2b6e9f14-8c3a-4d71-b5e2-9a0c1d2e3f4a") @Size(max = 64) String assigneeId,
    @Schema(example = "2027-01-15") @Size(max = 32) String dueDate) {}
