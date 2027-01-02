/**
 * Organização: a empresa cliente que é dona dos próprios dados na plataforma, e a unidade de
 * isolamento dos dados (o tenant).
 *
 * <p>"Organização" é o termo do produto; "tenant" é o termo dos dados. São a mesma coisa, então o
 * aggregate é identificado por {@code TenantId} e gravado na tabela {@code tenants}: um segundo
 * identificador com o mesmo significado deixaria dois valores se afastarem. Sozinha, uma
 * organização não concede nada: as pessoas chegam a ela por memberships, que são um conceito à
 * parte.
 */
package com.guilhermedosantoss.nexus.organizations.domain.organization;
