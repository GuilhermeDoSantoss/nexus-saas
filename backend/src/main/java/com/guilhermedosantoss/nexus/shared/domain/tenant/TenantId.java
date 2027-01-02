package com.guilhermedosantoss.nexus.shared.domain.tenant;

import java.util.Objects;
import java.util.UUID;

/**
 * Identificador de um tenant (uma organização), a unidade de isolamento de dados da plataforma.
 *
 * <p>Toda camada passa este tipo, e não um {@code UUID} ou uma {@code String} soltos. Assim, um
 * valor que chega a um caso de uso, a um repositório ou à sessão do banco já foi conferido, e a
 * assinatura de um método não consegue confundir uma organização com nenhum outro identificador.
 *
 * <p><strong>Bem formado não é autorizado.</strong> Uma instância só prova que o valor é um UUID
 * versão 4. Se quem chama pode agir nessa organização é decidido pelo resolvedor de acesso
 * (membership ativa e estado da organização), nunca pela existência deste objeto.
 *
 * @param value o identificador, sempre um UUID versão 4
 */
public record TenantId(UUID value) {

  /**
   * Valida o identificador.
   *
   * @throws NullPointerException se {@code value} for nulo (erro de programação, não entrada do
   *     cliente)
   * @throws InvalidTenantIdException se {@code value} não for um UUID versão 4
   */
  public TenantId {
    Objects.requireNonNull(value, "value");
    if (!UuidV4.isVersion4(value)) {
      throw new InvalidTenantIdException();
    }
  }

  /**
   * Lê um identificador vindo de fora do sistema, tipicamente o segmento da organização numa rota.
   *
   * <p>Só a forma canônica de 36 caracteres é aceita, em maiúsculas ou minúsculas. Valores
   * ausentes, malformados e de outra versão falham do mesmo jeito, e o texto recusado nunca é
   * devolvido no erro: é entrada controlada por um possível atacante.
   *
   * @throws InvalidTenantIdException se {@code text} for nulo ou não for um UUID versão 4 canônico
   */
  public static TenantId parse(String text) {
    return new TenantId(UuidV4.parse(text).orElseThrow(InvalidTenantIdException::new));
  }

  /** Texto canônico em minúsculas, a forma posta na sessão do banco e escrita nos logs. */
  @Override
  public String toString() {
    return value.toString();
  }
}
