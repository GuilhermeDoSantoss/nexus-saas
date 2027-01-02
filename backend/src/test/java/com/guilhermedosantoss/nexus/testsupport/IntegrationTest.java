package com.guilhermedosantoss.nexus.testsupport;

import com.guilhermedosantoss.nexus.bootstrap.NexusApplication;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.junit.jupiter.api.Tag;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.ContextConfiguration;

/**
 * O contexto inteiro da aplicação por HTTP numa porta aleatória, sobre um PostgreSQL real iniciado
 * pelo Testcontainers.
 *
 * <p>O que inicia: o contexto completo do Spring e o pool de conexões de runtime, que se conecta
 * como a role de privilégio mínimo, exatamente como em produção, a um banco já migrado pelo código
 * do job de migração ({@link PostgresTestDatabase}). Os tokens são validados contra um JWKS local,
 * então o caminho real de validação do JWT roda sem um contêiner de provedor de identidade.
 *
 * <p>O que não inicia: o Keycloak nem provedor externo nenhum.
 *
 * <p>O relógio da aplicação é um {@link MutableClock} ({@link TestClockConfiguration}): ele diz a
 * hora real até um teste movê-lo, e o teste que o move o restaura depois.
 *
 * <p>Os testes levam a tag {@code integration} e rodam na tarefa {@code integrationTest} do Gradle.
 * O contêiner do banco é dividido pela JVM de teste inteira; os testes têm de se isolar pelos
 * próprios dados, nunca supondo um banco vazio.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Documented
@Tag("integration")
@SpringBootTest(
    classes = {NexusApplication.class, TestClockConfiguration.class},
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("integration")
@ContextConfiguration(initializers = IntegrationTestEnvironment.class)
public @interface IntegrationTest {}
