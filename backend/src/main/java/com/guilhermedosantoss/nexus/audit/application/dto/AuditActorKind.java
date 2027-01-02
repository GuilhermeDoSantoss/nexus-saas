package com.guilhermedosantoss.nexus.audit.application.dto;

/**
 * Que tipo de autor um evento de auditoria tem. O que um membro faz pela API do navegador é feito
 * por uma identidade da plataforma. O ciclo de vida de uma organização (ORG-04) é mudado por um
 * operador da plataforma, que não é membro e cujo identificador é de outro espaço de nomes. A
 * confirmação de um pagamento e o que decorre dela (PAY-04) não são feitos por ninguém: a
 * plataforma perguntou ao provedor e agiu conforme a resposta. A trilha diz qual dos três foi, em
 * vez de apresentar como autor um operador ou a última pessoa envolvida.
 */
public enum AuditActorKind {
  /** A identidade de uma pessoa na plataforma: o identificador leva a um membro e a um nome. */
  IDENTITY,
  /**
   * Um operador da plataforma seguindo um runbook. O identificador dele não é mostrado à
   * organização; a equipe de operação o encontra no histórico do ciclo de vida da organização.
   */
  PLATFORM_OPERATOR,
  /** A própria plataforma, sem ninguém por trás da mudança; não há identificador a mostrar. */
  SYSTEM
}
