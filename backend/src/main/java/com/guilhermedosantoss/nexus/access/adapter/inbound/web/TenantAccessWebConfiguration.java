package com.guilhermedosantoss.nexus.access.adapter.inbound.web;

import com.guilhermedosantoss.nexus.shared.application.usecase.IntegrationAccessResolver;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantAccessResolver;
import java.util.List;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Registers {@link TenantAccessArgumentResolver}, so that any controller method may declare a
 * {@code TenantAccess} parameter ({@code ISO-06}), and {@link IntegrationAccessArgumentResolver},
 * for an {@code IntegrationAccess} parameter on integration routes ({@code IAM-05}), {@link
 * AuthenticatedIdentityArgumentResolver}, for the {@code AuthenticatedIdentity} of the session
 * before any organization is chosen ({@code ORG-02}), and {@link ProviderEmailArgumentResolver},
 * for the verified address of the signed-in person ({@code ACC-04}).
 *
 * <p>Lives next to the argument resolver, which stays package-private: nothing else in the
 * application can build it or call it around the resolver.
 */
@Configuration(proxyBeanMethods = false)
class TenantAccessWebConfiguration implements WebMvcConfigurer {

  private final TenantAccessResolver resolver;
  private final IntegrationAccessResolver integrationResolver;

  TenantAccessWebConfiguration(
      TenantAccessResolver resolver, IntegrationAccessResolver integrationResolver) {
    this.resolver = resolver;
    this.integrationResolver = integrationResolver;
  }

  @Override
  public void addArgumentResolvers(List<HandlerMethodArgumentResolver> resolvers) {
    resolvers.add(new TenantAccessArgumentResolver(resolver));
    resolvers.add(new IntegrationAccessArgumentResolver(integrationResolver));
    resolvers.add(new AuthenticatedIdentityArgumentResolver());
    resolvers.add(new ProviderEmailArgumentResolver());
  }
}
