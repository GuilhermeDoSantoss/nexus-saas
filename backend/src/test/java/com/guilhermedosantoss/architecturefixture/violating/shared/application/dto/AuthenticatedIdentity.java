package com.guilhermedosantoss.architecturefixture.violating.shared.application.dto;

/** Faz as vezes do principal autenticado do núcleo comum. */
public record AuthenticatedIdentity(String issuer, String subject) {}
