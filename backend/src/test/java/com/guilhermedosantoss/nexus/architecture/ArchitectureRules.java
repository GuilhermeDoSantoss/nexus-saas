package com.guilhermedosantoss.nexus.architecture;

import static com.tngtech.archunit.base.DescribedPredicate.describe;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAPackage;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

import com.tngtech.archunit.core.domain.Dependency;
import com.tngtech.archunit.core.domain.JavaAccess;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.CompositeArchRule;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

/**
 * As regras de arquitetura do monólito modular, expressas em relação a um pacote raiz.
 *
 * <p>As regras recebem o pacote raiz e os nomes dos módulos como parâmetros, para as mesmas
 * definições valerem para o código de produção e para pequenas árvores de exemplo. Os exemplos
 * provam que cada regra detecta mesmo a violação para a qual existe: uma regra que só tivesse
 * rodado contra um código quase vazio passaria sem dizer nada e não protegeria nada.
 *
 * <p>A organização suposta abaixo da raiz: {@code <module>.{domain,application,adapter}}, mais a
 * raiz de composição {@code bootstrap}. Ver {@code docs/architecture/ARCHITECTURE.md}.
 */
final class ArchitectureRules {

  private static final String COMPOSITION_ROOT = "bootstrap";
  private static final String SHARED_KERNEL = "shared";

  /** O módulo que valida o acesso à organização; o único que pode criar um contexto de tenant. */
  private static final String ACCESS_MODULE = "access";

  /** De onde um relógio inicia uma rotina. */
  private static final String SCHEDULE = "adapter.inbound.schedule";

  /**
   * O que trabalha sem uma pessoa, pelo nome, e de onde cada um pode ser iniciado: os casos de uso
   * ao lado deles respondem às requisições de alguém. Um novo é uma decisão de segurança, tomada
   * aqui.
   *
   * <p>Todos, menos o último, são iniciados por um relógio (PAY-06). O último é iniciado por uma
   * mensagem do provedor de pagamento (PAY-05), e só pelo adaptador que prova quem a enviou.
   */
  private static final List<Routine> ROUTINES =
      List.of(
          new Routine(
              "payments",
              "DefaultReconcilePaymentUseCase",
              Set.of("FindDuePaymentsUseCase", "ReconcilePaymentUseCase"),
              SCHEDULE),
          new Routine(
              "entitlements",
              "DefaultRecordPlanExpirationUseCase",
              Set.of("FindExpiredPlansUseCase", "RecordPlanExpirationUseCase"),
              SCHEDULE),
          new Routine(
              "payments",
              "DefaultReceivePaymentNotificationUseCase",
              Set.of("ReceivePaymentNotificationUseCase"),
              "adapter.inbound.notification"));

  /**
   * Módulos sobre os quais todo módulo de negócio pode se apoiar; eles nunca podem conhecer um
   * módulo de negócio.
   */
  private static final Set<String> FOUNDATION_MODULES = Set.of(SHARED_KERNEL, "audit");

  private static final Set<String> LAYERS = Set.of("domain", "application", "adapter");

  private final String root;
  private final Set<String> layeredModules;

  private ArchitectureRules(String root, Set<String> layeredModules) {
    this.root = root;
    this.layeredModules = Set.copyOf(layeredModules);
  }

  static ArchitectureRules forRoot(String rootPackage, Set<String> layeredModules) {
    return new ArchitectureRules(rootPackage, layeredModules);
  }

  List<ArchRule> all() {
    return List.of(
        classesLiveInKnownModulesAndLayers(),
        domainIsFrameworkFree(),
        domainDependsOnlyInward(),
        domainAvoidsLegacyDateTypes(),
        applicationIsFrameworkFree(),
        relationalAccessStaysInPersistenceAdapters(),
        inboundAdaptersDoNotBypassUseCases(),
        modulesUseOnlyThePublishedApiOfOtherModules(),
        modulesAreFreeOfCycles(),
        packagesAreFreeOfCycles(),
        foundationModulesDoNotDependOnBusinessModules(),
        nothingDependsOnTheCompositionRoot(),
        objectRelationalMappingIsNotUsed(),
        transactionsAreDemarcatedOnlyByTheSharedPersistenceAdapter(),
        tenantContextIsCreatedOnlyByTheAccessModule(),
        noModuleDependsOnTheAccessModule(),
        contextWithoutAPersonIsOnlyForRoutines(),
        routinesAreStartedOnlyFromTheirOwnAdapter(),
        authenticatedIdentityIsCreatedOnlyByTheAccessModule());
  }

