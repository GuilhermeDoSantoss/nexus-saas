package com.guilhermedosantoss.nexus.organizations.application.port;

import com.guilhermedosantoss.nexus.organizations.application.dto.ServicePrincipalLink;
import com.guilhermedosantoss.nexus.organizations.application.dto.ServicePrincipalLinkQuery;
import java.util.Optional;

/**
 * Reads the active link of a service principal to one organization, before any tenant context
 * exists ({@code IAM-05}, ADR-016). Answers only about the organization asked for.
 */
public interface ServicePrincipalLinkLookup {

  /**
   * @return the link if it is active, with the organization's status; empty otherwise
   */
  Optional<ServicePrincipalLink> find(ServicePrincipalLinkQuery query);
}
