/**
 * Como o item de um evento é escrito: o tipo, e o que o distingue dos outros do mesmo tipo.
 *
 * A trilha guarda identificadores e nenhum nome (docs/architecture/AUDIT.md), então um projeto, uma
 * tarefa e um convite se distinguem pelo fim do identificador. Uma pessoa é a exceção: o nome que
 * ela tem hoje está na lista de colaboradores (people-directory.js).
 */
import { resourceTypeOf } from './audit-catalog.js';

/** O fim de um identificador, suficiente para distinguir dois itens de uma página. */
const ending = (id) => `final ${id.slice(-4)}`;

/**
 * A pessoa a quem um evento foi feito, quando o evento nomeia uma.
 *
 * O identificador de uma membership é o da pessoa. O de um participante é `<projeto>:<pessoa>`.
 *
 * @param {{ resourceType: unknown, resourceId: unknown }} event
 * @returns {string | null}
 */
export function personOf({ resourceType, resourceId }) {
  if (typeof resourceId !== 'string') {
    return null;
  }
  if (resourceType === 'membership') {
    return resourceId;
  }
  return resourceType === 'project_member' ? (resourceId.split(':')[1] ?? null) : null;
}

/**
 * Escreve o item de um evento.
 *
 * @param {{ resourceType: unknown, resourceId: unknown }} event
 * @param {(identityId: string) => string} nameOf o nome por que uma pessoa é mostrada
 * @returns {string} "Projeto (final 3f10)", "Membro: Carla Dias"; de um tipo que a interface não
 *   sabe nomear, diz-se que é desconhecido, e o código nunca é mostrado
 */
export function describeItem({ resourceType, resourceId }, nameOf) {
  const type = resourceTypeOf(resourceType);
  if (type === null) {
    return 'Tipo de item que esta tela ainda não conhece';
  }
  if (type.code === 'organization' || typeof resourceId !== 'string') {
    return type.label;
  }
  const person = personOf({ resourceType, resourceId });
  if (type.code === 'project_member') {
    const project = ending(resourceId.split(':')[0]);
    return person === null
      ? `${type.label} (projeto ${project})`
      : `${type.label}: ${nameOf(person)} (projeto ${project})`;
  }
  return person === null
    ? `${type.label} (${ending(resourceId)})`
    : `${type.label}: ${nameOf(person)}`;
}