  ArchRule classesLiveInKnownModulesAndLayers() {
    return classes()
        .that()
        .resideInAPackage(root + "..")
        .should(resideInAKnownModuleAndLayer())
        .as("classes must live in bootstrap or in <module>.{domain,application,adapter}")
        .because("a class outside the layout escapes every other rule")
        .allowEmptyShould(true);
  }

  ArchRule domainIsFrameworkFree() {
    return noClasses()
        .that()
        .resideInAPackage(layer("domain"))
        .should()
        .dependOnClassesThat()
        .resideInAnyPackage(
            "org.springframework..",
            "java.sql..",
            "javax.sql..",
            "jakarta..",
            "com.fasterxml.jackson..",
            "tools.jackson..",
            "org.slf4j..")
        .as("domain must be plain Java (no Spring, JDBC, Jakarta, JSON or logging API)")
        .because("business rules must be testable and readable without any framework")
        .allowEmptyShould(true);
  }

  ArchRule domainDependsOnlyInward() {
    return noClasses()
        .that()
        .resideInAPackage(layer("domain"))
        .should()
        .dependOnClassesThat()
        .resideInAnyPackage(layer("application"), layer("adapter"), compositionRoot())
        .as("domain must not depend on application, adapter or bootstrap")
        .because("dependencies point inward: adapter -> application -> domain")
        .allowEmptyShould(true);
  }

  ArchRule domainAvoidsLegacyDateTypes() {
    return noClasses()
        .that()
        .resideInAPackage(layer("domain"))
        .should()
        .dependOnClassesThat()
        .haveFullyQualifiedName("java.util.Date")
        .orShould()
        .dependOnClassesThat()
        .haveFullyQualifiedName("java.util.Calendar")
        .as("domain must use java.time instead of java.util.Date/Calendar")
        .because("mutable, zone-ambiguous time types corrupt expiration and period rules")
        .allowEmptyShould(true);
  }

  ArchRule applicationIsFrameworkFree() {
    return noClasses()
        .that()
        .resideInAPackage(layer("application"))
        .should()
        .dependOnClassesThat()
        .resideInAnyPackage(
            "org.springframework..",
            "java.sql..",
            "javax.sql..",
            "jakarta.servlet..",
            layer("adapter"),
            compositionRoot())
        .as("application must not depend on Spring, JDBC, servlet API, adapters or bootstrap")
        .because("use cases are wired by adapter.config and own no infrastructure concern")
        .allowEmptyShould(true);
  }

  ArchRule relationalAccessStaysInPersistenceAdapters() {
    return noClasses()
        .that()
        .resideInAPackage(root + "..")
        .and()
        .resideOutsideOfPackages(root + ".*.adapter.outbound.persistence..", compositionRoot())
        .should()
        .dependOnClassesThat()
        .resideInAnyPackage(
            "org.springframework.jdbc..", "java.sql..", "javax.sql..", "org.postgresql..")
        .as("JDBC and driver API must stay in adapter.outbound.persistence (or bootstrap wiring)")
        .because("every tenant-scoped statement must run through the tenant transaction port")
        .allowEmptyShould(true);
  }

  ArchRule inboundAdaptersDoNotBypassUseCases() {
    return noClasses()
        .that()
        .resideInAPackage(root + ".*.adapter.inbound..")
        .should()
        .dependOnClassesThat()
        .resideInAPackage(root + ".*.application.port..")
        .as("inbound adapters must call use cases, never outbound ports")
        .because("authorization and transaction boundaries live in the use case")
        .allowEmptyShould(true);
  }

  ArchRule modulesUseOnlyThePublishedApiOfOtherModules() {
    return classes()
        .that()
        .resideInAPackage(root + "..")
        .should(useOnlyThePublishedApiOfOtherModules())
        .as("a module may use only application.usecase and application.dto of another module")
        .because("domain and adapters are private; integrity across modules goes through use cases")
        .allowEmptyShould(true);
  }

  ArchRule modulesAreFreeOfCycles() {
    return slices()
        .matching(root + ".(*)..")
        .should()
        .beFreeOfCycles()
        .as("modules must be free of dependency cycles")
        .because("a cycle makes two modules one and blocks independent evolution")
        .allowEmptyShould(true);
  }

