package com.guilhermedosantoss.nexus.organizations.domain.membership;

/**
 * Se uma membership está em vigor.
 *
 * <p>Só {@link #ACTIVE} concede alguma coisa. {@link #REVOKED} mantém a linha (quem pertencia, com
 * qual papel, até quando) para auditoria e histórico. A máquina de estados aprovada tem exatamente
 * um caminho de volta: aceitar um <em>novo</em> convite reativa a mesma linha, porque a chave é
 * (organização, identidade). Essa passagem pertence à aceitação de convites ({@code ACC-04}, por
 * {@code Membership.rejoin}) e é auditada lá; nada mais sai de {@code REVOKED}, então nada reativa
 * um membro por acidente.
 *
 * <p>Este é o estado do vínculo da pessoa com uma organização, independente do estado da própria
 * organização ({@code OrganizationStatus}, GOV-15) e do da assinatura.
 */
public enum MembershipStatus {
  ACTIVE,
  REVOKED
}
