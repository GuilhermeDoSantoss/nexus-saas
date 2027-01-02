package com.guilhermedosantoss.nexus.organizations.application.usecase;

import com.guilhermedosantoss.nexus.organizations.application.dto.ServicePrincipalLink;
import com.guilhermedosantoss.nexus.organizations.application.dto.ServicePrincipalLinkQuery;
import com.guilhermedosantoss.nexus.shared.application.usecase.UseCase;
import java.util.Optional;

/**
 * O caminho publicado para outros módulos saberem se um service principal está vinculado a uma
 * organização ({@code IAM-05}); quem o usa é o resolvedor de acesso da integração, de {@code
 * access}.
 */
public interface FindServicePrincipalLinkUseCase
    extends UseCase<ServicePrincipalLinkQuery, Optional<ServicePrincipalLink>> {}
