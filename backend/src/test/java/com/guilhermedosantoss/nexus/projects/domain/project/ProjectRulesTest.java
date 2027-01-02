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

/**
 * As regras com que um projeto nasce (PRJ-01): nome, descrição, identificador e situação inicial.
 */
class ProjectRulesTest {

  @Test
  void aNameIsNormalizedToOneSpaceBetweenWordsAndNfc() {
    assertThat(ProjectName.of("  Site \t novo\n2027  ").value()).isEqualTo("Site novo 2027");
    // "e" seguido de um acento agudo combinante se compõe num único "é".
    assertThat(ProjectName.of("Cafe\u0301").value()).isEqualTo("Café");
  }

  @Test
  void aNameHasOneTo150CharactersCountedAsCodePoints() {
    assertThat(ProjectName.of("x").value()).hasSize(1);
    assertThat(ProjectName.of("a".repeat(150)).value()).hasSize(150);
    // 150 emojis são 300 unidades UTF-16, mas 150 caracteres.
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
  void aRevisionChangesOnlyTheNameAndTheDescription() {
    Project stored = stored(ProjectStatus.ACTIVE);

    Project revised =
        stored.revise(ProjectName.of("Novo"), ProjectDescription.of("Outra")).orElseThrow();

    assertThat(revised.name().value()).isEqualTo("Novo");
    assertThat(revised.description()).map(ProjectDescription::value).contains("Outra");
    assertThat(revised.id()).isEqualTo(stored.id());
    assertThat(revised.tenantId()).isEqualTo(stored.tenantId());
    assertThat(revised.createdBy()).isEqualTo(stored.createdBy());
    assertThat(revised.status()).isEqualTo(ProjectStatus.ACTIVE);
    assertThat(stored.revise(ProjectName.of("Atual"), Optional.empty()))
        .as("removing the description is a revision")
        .isPresent();
  }

  @Test
  void aRevisionToTheCurrentValuesIsNoRevision() {
    Project stored = stored(ProjectStatus.ACTIVE);

    assertThat(stored.revise(ProjectName.of("  Atual "), ProjectDescription.of(" Antiga ")))
        .isEmpty();
  }

  @Test
  void anArchivedProjectRefusesEveryRevision() {
    Project archived = stored(ProjectStatus.ARCHIVED);

    assertThatThrownBy(
            () -> archived.revise(ProjectName.of("Atual"), ProjectDescription.of("Antiga")))
        .isInstanceOfSatisfying(
            ProjectArchivedException.class,
            refused -> assertThat(refused.code().value()).isEqualTo("project.archived"));
  }

  @Test
  void archivingAnActiveProjectChangesOnlyItsStatus() {
    Project active = stored(ProjectStatus.ACTIVE);

    Project archived = active.archive().orElseThrow();

    assertThat(archived.status()).isEqualTo(ProjectStatus.ARCHIVED);
    assertThat(archived.id()).isEqualTo(active.id());
    assertThat(archived.name()).isEqualTo(active.name());
    assertThat(archived.description()).isEqualTo(active.description());
    assertThat(archived.createdBy()).isEqualTo(active.createdBy());
  }

  @Test
  void archivingAnArchivedProjectIsNoChange() {
    assertThat(stored(ProjectStatus.ARCHIVED).archive()).isEmpty();
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "not-a-uuid",
        "6ba7b810-9dad-11d1-80b4-00c04fd430c8",
        "0F1E2D3C-4B5A-4978-8695-A4B3C2D1E0F9",
        "f1e2d3c-4b5a-4978-8695-a4b3c2d1e0f9",
        ""
      })
  @NullSource
  void onlyACanonicalVersion4TextNamesAProject(String text) {
    assertThat(ProjectId.parse(text)).isEmpty();
  }

  @Test
  void aCanonicalVersion4TextNamesAProject() {
    ProjectId id = ProjectId.generate();
    assertThat(ProjectId.parse(id.toString())).contains(id);
  }

  private static Project stored(ProjectStatus status) {
    return Project.stored(
        new TenantId(UUID.randomUUID()),
        ProjectId.generate(),
        ProjectName.of("Atual"),
        ProjectDescription.of("Antiga"),
        status,
        new IdentityId(UUID.randomUUID()));
  }

  @Test
  void anIdentifierThatIsNotVersion4IsRefused() {
    UUID timeBased = UUID.fromString("6ba7b810-9dad-11d1-80b4-00c04fd430c8");
    assertThatThrownBy(() -> new ProjectId(timeBased)).isInstanceOf(IllegalArgumentException.class);
  }
}
