package com.guilhermedosantoss.nexus.shared.adapter.inbound.web;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/**
 * What a cursor was issued for ({@code API-02}). The expected values were computed apart from this
 * code: a cursor that a client already holds must go on being accepted by the next version, so the
 * fingerprint of a scope may not change by accident.
 */
class CursorScopeTest {

  private static final String ORGANIZATION = "4a8b2c6d-1e3f-4a5b-8c7d-9e0f1a2b3c4d";

  @Test
  void theFingerprintOfAScopeIsStable() {
    assertThat(CursorScope.fingerprint(ORGANIZATION)).isEqualTo("5d9eac93cec4aff7");
    assertThat(CursorScope.fingerprint(ORGANIZATION, "DONE", "*")).isEqualTo("7c32a9666a5c0f47");
  }

  @Test
  void eachPartAndItsPlaceCount() {
    assertThat(CursorScope.fingerprint(ORGANIZATION, "DONE", "*"))
        .isNotEqualTo(CursorScope.fingerprint(ORGANIZATION, "*", "DONE"))
        .isNotEqualTo(CursorScope.fingerprint(ORGANIZATION, "DONE"));
  }
}
