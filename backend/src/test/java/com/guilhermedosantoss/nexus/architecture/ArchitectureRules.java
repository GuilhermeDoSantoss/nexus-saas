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
 * Architecture rules of the modular monolith, expressed relative to a root package.
 *
 * <p>The rules are parameterized by root package and module names so the same definitions can be
 * evaluated against the production code and against small fixture trees. The fixtures prove that
 * each rule actually detects the violation it exists for: a rule that only ever ran against an
 * almost empty codebase would pass vacuously and protect nothing.
 *
 * <p>Layout assumed below the root: {@code <module>.{domain,application,adapter}}, plus the
 * composition root {@code bootstrap}. See {@code docs/architecture/ARCHITECTURE.md}.
 */
final class ArchitectureRules {

  private static final String COMPOSITION_ROOT = "bootstrap";
  private static final String SHARED_KERNEL = "shared";

  /** Module that validates tenant access; the only one allowed to create a tenant context. */
  private static final String ACCESS_MODULE = "access";

  /** From where a routine is started by a clock. */
  private static final String SCHEDULE = "adapter.inbound.schedule";

  /**
   * What works without a person, by name, and from where each one may be started: the use cases
   * beside them answer the requests of somebody. A new one is a security decision, taken here.
   *
   * <p>All but the last are started by a clock (PAY-06). The last one is started by a message of
   * the payment provider (PAY-05), and only by the adapter that proves who sent it.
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

  /** Modules every business module may build on; they must never know a business module. */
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
   * Bootstrap is exempt because it translates transaction failures into responses; it opens no
   * transaction. Both the Spring and the Jakarta APIs are covered, so an annotation is caught too.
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
   * Covers direct calls and constructor references. It cannot see reflective construction (for
   * example a framework deserializing a request body into the type), which stays a review item.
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
   * The issuer and subject inside an authenticated identity are the arguments of the membership
   * lookup, which cannot tell who calls it (ADR-013). Only the {@code access} module, which reads
   * them from the validated session, may build one; a module that built one from request data could
   * ask for anybody's memberships. Same limits as the tenant context rule above.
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
   * The contract gives a context for any organization, without asking who wants it. In a
   * controller, or in a use case that answers one, it would replace the membership check with
   * whatever identifier the client sent. So each routine is named, and the rest of its module is
   * left out.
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
   * The other way around the membership check: calling the routine itself, which obtains the
   * context and works in whatever organization it is given. Only the adapter named for it may start
   * it: a clock, or what proves that the payment provider sent a message. Never the request of a
   * person, and never the adapter of another routine or of another module.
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
   * A routine of the platform.
   *
   * @param module the module it belongs to
   * @param implementation the only use case of that module that works without a person
   * @param contracts the ones that act on any organization, or name them, without asking who wants
   *     it
   * @param startedFrom the only package of the module that may call them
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
   * Keeps {@code access} at the top of the module graph (ADR-005): the other modules ask for tenant
   * access through the contract of the shared kernel, and only the composition root wires the
   * implementation. A module importing {@code access} directly would couple itself to the decision
   * it is meant to delegate, and {@code organizations}, which {@code access} reads memberships
   * from, would close a cycle.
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

  /** Name of the module (first package segment below the root) a class belongs to, if any. */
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
        // segments[0] is empty (the name starts with a dot) or the class sits directly in root.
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
              // Depending on bootstrap is reported by its own, more specific rule.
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
              // Depending on bootstrap is reported by its own, more specific rule.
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
            // A constructor of the class calling another creates nothing: somebody called it. A
            // factory method in the class would, and would be reported.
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
