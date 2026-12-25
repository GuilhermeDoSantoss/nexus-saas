package com.guilhermedosantoss.nexus.projects.domain.project;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

/** The rules a project is born with (PRJ-01): name, description, identifier and initial status. */
class ProjectRulesTest {

  @Test
  void aNameIsNormalizedToOneSpaceBetweenWordsAndNfc() {
    assertThat(ProjectName.of("  Site \t novo\n2027  ").value()).isEqualTo("Site novo 2027");
    // "e" followed by a combining acute accent composes to a single "é".
    assertThat(ProjectName.of("Cafe\u0301").value()).isEqualTo("Café");
  }

  @Test
  void aNameHasOneTo150CharactersCountedAsCodePoints() {
    assertThat(ProjectName.of("x").value()).hasSize(1);
    assertThat(ProjectName.of("a".repeat(150)).value()).hasSize(150);
    // 150 emoji are 300 UTF-16 units but 150 characters.
    assertThat(ProjectName.of("🚀".repeat(150)).value().codePointCount(0, 300)).isEqualTo(150);
    assertThatThrownBy(() -> ProjectName.of("a".repeat(151)))
        .isInstanceOf(InvalidProjectNameException.class);
  }

  @ParameterizedTest
  @NullSource
  @ValueSource(strings = {"", "   ", "Projeto\u0007", "Projeto\u202Eoculto", "\u2066x\u2069"})
  void aNameWithoutTextOrWithInvisibleCharactersIsRefused(String name) {
    assertThatThrownBy(() -> ProjectName.of(name))
        .isInstanceOf(InvalidProjectNameException.class)
        .hasFieldOrPropertyWithValue("code", InvalidProjectNameException.CODE);
  }

  @Test
  void aRefusedNameIsNotEchoed() {
    assertThatThrownBy(() -> ProjectName.of("segredo\u0000")).hasMessageNotContaining("segredo");
  }

  @ParameterizedTest
  @NullSource
  @ValueSource(strings = {"", "  \n\t  "})
  void anAbsentOrBlankDescriptionIsNoDescription(String description) {
    assertThat(ProjectDescription.of(description)).isEmpty();
  }

  @Test
  void aDescriptionKeepsItsParagraphsAndLosesSurroundingWhitespace() {
    assertThat(ProjectDescription.of("  Linha 1\r\n\r\nLinha 2\rLinha 3  ").orElseThrow().value())
        .isEqualTo("Linha 1\n\nLinha 2\nLinha 3");
  }

  @Test
  void aDescriptionHasAtMost2000Characters() {
    assertThat(ProjectDescription.of("d".repeat(2000))).isPresent();
    assertThatThrownBy(() -> ProjectDescription.of("d".repeat(2001)))
        .isInstanceOf(InvalidProjectDescriptionException.class);
  }

  @ParameterizedTest
  @ValueSource(strings = {"tab\tno meio", "sino\u0007", "direcao\u202E", "nulo\u0000"})
  void aDescriptionRefusesControlAndDirectionCharactersButTheLineFeed(String description) {
    assertThatThrownBy(() -> ProjectDescription.of(description))
        .isInstanceOf(InvalidProjectDescriptionException.class)
        .hasFieldOrPropertyWithValue("code", InvalidProjectDescriptionException.CODE);
  }

  @Test
  void aProjectIsBornActiveWithAServerGeneratedVersion4Identifier() {
    TenantId tenant = new TenantId(UUID.randomUUID());
    IdentityId creator = new IdentityId(UUID.randomUUID());
    Project project =
        Project.create(
            tenant, ProjectId.generate(), ProjectName.of("Site"), Optional.empty(), creator);

    assertThat(project.status()).isEqualTo(ProjectStatus.ACTIVE);
    assertThat(project.id().value().version()).isEqualTo(4);
    assertThat(project.tenantId()).isEqualTo(tenant);
    assertThat(project.createdBy()).isEqualTo(creator);
    assertThat(project.description()).isEmpty();
  }

  @Test
  void anIdentifierThatIsNotVersion4IsRefused() {
    UUID timeBased = UUID.fromString("6ba7b810-9dad-11d1-80b4-00c04fd430c8");
    assertThatThrownBy(() -> new ProjectId(timeBased)).isInstanceOf(IllegalArgumentException.class);
  }
}
