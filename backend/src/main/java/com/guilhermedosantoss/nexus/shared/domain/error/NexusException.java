package com.guilhermedosantoss.nexus.shared.domain.error;

import java.util.Objects;

/**
 * Classe base de toda falha que o código de domínio e de aplicação comunica de propósito.
 *
 * <p>Existe para que a raiz de composição traduza qualquer falha de negócio em resposta sem
 * conhecer cada exceção concreta: {@link #code()} identifica a situação, {@link #category()} diz
 * como quem chama pode reagir, e {@link #detail()} explica. Falhas de domínio (invariantes de
 * aggregates e de value objects) e de aplicação (autorização, recurso inexistente, versão antiga)
 * estendem esta mesma classe; o que as distingue é o pacote em que vivem e a categoria, não uma
 * hierarquia paralela.
 *
 * <p><strong>O detalhe é público.</strong> Ele volta a quem chama a API como foi escrito. Tem de
 * descrever a situação em termos que quem chama já conhece, e nunca pode conter dado de outra
 * organização, SQL, identificador interno, credencial ou dado de pagamento. O contexto de
 * diagnóstico pertence ao registro de log, que se liga à resposta pelo identificador de correlação.
 *
 * <p>O que não é uma falha deliberada de negócio (um bug, uma invariante quebrada do próprio
 * código) não pode estender esta classe: é comunicado como erro inesperado e esconde a mensagem de
 * quem chama.
 */
public abstract class NexusException extends RuntimeException {

  private static final long serialVersionUID = 1L;

  private final ErrorCode code;
  private final ErrorCategory category;

  /**
   * Cria uma falha.
   *
   * @param code identificador estável da situação
   * @param category como quem chama pode reagir
   * @param detail explicação que é seguro mostrar a quem chama
   */
  protected NexusException(ErrorCode code, ErrorCategory category, String detail) {
    this(code, category, detail, null);
  }

  /**
   * Cria uma falha causada por outra exceção. A causa nunca é mostrada a quem chama. A borda também
   * não a registra, a menos que a falha seja comunicada como erro do servidor: o módulo que
   * precisar da causa no log de um erro de quem chama a registra onde a falha é lançada.
   *
   * @param code identificador estável da situação
   * @param category como quem chama pode reagir
   * @param detail explicação que é seguro mostrar a quem chama
   * @param cause exceção de origem, ou {@code null}
   */
  protected NexusException(ErrorCode code, ErrorCategory category, String detail, Throwable cause) {
    super(Objects.requireNonNull(detail, "detail"), cause);
    this.code = Objects.requireNonNull(code, "code");
    this.category = Objects.requireNonNull(category, "category");
  }

  /** Identificador estável da situação; faz parte do contrato público da API. */
  public final ErrorCode code() {
    return code;
  }

  /** Como quem chama pode reagir; decide o status HTTP na borda. */
  public final ErrorCategory category() {
    return category;
  }

  /** Explicação que é seguro mostrar a quem chama. O mesmo texto de {@link #getMessage()}. */
  public final String detail() {
    return getMessage();
  }
}
