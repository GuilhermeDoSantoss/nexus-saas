package io.github.guilhermedosantoss.architecturefixture.compliant.billing.domain;

import java.time.Instant;

/** Plain Java domain type. */
public record Invoice(String number, Instant issuedAt) {}
