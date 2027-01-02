package com.guilhermedosantoss.nexus.shared.domain.error;

/**
 * Que tipo de falha aconteceu, do ponto de vista de quem chama e sem depender de transporte.
 *
 * <p>A categoria responde a "o que quem chama pode fazer a respeito?". A raiz de composição mapeia
 * cada uma para exatamente um status HTTP; um caso de uso nunca escolhe um status. Acrescentar uma
 * constante aqui muda o contrato público e exige atualizar esse mapeamento e o catálogo de erros, e
 * por isso o conjunto é pequeno e fechado.
 */
public enum ErrorCategory {

  /**
   * Um valor enviado não pode ser aceito pelo modelo (identificador malformado, valor fora da
   * faixa). Enviar a mesma requisição de novo não pode dar certo.
   */
  INVALID_INPUT,

  /**
   * Quem chama está autenticado, mas não pode fazer a operação: o papel não a permite, a
   * organização está suspensa (respondido aos membros ativos e aos service principals vinculados),
   * ou falta o que a operação exige (um service principal numa rota para pessoas, um e-mail não
   * verificado na aceitação de um convite). Nunca é usada para um recurso de outra organização:
   * esse caso é {@link #NOT_FOUND}, para a existência do recurso não ser confirmada.
   */
  ACCESS_DENIED,

  /**
   * O recurso não existe ou não é visível para quem chama. Um recurso de outra organização é sempre
   * comunicado assim.
   */
  NOT_FOUND,

  /**
   * A requisição é bem formada, mas conflita com o estado atual: duplicidade, quota esgotada,
   * mudança de estado inválida ou uma chave de idempotência reutilizada com outro conteúdo.
   */
  CONFLICT,

  /**
   * Quem chama agiu sobre uma versão antiga do recurso (concorrência otimista). Precisa ler a
   * versão atual antes de tentar de novo.
   */
  PRECONDITION_FAILED,

  /**
   * Uma mudança que exige uma precondição com a versão em que se baseou chegou sem ela ({@code
   * API-04}, RFC 6585). Quem chama precisa ler o recurso e enviar a versão dele de volta.
   */
  PRECONDITION_REQUIRED,

  /**
   * Uma regra de negócio recusa uma requisição bem formada por um motivo que não é conflito de
   * estado. Só é usada onde o contrato da API a documenta.
   */
  RULE_VIOLATION,

  /**
   * Um sistema de que a operação depende não respondeu. Quem a lança tem de garantir que repetir a
   * operação é seguro, porque quem chama é orientado a tentar de novo mais tarde.
   */
  DEPENDENCY_UNAVAILABLE
}
