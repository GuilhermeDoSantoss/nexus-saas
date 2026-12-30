package com.guilhermedosantoss.nexus.architecture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.DynamicTest.dynamicTest;
import static org.junit.jupiter.api.Named.named;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.EvaluationResult;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Tests the architecture rules themselves against two fixture trees.
 *
 * <p>{@code violating} contains one deliberate violation per rule and each rule must report it;
 * {@code compliant} is a miniature of the intended module layout and must pass every rule. This is
 * the evidence that the rules are neither blind nor over-eager while the production modules are
 * still empty.
 *
 * <p>The only rule without a violating fixture is the ban on JPA and Hibernate: compiling such a
 * fixture would require adding the banned API to the classpath.
 */
class ArchitectureRulesDetectionTest {

  private static final String FIXTURE_ROOT = "com.guilhermedosantoss.architecturefixture";
  private static final Set<String> FIXTURE_MODULES =
      Set.of("access", "billing", "catalog", "entitlements", "payments", "shared");

  private static final String VIOLATING_ROOT = FIXTURE_ROOT + ".violating";
  private static final String COMPLIANT_ROOT = FIXTURE_ROOT + ".compliant";

  private static final JavaClasses VIOLATING_CLASSES =
      new ClassFileImporter().importPackages(VIOLATING_ROOT);
  private static final JavaClasses COMPLIANT_CLASSES =
      new ClassFileImporter().importPackages(COMPLIANT_ROOT);

  private static final ArchitectureRules VIOLATING_RULES =
      ArchitectureRules.forRoot(VIOLATING_ROOT, FIXTURE_MODULES);
  private static final ArchitectureRules COMPLIANT_RULES =
      ArchitectureRules.forRoot(COMPLIANT_ROOT, FIXTURE_MODULES);