  ArchRule packagesAreFreeOfCycles() {
    return slices()
        .matching(root + ".(**)")
        .should()
        .beFreeOfCycles()
        .as("packages must be free of dependency cycles")
        .because("two packages that need each other are one unit with a misleading boundary")
        .allowEmptyShould(true);
  }

  ArchRule foundationModulesDoNotDependOnBusinessModules() {
    return classes()
        .that()
        .resideInAPackage(root + "..")
        .should(dependOnlyOnFoundationModulesWhenPartOfOne())
        .as("shared and audit must not depend on any business module")
        .because("every module builds on them; a dependency back would couple all modules")
        .allowEmptyShould(true);
  }

  ArchRule nothingDependsOnTheCompositionRoot() {
    return noClasses()
        .that()
        .resideInAPackage(root + "..")
        .and()
        .resideOutsideOfPackage(compositionRoot())
        .should()
        .dependOnClassesThat()
        .resideInAPackage(compositionRoot())
        .as("no module may depend on bootstrap")
        .because("the composition root depends on modules, never the other way around")
        .allowEmptyShould(true);
  }

  ArchRule objectRelationalMappingIsNotUsed() {
    return noClasses()
        .that()
        .resideInAPackage(root + "..")
        .should()
        .dependOnClassesThat()
        .resideInAnyPackage("jakarta.persistence..", "javax.persistence..", "org.hibernate..")
        .as("JPA and Hibernate ORM must not be used")
        .because("persistence is explicit SQL through JdbcClient (ADR-003)")
        .allowEmptyShould(true);
  }

  /**
   * O bootstrap fica de fora porque traduz falhas de transação em respostas; não abre transação
   * nenhuma. As APIs do Spring e do Jakarta estão cobertas, então uma anotação também é apanhada.
   */
  ArchRule transactionsAreDemarcatedOnlyByTheSharedPersistenceAdapter() {
    return noClasses()
        .that()
        .resideInAPackage(root + "..")
        .and()
        .resideOutsideOfPackages(
            root + "." + SHARED_KERNEL + ".adapter.outbound.persistence..", compositionRoot())
        .should()
        .dependOnClassesThat()
        .resideInAnyPackage("org.springframework.transaction..", "jakarta.transaction..")
        .as("transactions must be demarcated only by shared.adapter.outbound.persistence")
        .because("a transaction opened elsewhere has no tenant bound for Row-Level Security")
        .allowEmptyShould(true);
  }

  /**
   * Cobre chamadas diretas e referências a construtores. Não enxerga a construção por reflexão (por
   * exemplo, um framework que desserializa o corpo de uma requisição nesse tipo), que continua
   * sendo um item de revisão.
   */
  ArchRule tenantContextIsCreatedOnlyByTheAccessModule() {
    return classes()
        .that()
        .resideInAPackage(root + "..")
        .and()
        .resideOutsideOfPackage(root + "." + ACCESS_MODULE + "..")
        .should(notCreate(root + "." + SHARED_KERNEL + ".application.dto.TenantContext"))
        .as("only the access module may create a TenantContext")
        .because("a context must result from the membership check, never from a supplied value")
        .allowEmptyShould(true);
  }

  /**
   * O emissor e o subject de uma identidade autenticada são os argumentos da consulta de
   * memberships, que não tem como saber quem a chama (ADR-013). Só o módulo {@code access}, que os
   * lê da sessão validada, pode montar uma; um módulo que montasse uma com dados da requisição
   * poderia pedir as memberships de qualquer pessoa. Os limites são os mesmos da regra do contexto
   * de tenant acima.
   */
  ArchRule authenticatedIdentityIsCreatedOnlyByTheAccessModule() {
    return classes()
        .that()
        .resideInAPackage(root + "..")
        .and()
        .resideOutsideOfPackage(root + "." + ACCESS_MODULE + "..")
        .should(notCreate(root + "." + SHARED_KERNEL + ".application.dto.AuthenticatedIdentity"))
        .as("only the access module may create an AuthenticatedIdentity")
        .because(
            "its issuer and subject must come from the validated session, never from a request")
        .allowEmptyShould(true);
  }

