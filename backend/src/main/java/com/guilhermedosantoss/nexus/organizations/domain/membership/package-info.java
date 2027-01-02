/**
 * Membership: o vínculo entre uma identidade global e uma organização, com o papel que a pessoa tem
 * ali e se o vínculo ainda está em vigor ({@code ORG-06}).
 *
 * <p>Quatro conceitos são mantidos separados de propósito. A autenticação estabelece quem a pessoa
 * é (a identidade, global). A membership estabelece que essa pessoa pertence a esta organização, e
 * com qual papel. A autorização (a matriz de permissões, {@code ACC-01}) decide o que esse papel
 * pode fazer. O contexto de tenant decide em qual organização uma transação trabalha, e o Row-Level
 * Security do PostgreSQL o impõe. Sozinha, uma membership não concede nada fora da própria
 * organização, e uma revogada não concede nada em lugar nenhum.
 */
package com.guilhermedosantoss.nexus.organizations.domain.membership;
