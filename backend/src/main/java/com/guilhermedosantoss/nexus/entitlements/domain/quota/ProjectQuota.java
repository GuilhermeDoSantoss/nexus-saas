package com.guilhermedosantoss.nexus.entitlements.domain.quota;

/**
 * Os projetos ativos de uma organização diante do limite do plano em vigor.
 *
 * <p>A regra é "menos que o limite deixa lugar para mais um": com limite de 5, a sexta criação é
 * recusada. Uma organização acima do limite (um período PRO que terminou com mais projetos ativos
 * do que o FREE permite) é recusada do mesmo jeito; nada do que ela tem é tocado (FR-ENT-07).
 *
 * @param activeProjects projetos ativos agora, como lidos sob o lock da reserva
 * @param limit o limite de projetos ativos do plano em vigor
 */
public record ProjectQuota(int activeProjects, int limit) {

  public ProjectQuota {
    if (activeProjects < 0) {
      throw new IllegalArgumentException("Active projects are never negative");
    }
    if (limit <= 0) {
      throw new IllegalArgumentException("A plan must allow at least one active project");
    }
  }

  /**
   * Se a organização tem mais projetos ativos do que o plano permite (ADR-012): é o que um período
   * PRO que terminou deixa para trás. Nada é arquivado ou removido por isso; só significa que a
   * criação continua recusada até um arquivamento trazer a contagem para baixo do limite, ou um
   * novo período elevá-lo. Estar exatamente no limite é estar cheio, não acima.
   */
  public boolean isOverLimit() {
    return activeProjects > limit;
  }

  /** Quantos projetos ainda cabem antes do limite; zero quando está cheio ou acima. */
  public int slotsLeft() {
    return Math.max(0, limit - activeProjects);
  }

  /**
   * Só prossegue se mais um projeto ativo couber.
   *
   * @throws ProjectQuotaExceededException se a organização está no limite ou acima dele
   */
  public void requireRoomForOneMore() {
    if (activeProjects >= limit) {
      throw new ProjectQuotaExceededException();
    }
  }
}
