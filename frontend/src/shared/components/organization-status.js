/**
 * O selo com a situação de uma organização, escrito do mesmo jeito onde quer que os dados dela
 * apareçam.
 *
 * É sempre uma palavra, e a cor só a reforça. De uma situação acrescentada ao backend antes de a
 * interface aprender o nome dela, diz-se que é desconhecida, e o código nunca é mostrado.
 */
import { el } from '../utils/dom.js';

const STATUSES = {
  ACTIVE: { label: 'Ativa', className: 'nx-badge--success' },
  SUSPENDED: { label: 'Suspensa', className: 'nx-badge--warning' },
};

/** O que é mostrado para uma situação sem nome aqui: o selo neutro. */
const UNKNOWN_STATUS = { label: 'Não informada', className: '' };

/**
 * Cria o selo.
 *
 * @param {unknown} code a situação como a API a nomeia; nunca se presume que esteja ativa
 * @returns {HTMLElement}
 */
export function organizationStatusBadge(code) {
  const { label, className } =
    typeof code === 'string' && Object.hasOwn(STATUSES, code)
      ? STATUSES[/** @type {keyof typeof STATUSES} */ (code)]
      : UNKNOWN_STATUS;
  return el('span', { className: `badge nx-badge ${className}`.trim() }, [
    el('span', { className: 'nx-badge__dot', attrs: { 'aria-hidden': 'true' } }),
    label,
  ]);
}
