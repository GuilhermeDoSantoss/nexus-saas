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
 * Installs {@link ContainerProblemReportValve} as the error report of the embedded Tomcat host.
 *
 * <p>Order matters: Spring Boot adds its own {@link ErrorReportValve} to the host from a context
 * customizer of its auto-configuration, and Tomcat adds one more when the host starts unless a
 * valve of the configured report class is already there. This customizer runs after Spring Boot's
 * (it declares no order, so it sorts last), removes every other error report valve and names its
 * own class as the host's report class, so exactly one report remains: this one.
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
