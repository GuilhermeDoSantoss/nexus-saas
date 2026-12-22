package com.guilhermedosantoss.architecturefixture.violating.shared.application.dto;

/** Stand-in for the authenticated principal of the shared kernel. */
public record AuthenticatedIdentity(String issuer, String subject) {}
