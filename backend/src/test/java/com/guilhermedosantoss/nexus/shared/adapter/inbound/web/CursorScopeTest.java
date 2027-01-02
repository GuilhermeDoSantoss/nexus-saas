package com.guilhermedosantoss.nexus.shared.adapter.inbound.web;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/**
 * Para o que um cursor foi emitido ({@code API-02}). Os valores esperados foram calculados à parte
 * deste código: um cursor que um cliente já tem precisa continuar sendo aceito pela versão
 * seguinte, então a impressão digital de um escopo não pode mudar por acidente.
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
