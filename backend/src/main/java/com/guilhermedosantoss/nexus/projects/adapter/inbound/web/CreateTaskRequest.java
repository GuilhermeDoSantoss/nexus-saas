package com.guilhermedosantoss.nexus.projects.adapter.inbound.web;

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
    @NotNull @Size(max = 600) String title,
    @Size(max = 8000) String description,
    @Size(max = 64) String assigneeId,
    @Size(max = 32) String dueDate) {}
