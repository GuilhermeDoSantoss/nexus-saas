package com.guilhermedosantoss.nexus.bootstrap.error;

import com.guilhermedosantoss.nexus.bootstrap.web.ApiResponseHeaders;
import org.apache.catalina.Valve;
import org.apache.catalina.core.StandardHost;
import org.apache.catalina.valves.ErrorReportValve;
import org.springframework.boot.tomcat.servlet.TomcatServletWebServerFactory;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.json.JsonMapper;

/**
 * Instala {@link ContainerProblemReportValve} como o relatório de erros do host do Tomcat embutido.
 *
 * <p>A ordem importa: o Spring Boot acrescenta ao host um {@link ErrorReportValve} próprio, por um
 * customizador de contexto da autoconfiguração, e o Tomcat acrescenta mais um quando o host sobe, a
 * menos que já exista ali uma valve da classe de relatório configurada. Este customizador roda
 * depois do que é do Spring Boot (não declara ordem, então fica por último), remove toda outra
 * valve de relatório de erros e nomeia a própria classe como a de relatório do host. Assim sobra
 * exatamente um relatório: este.
 */
@Configuration(proxyBeanMethods = false)
class ContainerProblemReportConfiguration {

  @Bean
  WebServerFactoryCustomizer<TomcatServletWebServerFactory> containerProblemReport(
      ProblemDetailFactory problems, ProblemLogger problemLogger, JsonMapper json) {
    ContainerProblemReportValve report =
        new ContainerProblemReportValve(
            problems, problemLogger, json, ApiResponseHeaders.outsideTheSecurityChains());
    return factory ->
        factory.addContextCustomizers(
            context -> install(report, (StandardHost) context.getParent()));
  }

  static void install(ContainerProblemReportValve report, StandardHost host) {
    host.setErrorReportValveClass(ContainerProblemReportValve.class.getName());
    for (Valve valve : host.getPipeline().getValves()) {
      if (valve instanceof ErrorReportValve && valve != report) {
        host.getPipeline().removeValve(valve);
      }
    }
    host.getPipeline().addValve(report);
  }
}
