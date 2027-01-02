/**
 * Construção segura de DOM.
 *
 * Todo valor que chega à página por este módulo é escrito como nó de texto ou como atributo, e
 * nunca interpretado como marcação: um nome de projeto como `<img onerror=...>` aparece com esses
 * caracteres e não executa nada. É por isso que o código não tem `innerHTML`: montar nós aqui é o
 * único jeito de um componente pôr dados na tela (ADR-010).
 */

/**
 * Atributos que esta função se recusa a definir. Um atributo de evento (`onclick`) seria script
 * inline, que a política de conteúdo bloqueia de qualquer jeito; recusá-lo aqui faz o engano falhar
 * em um teste unitário, e não em silêncio no navegador. `style` é recusado pelo mesmo motivo
 * (estilo inline), e `srcdoc` porque é interpretado como um documento inteiro.
 */
const FORBIDDEN_ATTRIBUTE = /^(on|style$|srcdoc$)/i;

/**
 * Cria um elemento.
 *
 * @param {string} tag o nome do elemento, por exemplo `button`
 * @param {object} [options]
 * @param {string} [options.className] o valor do atributo `class`
 * @param {string} [options.text] o conteúdo de texto; inserido como texto, então pode vir da API
 * @param {Record<string, string | number | boolean | null | undefined>} [options.attrs] os
 *   atributos; `true` escreve um atributo vazio, e `false`, `null` e `undefined` o omitem
 * @param {Array<Node | string | null | undefined | false>} [children] os nós filhos; textos viram
 *   nós de texto e valores vazios são pulados, para quem chama poder escrever `condition && node`
 * @returns {HTMLElement} o novo elemento, ainda fora do documento
 * @throws {TypeError} quando `attrs` nomeia um evento, `style` ou `srcdoc`
 */
export function el(tag, { className, text, attrs = {} } = {}, children = []) {
  const node = document.createElement(tag);
  if (className) {
    node.className = className;
  }
  for (const [name, value] of Object.entries(attrs)) {
    if (FORBIDDEN_ATTRIBUTE.test(name)) {
      throw new TypeError(`Attribute "${name}" cannot be set through el()`);
    }
    if (value === false || value === null || value === undefined) {
      continue;
    }
    node.setAttribute(name, value === true ? '' : String(value));
  }
  if (text !== undefined && text !== null) {
    node.textContent = String(text);
  }
  node.append(...present(children));
  return node;
}

/**
 * Os filhos que existem de verdade. `replaceChildren` e `append` escrevem como texto o que não for
 * um nó, então um `condition && node` deixado ali poria a palavra "false" na página.
 *
 * @param {Array<Node | string | null | undefined | false>} children
 * @returns {Array<Node | string>}
 */
function present(children) {
  return /** @type {Array<Node | string>} */ (
    children.filter((child) => child !== null && child !== undefined && child !== false)
  );
}

/**
 * Troca tudo o que há dentro de `target` por `children`, em uma operação só, para a página nunca
 * mostrar o conteúdo antigo junto com o novo.
 *
 * @param {Element} target o lugar a preencher de novo
 * @param {...(Node | string | null | undefined | false)} children o novo conteúdo; valores vazios
 *   são pulados, como em `el`
 * @returns {void}
 */
export function render(target, ...children) {
  target.replaceChildren(...present(children));
}
