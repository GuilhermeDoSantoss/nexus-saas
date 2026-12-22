package com.guilhermedosantoss.nexus.access.adapter.inbound.web;

import com.guilhermedosantoss.nexus.shared.application.usecase.TenantAccessResolver;
import java.util.List;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Registers {@link TenantAccessArgumentResolver}, so that any controller method may declare a
 * {@code TenantAccess} parameter ({@code ISO-06}).
 *
 * <p>Lives next to the argument resolver, which stays package-private: nothing else in the
 * application can build it or call it around the resolver.
 */
@Configuration(proxyBeanMethods = false)
class TenantAccessWebConfiguration implements WebMvcConfigurer {

  private final TenantAccessResolver resolver;

  TenantAccessWebConfiguration(TenantAccessResolver resolver) {
    this.resolver = resolver;
  }

  @Override
  public void addArgumentResolvers(List<HandlerMethodArgumentResolver> resolvers) {
    resolvers.add(new TenantAccessArgumentResolver(resolver));
    resolvers.add(new AuthenticatedIdentityArgumentResolver());
  }
}
