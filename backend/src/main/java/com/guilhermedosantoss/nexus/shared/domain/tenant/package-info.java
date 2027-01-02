/**
 * Identificadores das duas coisas de que trata toda operação restrita a uma organização: o {@link
 * com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId tenant} cujos dados são tocados e a
 * {@link com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId identidade} que age.
 *
 * <p>Ficam no núcleo compartilhado porque todo módulo os passa com o mesmo significado. São valores
 * simples: ter um diz que o identificador é bem formado, nunca que quem chama pode usá-lo.
 */
package com.guilhermedosantoss.nexus.shared.domain.tenant;
