package com.guilhermedosantoss.nexus.organizations.application.usecase;

import com.guilhermedosantoss.nexus.organizations.application.dto.CreateOrganizationInput;
import com.guilhermedosantoss.nexus.organizations.application.dto.CreatedOrganization;
import com.guilhermedosantoss.nexus.shared.application.usecase.UseCase;

/**
 * Cria uma organização para a pessoa autenticada ({@code ORG-02}, {@code UC-ORG-01}).
 *
 * <p>Tudo ou nada, numa transação só: o registro de idempotência, a organização, a membership de
 * OWNER de quem cria, o plano FREE, o contador de uso e o evento de auditoria. Repetir a requisição
 * com a mesma chave e o mesmo nome e slug devolve o mesmo resultado sem criar nada; a mesma chave
 * com outro nome ou slug é um conflito.
 */
public interface CreateOrganizationUseCase
    extends UseCase<CreateOrganizationInput, CreatedOrganization> {}
