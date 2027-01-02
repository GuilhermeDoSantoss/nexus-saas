/**
 * Os ícones da interface.
 *
 * Uma família só (Lucide, licença ISC), desenhada como SVG inline que herda a cor do texto, e assim
 * um ícone sempre combina com o rótulo ao lado. Emojis nunca são usados como ícones da interface:
 * eles aparecem diferentes em cada sistema e não seguem a paleta.
 *
 * Quem usa importa os ícones pelo nome (`import { LogOut } from 'lucide'`), e por isso uma página
 * leva só aqueles desenhos. O SVG é montado nó a nó; nenhum texto de marcação é interpretado.
 */
import { createElement } from 'lucide';

/**
 * Cria o elemento SVG de um ícone.
 *
 * Um ícone ao lado de um rótulo visível é decoração e fica escondido da tecnologia assistiva. Um
 * ícone que aparece sozinho (um botão só com ícone se nomeia com `aria-label` no botão) ou que tem
 * significado próprio precisa receber `label`.
 *
 * @param {import('lucide').IconNode} iconNode um ícone exportado por `lucide`
 * @param {object} [options]
 * @param {string} [options.label] o nome acessível; sem ele, o ícone é decorativo
 * @param {string} [options.className] outras classes, por exemplo `nx-icon--lg`
 * @returns {SVGElement} o ícone, com o tamanho da classe `nx-icon`
 */
export function icon(iconNode, { label, className } = {}) {
  const svg = createElement(iconNode);
  svg.setAttribute('class', ['nx-icon', className].filter(Boolean).join(' '));
  svg.setAttribute('focusable', 'false');
  // O tamanho vem da folha de estilo; os 24 px fixos da biblioteca se sobreporiam ao tamanho em
  // `em`.
  svg.removeAttribute('width');
  svg.removeAttribute('height');
  if (label) {
    svg.setAttribute('role', 'img');
    svg.setAttribute('aria-label', label);
  } else {
    svg.setAttribute('aria-hidden', 'true');
  }
  return svg;
}
