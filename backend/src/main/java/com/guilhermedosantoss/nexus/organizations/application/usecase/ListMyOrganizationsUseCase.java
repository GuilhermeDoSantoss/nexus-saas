package com.guilhermedosantoss.nexus.organizations.application.usecase;

import com.guilhermedosantoss.nexus.organizations.application.dto.MyOrganization;
import com.guilhermedosantoss.nexus.shared.application.dto.AuthenticatedIdentity;
import com.guilhermedosantoss.nexus.shared.application.usecase.UseCase;
import java.util.List;

/**
 * Lista as organizações da pessoa autenticada ({@code ORG-03}, UC-ORG-02, FR-ORG-04).
 *
 * <p>A pessoa é sempre a da sessão, nunca um parâmetro que o cliente possa escolher. Cada
 * organização vem com nome, slug, situação e o papel da pessoa ali; memberships revogadas não
 * aparecem, e organizações suspensas aparecem com a situação delas. Uma lista vazia é uma resposta
 * normal: é o que a pessoa vê antes de criar uma organização ou entrar em uma.
 *
 * <p>Listar não autoriza nada: abrir uma dessas organizações é uma requisição nova, resolvida de
 * novo pelo servidor contra a membership como ela estiver então.
 */
public interface ListMyOrganizationsUseCase
    extends UseCase<AuthenticatedIdentity, List<MyOrganization>> {}
