package com.guilhermedosantoss.nexus.access.adapter.inbound.web;

import com.guilhermedosantoss.nexus.shared.application.usecase.IntegrationAccessResolver;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantAccessResolver;
import java.util.List;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Registra {@link TenantAccessArgumentResolver}, para qualquer método de controller poder declarar
 * um parâmetro {@code TenantAccess} ({@code ISO-06}); {@link IntegrationAccessArgumentResolver},
 * para um parâmetro {@code IntegrationAccess} nas rotas de integração ({@code IAM-05}); {@link
 * AuthenticatedIdentityArgumentResolver}, para a {@code AuthenticatedIdentity} da sessão antes de
 * uma organização ser escolhida ({@code ORG-02}); e {@link ProviderEmailArgumentResolver}, para o
 * endereço verificado da pessoa que entrou ({@code ACC-04}).
 *
 * <p>Fica ao lado do resolvedor de argumento, que é privado do pacote: nada mais na aplicação pode
 * construí-lo nem chamá-lo por fora.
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
