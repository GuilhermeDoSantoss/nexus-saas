package com.guilhermedosantoss.nexus.organizations.application.usecase;

import com.guilhermedosantoss.nexus.organizations.application.dto.ServicePrincipalLink;
import com.guilhermedosantoss.nexus.organizations.application.dto.ServicePrincipalLinkQuery;
import com.guilhermedosantoss.nexus.shared.application.usecase.UseCase;
import java.util.Optional;

/**
 * The published way for other modules to learn whether a service principal is linked to an
 * organization ({@code IAM-05}); used by the integration access resolver of {@code access}.
 */
public interface FindServicePrincipalLinkUseCase
    extends UseCase<ServicePrincipalLinkQuery, Optional<ServicePrincipalLink>> {}
