package com.guilhermedosantoss.nexus.projects.application.dto;

import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import java.util.Objects;

/**
 * Cria um projeto na organização para a qual o acesso foi resolvido (PRJ-01).
 *
 * @param access o acesso já resolvido de quem chama; a organização e quem cria são os dele, nunca
 *     parâmetros que o cliente possa definir
 * @param name o nome pedido, como recebido; validado e normalizado pelo domínio
 * @param description a descrição pedida, como recebida, ou {@code null} quando não há
 */
public record CreateProjectCommand(TenantAccess access, String name, String description) {

  /** Recusa um comando incompleto. */
  public CreateProjectCommand {
    Objects.requireNonNull(access, "access");
    Objects.requireNonNull(name, "name");
  }
}
