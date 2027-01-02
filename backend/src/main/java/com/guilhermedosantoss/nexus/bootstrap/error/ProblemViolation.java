package com.guilhermedosantoss.nexus.bootstrap.error;

/**
 * Um item da extensão {@code details}: um campo ou parâmetro que foi recusado.
 *
 * <p>O valor recusado fica de fora de propósito. Devolvê-lo copiaria o que quer que tenha sido
 * enviado, inclusive uma senha ou um número de cartão, para a resposta e para todo sistema que a
 * guarda.
 *
 * @param field caminho da propriedade ou nome do parâmetro; {@code null} quando a violação é da
 *     requisição como um todo
 * @param code nome da regra violada (por exemplo, {@code NotBlank}), estável o bastante para um
 *     cliente traduzir
 * @param message explicação da regra, para pessoas
 */
record ProblemViolation(String field, String code, String message) {}
