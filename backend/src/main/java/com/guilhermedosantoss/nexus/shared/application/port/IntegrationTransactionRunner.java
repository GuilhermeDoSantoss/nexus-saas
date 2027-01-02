package com.guilhermedosantoss.nexus.shared.application.port;

import com.guilhermedosantoss.nexus.shared.application.dto.IntegrationAccess;
import java.util.function.Supplier;

/**
 * Roda o trabalho de uma requisição de integração dentro de uma transação <strong>só de
 * leitura</strong>, ligada à organização a que o service principal está vinculado ({@code API-07}).
 *
 * <p><b>Por que uma porta própria.</b> Uma integração não tem pessoa: não há {@code TenantContext}
 * para ela, por desenho, então nada escrito para pessoas (matriz de permissões, auditoria de um
 * autor) pode receber uma máquina. E a API de integração só lê: esta porta não oferece método de
 * escrita, e a transação que ela abre é só de leitura no próprio PostgreSQL, então nem um defeito
 * num handler futuro consegue escrever por ela. Escrita para integrações exigiria uma porta nova e
 * uma decisão, não um parâmetro.
 *
 * <p>As garantias são as de {@link TenantTransactionRunner}: a organização é ligada no banco antes
 * de o trabalho rodar e vale só na transação; o Row-Level Security mostra só as linhas dela; um
 * acesso ausente falha antes de uma conexão ser tomada; uma chamada aninhada só participa de uma
 * transação da mesma organização. O {@link IntegrationAccess} tem de vir do resolvedor de acesso da
 * integração, que confirmou nesta requisição o vínculo ativo do principal com a organização.
 */
public interface IntegrationTransactionRunner {

  /**
   * Roda um trabalho que só lê, numa transação só de leitura da organização de {@code access}.
   *
   * @param access a organização resolvida para o service principal; nunca uma entrada do cliente
   * @param work a unidade de trabalho; roda exatamente uma vez
   * @param <T> tipo do resultado
   * @return o que o trabalho devolver, possivelmente {@code null}
   * @throws TenantTransactionViolationException se o acesso faltar ou a chamada for misturar
   *     organizações
   */
  <T> T read(IntegrationAccess access, Supplier<T> work);
}