  static Stream<Arguments> deliberateViolations() {
    return Stream.of(
        arguments(
            named("class outside the layout", VIOLATING_RULES.classesLiveInKnownModulesAndLayers()),
            "StrayClass"),
        arguments(
            named("domain coupled to a framework", VIOLATING_RULES.domainIsFrameworkFree()),
            "FrameworkCoupledInvoice"),
        arguments(
            named("domain reaching an adapter", VIOLATING_RULES.domainDependsOnlyInward()),
            "LayerLeakingInvoice"),
        arguments(
            named("domain using java.util.Date", VIOLATING_RULES.domainAvoidsLegacyDateTypes()),
            "LegacyDatedInvoice"),
        arguments(
            named("use case coupled to Spring", VIOLATING_RULES.applicationIsFrameworkFree()),
            "JdbcCoupledUseCase"),
        arguments(
            named(
                "JDBC outside persistence adapters",
                VIOLATING_RULES.relationalAccessStaysInPersistenceAdapters()),
            "JdbcCoupledUseCase"),
        arguments(
            named(
                "database driver API outside persistence adapters",
                VIOLATING_RULES.relationalAccessStaysInPersistenceAdapters()),
            "DriverCoupledUseCase"),
        arguments(
            named(
                "controller calling an outbound port",
                VIOLATING_RULES.inboundAdaptersDoNotBypassUseCases()),
            "PortBypassingController"),
        arguments(
            named(
                "module reaching another module's internals",
                VIOLATING_RULES.modulesUseOnlyThePublishedApiOfOtherModules()),
            "InternalsReachingConfiguration"),
        arguments(
            named("cycle between modules", VIOLATING_RULES.modulesAreFreeOfCycles()),
            "CatalogEntryPoint"),
        arguments(
            named(
                "cycle between packages of one module", VIOLATING_RULES.packagesAreFreeOfCycles()),
            "CyclicProductInput"),
        arguments(
            named(
                "shared kernel depending on a business module",
                VIOLATING_RULES.foundationModulesDoNotDependOnBusinessModules()),
            "BusinessAwareContract"),
        arguments(
            named(
                "module depending on bootstrap",
                VIOLATING_RULES.nothingDependsOnTheCompositionRoot()),
            "CompositionRootDependentConfiguration"),
        arguments(
            named(
                "business module opening its own transaction",
                VIOLATING_RULES.transactionsAreDemarcatedOnlyByTheSharedPersistenceAdapter()),
            "SelfDemarcatingRepository"),
        arguments(
            named(
                "business module creating a tenant context",
                VIOLATING_RULES.tenantContextIsCreatedOnlyByTheAccessModule()),
            "TenantContextForgingUseCase"),
        arguments(
            named(
                "business module creating a tenant context by constructor reference",
                VIOLATING_RULES.tenantContextIsCreatedOnlyByTheAccessModule()),
            "TenantContextReferencingUseCase"),
        arguments(
            named(
                "business module importing the access module",
                VIOLATING_RULES.noModuleDependsOnTheAccessModule()),
            "AccessCoupledUseCase"),
        arguments(
            named(
                "business module asking for a context without a person",
                VIOLATING_RULES.contextWithoutAPersonIsOnlyForRoutines()),
            "ContextWithoutPersonUseCase"),
        arguments(
            named(
                "inbound adapter of the routines asking for a context without a person",
                VIOLATING_RULES.contextWithoutAPersonIsOnlyForRoutines()),
            "MembershipSkippingController"),
        arguments(
            named(
                "use case that answers requests asking for a context without a person",
                VIOLATING_RULES.contextWithoutAPersonIsOnlyForRoutines()),
            "RequestDrivenUseCase"),
        arguments(
            named(
                "controller starting a routine of the platform",
                VIOLATING_RULES.routinesAreStartedOnlyFromTheirOwnAdapter()),
            "RoutineStartingController"),
        arguments(
            named(
                "another module listing payments of every organization",
                VIOLATING_RULES.routinesAreStartedOnlyFromTheirOwnAdapter()),
            "EveryOrganizationListingUseCase"),
        arguments(
            named(
                "controller starting the second routine of the platform",
                VIOLATING_RULES.routinesAreStartedOnlyFromTheirOwnAdapter()),
            "ExpirationStartingController"),
        arguments(
            named(
                "controller listing the organizations whose plan ended",
                VIOLATING_RULES.routinesAreStartedOnlyFromTheirOwnAdapter()),
            "ExpirationListingController"),
        arguments(
            named(
                "schedule of a module starting the routine of another",
                VIOLATING_RULES.routinesAreStartedOnlyFromTheirOwnAdapter()),
            "ForeignRoutineSchedule"),
        arguments(
            named(
                "controller writing down a notification of the payment provider",
                VIOLATING_RULES.routinesAreStartedOnlyFromTheirOwnAdapter()),
            "NotificationForgingController"),
        arguments(
            named(
                "adapter of the notifications starting the reconciliation",
                VIOLATING_RULES.routinesAreStartedOnlyFromTheirOwnAdapter()),
            "ReconcilingNotificationAdapter"),
        arguments(
            named(
                "another use case of the second module with a routine asking for its context",
                VIOLATING_RULES.contextWithoutAPersonIsOnlyForRoutines()),
            "ExpirationRequestUseCase"),
        arguments(
            named(
                "business module building an authenticated identity",
                VIOLATING_RULES.authenticatedIdentityIsCreatedOnlyByTheAccessModule()),
            "PrincipalForgingUseCase"));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("deliberateViolations")
  void ruleReportsTheDeliberateViolation(ArchRule rule, String offendingClass) {
    EvaluationResult result = rule.evaluate(VIOLATING_CLASSES);

    assertThat(result.hasViolation()).as(rule.getDescription()).isTrue();
    assertThat(result.getFailureReport().toString()).contains(offendingClass);
  }

  @TestFactory
  Stream<DynamicTest> compliantLayoutPassesEveryRule() {
    assertThat(COMPLIANT_CLASSES).isNotEmpty();
    return COMPLIANT_RULES.all().stream()
        .map(rule -> dynamicTest(rule.getDescription(), () -> rule.check(COMPLIANT_CLASSES)));
  }
}
