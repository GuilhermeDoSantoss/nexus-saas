/**
 * Avatar: a quem uma linha, um comentário ou o menu da conta se refere.
 *
 * A plataforma não guarda fotos, então o avatar é sempre gerado: as iniciais do nome de exibição
 * quando há um, um ícone neutro de pessoa quando não há. Ele é decoração ao lado de um nome que já
 * está escrito, e por isso fica escondido da tecnologia assistiva.
 *
 * As iniciais são desenhadas pela folha de estilo a partir do atributo `data-initials`, e não
 * escritas como texto do elemento. Um avatar costuma ficar dentro de um controle que tem o nome da
 * pessoa (o menu da conta, uma linha da lista de membros), e o texto dentro de um controle faz
 * parte do rótulo visível dele: "BL Bruno Lima" seria um rótulo que o nome acessível "Menu da conta
 * de Bruno Lima" não contém. É o que o WCAG 2.5.3 (Label in Name) proíbe, e uma pessoa que usa
 * entrada por voz veria letras que não pode dizer para chegar ao controle. O conteúdo gerado é uma
 * figura das iniciais, como seria uma foto, e deixa o rótulo para o nome escrito ao lado.
 */
import { User } from 'lucide';
import { el } from '../utils/dom.js';
import { icon } from './icon.js';

/**
 * As iniciais de um nome de exibição: a primeira letra da primeira e da última palavra.
 *
 * Funciona com texto de qualquer alfabeto (as letras são tomadas por ponto de código, e assim um
 * nome que começa com uma letra acentuada ou não latina não é cortado ao meio).
 *
 * @param {string | null | undefined} name o nome de exibição, como a API o devolve
 * @returns {string} uma ou duas letras, ou um texto vazio quando não há nome utilizável
 */
export function initials(name) {
  const words = (name ?? '').trim().split(/\s+/u).filter(Boolean);
  if (words.length === 0) {
    return '';
  }
  const first = Array.from(words[0])[0];
  const last = words.length > 1 ? Array.from(words[words.length - 1])[0] : '';
  return `${first}${last}`.toLocaleUpperCase('pt-BR');
}

/**
 * Cria um avatar.
 *
 * @param {object} [options]
 * @param {string | null} [options.name] o nome de exibição, que pode vir da API: só as iniciais são
 *   usadas, e são definidas como valor de atributo, nunca interpretadas como marcação
 * @param {'sm' | 'md' | 'lg'} [options.size] o tamanho; por padrão, `md`
 * @returns {HTMLElement} um elemento decorativo (`aria-hidden`)
 */
export function avatar({ name = null, size = 'md' } = {}) {
  const letters = initials(name);
  const className = size === 'md' ? 'nx-avatar' : `nx-avatar nx-avatar--${size}`;
  return el(
    'span',
    // O valor de um atributo é um dado, nunca marcação: um nome hostil continua sendo texto aqui
    // também.
    { className, attrs: { 'aria-hidden': 'true', 'data-initials': letters || null } },
    letters ? [] : [icon(User)],
  );
}
