package com.guilhermedosantoss.nexus.projects.adapter.inbound.web;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Corpo da criação de um projeto: só o que um membro escolhe. A organização vem da rota e do
 * resolvedor de acesso; quem cria, da sessão; identificador, situação, versão, quota e plano, do
 * servidor; propriedades desconhecidas são ignoradas, em vez de ganharem confiança.
 *
 * <p>Os tamanhos daqui só limitam o que é lido da entrada: o domínio aplica as regras de verdade
 * depois da normalização (de 1 a 150 caracteres no nome, no máximo 2000 na descrição).
 *
 * @param name o nome pedido
 * @param description a descrição pedida, ou {@code null} quando não há
 */
public record CreateProjectRequest(
    @Schema(example = "Lançamento do site") @NotNull @Size(max = 600) String name,
    @Schema(example = "Nova versão do site institucional") @Size(max = 8000) String description) {}
