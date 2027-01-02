package com.guilhermedosantoss.nexus.shared.domain.tenant;

import java.util.Objects;
import java.util.UUID;

/**
 * Identificador interno de uma pessoa registrada na plataforma. Um service principal não tem
 * identidade na plataforma (ver {@code ServicePrincipal}) e nunca leva um.
 *
 * <p>Não é a claim {@code sub} de um token. O par emissor e subject identifica um principal no
 * provedor de identidade; este valor identifica a linha correspondente, da plataforma, e é a ele
 * que memberships, registros de auditoria e conferências de propriedade se referem.
 *
 * <p>Quem age nunca é lido de entrada do cliente: é produzido pela plataforma quando resolve o
 * principal autenticado, então um valor inválido passado ao construtor é um erro de programação e é
 * comunicado assim. Uma rota que nomeia outra pessoa, como o membro sobre quem se age na
 * administração de membros ({@code ACC-02}), a lê com {@link #parse(String)}, que comunica um erro
 * publicado. Nomear alguém numa rota não concede nada: o que quem chama pode fazer com esse membro
 * é decidido pela matriz de permissões, e o Row-Level Security limita isso à organização de quem
 * chama.
 *
 * @param value o identificador, sempre um UUID versão 4
 */
public record IdentityId(UUID value) {

  /**
   * Valida o identificador.
   *
   * @throws NullPointerException se {@code value} for nulo
   * @throws IllegalArgumentException se {@code value} não for um UUID versão 4
   */
  public IdentityId {
    Objects.requireNonNull(value, "value");
    if (!UuidV4.isVersion4(value)) {
      throw new IllegalArgumentException("An identity identifier must be a UUID version 4");
    }
  }

  /**
   * Lê um identificador de identidade vindo de fora do sistema, como o segmento do membro numa
   * rota.
   *
   * <p>Só a forma canônica de 36 caracteres é aceita, em maiúsculas ou minúsculas, com a mesma
   * regra de {@link TenantId#parse(String)}. O texto recusado nunca é devolvido no erro.
   *
   * @throws InvalidIdentityIdException se {@code text} for nulo ou não for um UUID versão 4
   *     canônico
   */
  public static IdentityId parse(String text) {
    return new IdentityId(UuidV4.parse(text).orElseThrow(InvalidIdentityIdException::new));
  }

  /** Texto canônico em minúsculas, a forma escrita nos logs e nos registros de auditoria. */
  @Override
  public String toString() {
    return value.toString();
  }
}