  /**
   * O contrato dá um contexto para qualquer organização, sem perguntar quem o quer. Num controller,
   * ou num caso de uso que responde a um, ele trocaria a conferência da membership pelo
   * identificador que o cliente enviou, fosse qual fosse. Por isso cada rotina é nomeada, e o resto
   * do módulo dela fica de fora.
   */
  ArchRule contextWithoutAPersonIsOnlyForRoutines() {
    return noClasses()
        .that()
        .resideInAPackage(root + "..")
        .and()
        .resideOutsideOfPackage(root + "." + ACCESS_MODULE + "..")
        .and(
            describe(
                "are not a routine nor what wires it",
                candidate ->
                    ROUTINES.stream()
                        .noneMatch(routine ->
                            routine.isWiredIn(root, candidate)
                                || routine.isImplementedBy(root, candidate))))
        .should()
        .dependOnClassesThat()
        .haveFullyQualifiedName(
            root + "." + SHARED_KERNEL + ".application.usecase.SystemTenantAccess")
        .as("only the routines of the platform may ask for a context without a person")
        .because("nothing in that contract checks who is asking for the organization")
        .allowEmptyShould(true);
  }

  /**
   * O outro caminho em volta da conferência da membership: chamar a própria rotina, que obtém o
   * contexto e trabalha na organização que lhe derem, seja qual for. Só o adaptador nomeado para
   * ela pode iniciá-la: um relógio, ou aquele que prova que o provedor de pagamento enviou uma
   * mensagem. Nunca a requisição de uma pessoa, e nunca o adaptador de outra rotina ou de outro
   * módulo.
   */
  ArchRule routinesAreStartedOnlyFromTheirOwnAdapter() {
    return CompositeArchRule.of(ROUTINES.stream().map(this::isStartedOnlyFromItsAdapter).toList())
        .as("only its own adapter may start a routine of the platform")
        .because("a routine works in any organization, without checking who asked");
  }

  private ArchRule isStartedOnlyFromItsAdapter(Routine routine) {
    return noClasses()
        .that()
        .resideInAPackage(root + "..")
        .and()
        .resideOutsideOfPackage(routine.modulePackage(root) + "." + routine.startedFrom() + "..")
        .and(
            describe(
                "neither wire it nor implement one of its contracts",
                candidate ->
                    !routine.isWiredIn(root, candidate)
                        && candidate.getAllRawInterfaces().stream()
                            .noneMatch(implemented -> routine.hasContract(root, implemented))))
        .should()
        .dependOnClassesThat(
            describe(
                "are a contract of " + routine.implementation(),
                target -> routine.hasContract(root, target)))
        .allowEmptyShould(true);
  }

  /**
   * Uma rotina da plataforma.
   *
   * @param module o módulo a que ela pertence
   * @param implementation o único caso de uso desse módulo que trabalha sem uma pessoa
   * @param contracts os que agem em qualquer organização, ou as nomeiam, sem perguntar quem quer
   * @param startedFrom o único pacote do módulo que pode chamá-los
   */
  private record Routine(
      String module, String implementation, Set<String> contracts, String startedFrom) {

    String modulePackage(String root) {
      return root + "." + module;
    }

    boolean isImplementedBy(String root, JavaClass candidate) {
      return candidate.getName().equals(useCases(root) + "." + implementation);
    }

    boolean isWiredIn(String root, JavaClass candidate) {
      return resideInAPackage(modulePackage(root) + ".adapter.config..").test(candidate);
    }

    boolean hasContract(String root, JavaClass candidate) {
      return candidate.getPackageName().equals(useCases(root))
          && contracts.contains(candidate.getSimpleName());
    }

    private String useCases(String root) {
      return modulePackage(root) + ".application.usecase";
    }
  }

  /**
   * Mantém {@code access} no topo do grafo de módulos (ADR-005): os outros pedem o acesso à
   * organização pelo contrato do núcleo comum, e só a raiz de composição liga a implementação. Um
   * módulo que importasse {@code access} diretamente se acoplaria à decisão que deve delegar, e
   * {@code organizations}, de onde {@code access} lê as memberships, fecharia um ciclo.
   */
  ArchRule noModuleDependsOnTheAccessModule() {
    return noClasses()
        .that()
        .resideInAPackage(root + "..")
        .and()
        .resideOutsideOfPackages(root + "." + ACCESS_MODULE + "..", compositionRoot())
        .should()
        .dependOnClassesThat()
        .resideInAPackage(root + "." + ACCESS_MODULE + "..")
        .as("no module may depend on the access module")
        .because("tenant access is asked through the shared contract; access depends on modules")
        .allowEmptyShould(true);
  }

  private String layer(String layerName) {
    return root + ".*." + layerName + "..";
  }

  private String compositionRoot() {
    return root + "." + COMPOSITION_ROOT + "..";
  }

