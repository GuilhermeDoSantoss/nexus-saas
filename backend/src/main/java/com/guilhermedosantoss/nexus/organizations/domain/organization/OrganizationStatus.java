package com.guilhermedosantoss.nexus.organizations.domain.organization;

/**
 * Se uma organização pode operar na plataforma.
 *
 * <p>Este é o estado da própria organização, e mais nada (decisão GOV-15). É independente, de
 * propósito, dos outros estados que podem impedir alguém de trabalhar:
 *
 * <ul>
 *   <li>uma <b>assinatura</b> suspensa ou vencida (módulo {@code entitlements}) limita o que a
 *       organização pode consumir, e não se ela existe;
 *   <li>uma <b>membership</b> revogada para uma pessoa em uma organização;
 *   <li>uma <b>identidade</b> desativada no provedor de identidade para uma pessoa em todo lugar.
 * </ul>
 *
 * <p>Juntá-los numa situação só faria uma mudança (o fim de um período pago, por exemplo) implicar
 * outra em silêncio (membros sem acesso), e o Blueprint as mantém como decisões separadas. Quem
 * suspende e reativa uma organização é um operador autorizado da plataforma, pela rotina do banco
 * (GOV-21, GOV-35, ORG-04); este tipo só nomeia os estados.
 */
public enum OrganizationStatus {
  /** A organização opera normalmente. Toda organização é criada neste estado. */
  ACTIVE,
  /** A organização está parada como um todo; os dados dela são mantidos. */
  SUSPENDED
}
