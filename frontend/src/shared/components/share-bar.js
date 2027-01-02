/**
 * Como um todo se divide em partes: uma barra fina e, abaixo dela, a lista que nomeia cada parte e
 * diz o número dela.
 *
 * A informação é a lista; a barra só torna a proporção visível de relance. Por isso a barra é
 * escondida da tecnologia assistiva, nenhum número é escrito nela, e a cor de uma parte nunca é a
 * única coisa que a identifica: a marca ao lado de cada nome repete a cor.
 *
 * A barra é SVG porque a largura de uma parte vem de dados. A política de segurança de conteúdo
 * bloqueia o atributo `style`, e `x` e `width` são atributos do desenho, e não estilo.
 */
import { el } from '../utils/dom.js';

const SVG = 'http://www.w3.org/2000/svg';

/**
 * A menor largura com que uma parte é desenhada, em porcentagem da barra. Uma tarefa entre mil
 * seria mais fina do que a linha que separa duas partes, e pareceria nenhuma.
 */
const NARROWEST = 1.5;

/**
 * @typedef {object} SharePart
 * @property {string} label o nome da parte
 * @property {number} value quanto do todo ela é; zero não desenha nada na barra
 * @property {string} tone que cor a representa: o sufixo de uma classe `nx-share--…`
 */

/** O número de uma parte como a pessoa o escreve: "1.250". */
const formatted = (value) => value.toLocaleString('pt-BR');

/** Um elemento do desenho. */
function svgElement(name, attributes, children = []) {
  const node = document.createElementNS(SVG, name);
  for (const [attribute, value] of Object.entries(attributes)) {
    node.setAttribute(attribute, String(value));
  }
  node.append(...children);
  return node;
}

/**
 * A largura de cada parte, em porcentagem, somando 100.
 *
 * Proporcional aos valores, com a exceção de que uma parte mais fina do que {@link NARROWEST} é
 * alargada até ela. As outras cedem o que as finas tomam, cada uma na proporção da própria largura.
 * Por isso uma que estava pouco acima do mínimo pode terminar um fio abaixo dele: ainda visível,
 * que é o que importa.
 *
 * Exportada para os testes.
 *
 * @param {number[]} values as partes, nenhuma delas negativa
 * @returns {number[]} uma largura por valor; todas zero quando não há o que dividir
 */
export function shareWidths(values) {
  const total = values.reduce((sum, value) => sum + value, 0);
  if (total === 0) {
    return values.map(() => 0);
  }
  const natural = values.map((value) => (value / total) * 100);
  const thin = natural.map((width) => width > 0 && width < NARROWEST);
  const taken = thin.filter(Boolean).length * NARROWEST;
  const wide = natural.reduce((sum, width, index) => (thin[index] ? sum : sum + width), 0);
  return natural.map((width, index) => (thin[index] ? NARROWEST : width * ((100 - taken) / wide)));
}

/**
 * Cria a barra e a lista dela.
 *
 * @param {SharePart[]} parts na ordem em que são desenhadas, a partir do começo da linha
 * @returns {HTMLElement[]} a barra e a lista, para ficarem uma depois da outra
 */
export function shareBar(parts) {
  const widths = shareWidths(parts.map((part) => part.value));
  let start = 0;
  /** @type {Element[]} */
  const drawing = [];
  parts.forEach((part, index) => {
    if (widths[index] === 0) {
      return;
    }
    drawing.push(
      svgElement(
        'rect',
        {
          class: `nx-share--${part.tone}`,
          x: `${start}%`,
          width: `${widths[index]}%`,
          height: '100%',
        },
        // O que o ponteiro parado sobre a parte mostra. A lista abaixo da barra diz o mesmo.
        [svgTitle(`${part.label}: ${formatted(part.value)}`)],
      ),
    );
    if (start > 0) {
      drawing.push(
        svgElement('rect', {
          class: 'nx-share-bar__gap',
          x: `${start}%`,
          width: 2,
          height: '100%',
        }),
      );
    }
    start += widths[index];
  });
  const bar = el('div', { className: 'nx-share-bar' }, [
    svgElement(
      'svg',
      { class: 'nx-share-bar__drawing', 'aria-hidden': 'true', focusable: 'false' },
      drawing,
    ),
  ]);
  const list = el(
    'ul',
    { className: 'nx-share-list' },
    parts.map((part) =>
      el('li', { className: 'nx-share-list__item' }, [
        el('span', { className: 'nx-share-list__name' }, [
          el('span', {
            className: `nx-share-list__mark nx-share--${part.tone}`,
            attrs: { 'aria-hidden': 'true' },
          }),
          part.label,
        ]),
        el('strong', {
          className: 'nx-share-list__value',
          text: formatted(part.value),
        }),
      ]),
    ),
  );
  return [bar, list];
}

/** O texto de uma parte do desenho, escrito como texto. */
function svgTitle(text) {
  const title = document.createElementNS(SVG, 'title');
  title.textContent = text;
  return title;
}