  /**
   * O nome do módulo (o primeiro segmento de pacote abaixo da raiz) a que uma classe pertence, se
   * houver.
   */
  private Optional<String> moduleOf(JavaClass javaClass) {
    String packageName = javaClass.getPackageName();
    String prefix = root + ".";
    if (!packageName.startsWith(prefix)) {
      return Optional.empty();
    }
    String remainder = packageName.substring(prefix.length());
    int separator = remainder.indexOf('.');
    return Optional.of(separator < 0 ? remainder : remainder.substring(0, separator));
  }

  private ArchCondition<JavaClass> resideInAKnownModuleAndLayer() {
    return new ArchCondition<>("reside in a known module and layer") {
      @Override
      public void check(JavaClass javaClass, ConditionEvents events) {
        String[] segments = javaClass.getPackageName().substring(root.length()).split("\\.");
        // segments[0] é vazio (o nome começa com um ponto), ou a classe fica direto na raiz.
        String module = segments.length > 1 ? segments[1] : "";
        String layerName = segments.length > 2 ? segments[2] : "";
        boolean valid =
            COMPOSITION_ROOT.equals(module)
                || (layeredModules.contains(module) && LAYERS.contains(layerName));
        if (!valid) {
          events.add(
              SimpleConditionEvent.violated(
                  javaClass,
                  javaClass.getName() + " is outside the module/layer layout of " + root));
        }
      }
    };
  }

  private ArchCondition<JavaClass> useOnlyThePublishedApiOfOtherModules() {
    return new ArchCondition<>("use only the published API of other modules") {
      @Override
      public void check(JavaClass origin, ConditionEvents events) {
        Optional<String> originModule = moduleOf(origin);
        if (originModule.isEmpty()) {
          return;
        }
        for (Dependency dependency : origin.getDirectDependenciesFromSelf()) {
          JavaClass target = dependency.getTargetClass();
          Optional<String> targetModule = moduleOf(target);
          if (targetModule.isEmpty()
              || targetModule.equals(originModule)
              || SHARED_KERNEL.equals(targetModule.get())
              // Depender de bootstrap é apontado pela regra própria, mais específica.
              || COMPOSITION_ROOT.equals(targetModule.get())) {
            continue;
          }
          if (!isPublishedApi(target, targetModule.get())) {
            events.add(SimpleConditionEvent.violated(dependency, dependency.getDescription()));
          }
        }
      }
    };
  }

  private ArchCondition<JavaClass> dependOnlyOnFoundationModulesWhenPartOfOne() {
    return new ArchCondition<>("depend only on foundation modules when part of one") {
      @Override
      public void check(JavaClass origin, ConditionEvents events) {
        if (moduleOf(origin).filter(FOUNDATION_MODULES::contains).isEmpty()) {
          return;
        }
        for (Dependency dependency : origin.getDirectDependenciesFromSelf()) {
          Optional<String> targetModule = moduleOf(dependency.getTargetClass());
          if (targetModule.isPresent()
              && !FOUNDATION_MODULES.contains(targetModule.get())
              // Depender de bootstrap é apontado pela regra própria, mais específica.
              && !COMPOSITION_ROOT.equals(targetModule.get())) {
            events.add(SimpleConditionEvent.violated(dependency, dependency.getDescription()));
          }
        }
      }
    };
  }

  private ArchCondition<JavaClass> notCreate(String className) {
    return new ArchCondition<>("not create " + className) {
      @Override
      public void check(JavaClass origin, ConditionEvents events) {
        Stream.<JavaAccess<?>>concat(
                origin.getConstructorCallsFromSelf().stream(),
                origin.getConstructorReferencesFromSelf().stream())
            .filter(access -> access.getTargetOwner().getName().equals(className))
            // Um construtor da classe que chama outro não cria nada: alguém o chamou. Um método de
            // fábrica na classe criaria, e seria apontado.
            .filter(access ->
                !(origin.getName().equals(className) && access.getOrigin().isConstructor()))
            .forEach(access ->
                events.add(SimpleConditionEvent.violated(access, access.getDescription())));
      }
    };
  }

  private boolean isPublishedApi(JavaClass target, String module) {
    String packageName = target.getPackageName() + ".";
    String moduleRoot = root + "." + module + ".application.";
    return packageName.startsWith(moduleRoot + "usecase.")
        || packageName.startsWith(moduleRoot + "dto.");
  }
}
