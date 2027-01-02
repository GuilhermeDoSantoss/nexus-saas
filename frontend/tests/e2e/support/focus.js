/**
 * O indicador de foco do teclado, conferido como uma pessoa o vê: o controle em foco precisa
 * parecer diferente do mesmo controle em repouso.
 *
 * Ler só o estilo em foco não prova nada. Um botão com sombra em repouso tem um `box-shadow` o
 * tempo todo, então "o botão em foco tem uma sombra" era verdade enquanto os botões primário e
 * secundário não mostravam anel nenhum. Por isso a aparência em repouso de todo controle é
 * registrada antes do primeiro Tab e comparada a cada parada.
 *
 * Um controle pode desenhar o indicador no próprio `::after` em vez de em si mesmo: um link
 * esticado sobre um item inteiro de uma lista contorna o item, que é o alvo, e não as poucas
 * palavras do link. Esse contorno é registrado e comparado do mesmo jeito.
 *
 * Um controle também pode desenhá-lo no rótulo: um botão de opção escondido da vista (as opções de
 * um controle segmentado) só é visto como o rótulo dele, e é ali que o anel aparece. O rótulo é
 * registrado e comparado como o próprio controle, e assim um rótulo que nunca muda não prova nada.
 * Para um controle assim o rótulo é o único lugar que conta: o contorno que o navegador desenha no
 * próprio controle é recortado junto com ele, e ninguém o vê.
 */

/** Tudo em que o teclado pode parar nestas páginas. */
const FOCUSABLE = 'a[href], button, input, select, textarea, summary, [tabindex]';

/**
 * Registra a aparência de todo elemento focável antes de qualquer um receber o foco. Chame uma vez,
 * com a página pronta e antes do primeiro Tab; um controle criado depois não tem registro e é
 * apontado por `focusIndicator` como sem indicador, e assim não passa sem ser conferido.
 *
 * @param {import('@playwright/test').Page} page
 * @returns {Promise<void>}
 */
export async function rememberRestingStyles(page) {
  await page.evaluate((selector) => {
    window.nxRestingStyles = new Map(
      [...document.querySelectorAll(selector)].map((element) => {
        const style = getComputedStyle(element);
        const after = getComputedStyle(element, '::after');
        const label = element.labels?.[0];
        return [
          element,
          {
            outline: `${style.outlineStyle} ${style.outlineWidth} ${style.outlineColor}`,
            boxShadow: style.boxShadow,
            afterOutline: `${after.outlineStyle} ${after.outlineWidth} ${after.outlineColor}`,
            labelBoxShadow: label ? getComputedStyle(label).boxShadow : null,
          },
        ];
      }),
    );
  }, FOCUSABLE);
}

/**
 * O elemento que tem o foco do teclado e se ele mostra um indicador: um contorno ou um anel
 * (`box-shadow`) que ele não tem em repouso. `null` quando o foco não está em nenhum elemento da
 * página (os controles do próprio navegador, entre a última parada e a primeira).
 *
 * @param {import('@playwright/test').Page} page
 * @returns {Promise<{name: string, visible: boolean} | null>}
 */
export async function focusIndicator(page) {
  return page.evaluate(async () => {
    // O anel aparece aos poucos; leia o estilo depois que a transição terminou, e não no primeiro
    // quadro dela. Só transições: um indicador de carregamento ou um esqueleto se anima para
    // sempre.
    const transitions = document
      .getAnimations()
      .filter((animation) => animation instanceof CSSTransition);
    // `allSettled`: uma transição substituída por outra mais nova é rejeitada, e isso não é uma
    // falha.
    await Promise.allSettled(transitions.map((transition) => transition.finished));
    const element = document.activeElement;
    if (!element || element === document.body) {
      return null;
    }
    window.nxFocusVisited ??= new Set();
    window.nxFocusVisited.add(element);
    const name =
      element.textContent.trim().replace(/\s+/g, ' ').slice(0, 40) || element.id || element.tagName;
    const resting = window.nxRestingStyles?.get(element);
    if (!resting) {
      return { name: `${name} (resting style not recorded)`, visible: false };
    }
    const style = getComputedStyle(element);
    const outline = `${style.outlineStyle} ${style.outlineWidth} ${style.outlineColor}`;
    const outlined =
      style.outlineStyle !== 'none' &&
      Number.parseFloat(style.outlineWidth) > 0 &&
      outline !== resting.outline;
    const ringed = style.boxShadow !== 'none' && style.boxShadow !== resting.boxShadow;
    // O indicador de um link esticado: um contorno no pseudoelemento que cobre o item dele. Ele só
    // conta quando o pseudoelemento é desenhado (tem conteúdo) e tem tamanho.
    const after = getComputedStyle(element, '::after');
    const afterOutline = `${after.outlineStyle} ${after.outlineWidth} ${after.outlineColor}`;
    const outlinedAround =
      after.content !== 'none' &&
      after.outlineStyle !== 'none' &&
      Number.parseFloat(after.outlineWidth) > 0 &&
      Number.parseFloat(after.width) > 0 &&
      afterOutline !== resting.afterOutline;
    // O indicador de um controle visto só como o rótulo: um anel que o rótulo não tem em repouso.
    const label = element.labels?.[0];
    const labelShadow = label ? getComputedStyle(label).boxShadow : 'none';
    const ringedOnLabel =
      label !== undefined && labelShadow !== 'none' && labelShadow !== resting.labelBoxShadow;
    // Recortado a um ponto: o que for desenhado no próprio controle não é visto.
    const box = element.getBoundingClientRect();
    if (box.width <= 1 && box.height <= 1) {
      return { name: label?.textContent.trim() || name, visible: ringedOnLabel };
    }
    return { name, visible: outlined || ringed || outlinedAround || ringedOnLabel };
  });
}

/**
 * As paradas do teclado registradas por `rememberRestingStyles` que `focusIndicator` nunca viu em
 * foco. Uma lista vazia é o que permite a um percurso dizer "toda parada": um laço que apertou o
 * Tab menos vezes do que devia, ou um controle que a ordem do Tab pula, passaria despercebido.
 *
 * Uma parada é um elemento que a tecla Tab alcança: na ordem sequencial (`tabIndex` zero ou maior),
 * habilitado, e desenhado com os ancestrais visíveis. Um `details` fechado esconde a resposta e
 * mantém o `summary`, então as perguntas de uma página contam e o conteúdo recolhido delas não. Um
 * grupo de botões de opção é uma parada só, na opção escolhida: às outras se chega com as setas,
 * não com o Tab, e elas ficam de fora.
 *
 * @param {import('@playwright/test').Page} page
 * @returns {Promise<string[]>}
 */
export async function stopsNeverFocused(page) {
  return page.evaluate(() =>
    [...(window.nxRestingStyles?.keys() ?? [])]
      .filter(
        (element) =>
          element.tabIndex >= 0 &&
          !element.disabled &&
          element.checkVisibility({ visibilityProperty: true }) &&
          !(
            element.type === 'radio' &&
            !element.checked &&
            document.querySelector(`input[type="radio"][name="${element.name}"]:checked`)
          ) &&
          !window.nxFocusVisited?.has(element),
      )
      .map(
        (element) =>
          element.textContent.trim().replace(/\s+/g, ' ').slice(0, 40) ||
          element.id ||
          element.tagName,
      ),
  );
}
