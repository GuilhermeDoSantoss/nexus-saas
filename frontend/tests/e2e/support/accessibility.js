/**
 * Verificação automática de acessibilidade (axe) contra o WCAG 2.1 A e AA.
 *
 * Regras automáticas encontram uma parte dos problemas (contraste, nomes, papéis, estrutura); a
 * operação por teclado e a ordem do foco são testadas explicitamente nos specs, e a ordem de
 * leitura e os textos ainda precisam de uma pessoa.
 *
 * A página é analisada em repouso, nunca no meio de uma mudança de estado (veja `stillMoving`): um
 * aviso que está aparecendo é mais fraco do que as cores dele dizem, e uma leitura feita nesse
 * momento aponta um contraste que a pessoa nunca precisa ler.
 */
import AxeBuilder from '@axe-core/playwright';
import { expect } from '@playwright/test';

/**
 * A espera mais longa para a página chegar ao repouso. A animação mais lenta da interface dura
 * pouco mais de um segundo (o anel de um pagamento confirmado); uma página que ainda se move depois
 * disso está presa, e isso é apontado em vez de analisado.
 */
const REST_TIMEOUT_MILLISECONDS = 5_000;

/**
 * Falha em toda violação que o axe aponta e em todo texto cujo contraste o axe deixou sem decisão e
 * que, medido, se mostra baixo demais ou impossível de medir (veja `measureContrast`).
 *
 * Espera primeiro o que está na página terminar de aparecer ou de sumir, e falha, nomeando o que
 * ainda se move, quando isso não acontece. Quem chama ainda precisa esperar o que espera encontrar
 * na página: a verificação não tem como saber que um aviso está prestes a ser criado.
 *
 * @param {import('@playwright/test').Page} page
 * @returns {Promise<void>}
 */
export async function expectAccessible(page) {
  // Primeiros intervalos curtos: uma transição da interface termina em algumas centenas de
  // milissegundos, e a análise deve começar assim que isso acontece.
  await expect
    .poll(() => page.evaluate(stillMoving), {
      message: 'the page did not come to rest before the accessibility analysis',
      intervals: [50, 100, 250],
      timeout: REST_TIMEOUT_MILLISECONDS,
    })
    .toEqual([]);

  const results = await new AxeBuilder({ page })
    .withTags(['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa', 'best-practice'])
    .analyze();
  const summary = results.violations.map(
    (violation) =>
      `${violation.id} (${violation.impact}): ${violation.help}\n  ` +
      violation.nodes.map((node) => node.target.join(' ')).join('\n  '),
  );

  const undecided = results.incomplete
    .filter((rule) => rule.id === 'color-contrast')
    .flatMap((rule) => rule.nodes)
    .map((node) => ({
      // Um seletor simples só nomeia um nó deste documento. Um alvo mais longo atravessa um frame,
      // e um aninhado entra em uma shadow tree: juntar as partes não selecionaria nada, ou
      // selecionaria outro elemento, e por isso um nó assim é apontado como não mensurável.
      selector:
        node.target.length === 1 && typeof node.target[0] === 'string' ? node.target[0] : null,
      name: node.target.flat().join(' '),
      required: requiredRatio(node),
    }));
  const measured = await page.evaluate(measureContrast, undecided);
  for (const { name, required, ratio, against } of measured) {
    if (ratio === null) {
      summary.push(`color-contrast: cannot be measured (${against})\n  ${name}`);
    } else if (ratio < required) {
      summary.push(
        `color-contrast: ${ratio.toFixed(2)}:1 against ${against}, ` +
          `${required}:1 required\n  ${name}`,
      );
    }
  }

  expect(summary).toEqual([]);
}

/**
 * O que ainda muda de estado na página, uma linha por elemento; vazio quando a página está em
 * repouso.
 *
 * Um componente que aparece ou some fica, por um momento, nem escondido nem mostrado: o Bootstrap
 * desenha um aviso sem opacidade, espera o tempo de uma transição e só então o faz aparecer. O
 * Playwright já chama o aviso de visível no primeiro desses momentos (um elemento sem opacidade tem
 * uma caixa), então uma verificação que vem depois de `toBeVisible` pode ler qualquer um deles.
 * Medido no aviso desta interface: cerca de 150 ms sem opacidade e 150 ms de transição.
 *
 * São necessários dois sinais, porque nenhum cobre as duas etapas:
 *
 * - as classes que o Bootstrap mantém em um componente entre os dois estados dele (`showing`,
 *   `hiding`, `collapsing`). Durante a espera que antecede a transição nenhuma está rodando, e a
 *   classe é o único sinal de que o aviso ainda não está como será lido;
 * - uma transição ou uma animação que está rodando e tem fim. Uma que se repete para sempre (um
 *   indicador de carregamento, um esqueleto) é como aquele elemento repousa, e não é esperada.
 *
 * Roda no navegador, e por isso não pode usar nada deste módulo.
 *
 * @returns {string[]} o que se move e por quê, para a mensagem de uma página que nunca repousa
 */
function stillMoving() {
  const nameOf = (element) => {
    // O `className` de um elemento SVG não é um texto; o atributo sempre é.
    const classes = (element.getAttribute('class') ?? '').trim().split(/\s+/).filter(Boolean);
    return [element.localName, ...classes].join('.');
  };
  const moving = new Set();
  for (const element of document.querySelectorAll('.showing, .hiding, .collapsing')) {
    moving.add(`${nameOf(element)}: between two states`);
  }
  for (const animation of document.getAnimations()) {
    const ends = Number.isFinite(animation.effect?.getComputedTiming().endTime);
    if (animation.playState === 'running' && ends) {
      // O alvo de um efeito em `::after` é o elemento; o pseudoelemento é nomeado à parte.
      const { target, pseudoElement } = animation.effect;
      const where = target ? `${nameOf(target)}${pseudoElement ?? ''}` : 'no element';
      const what = animation.transitionProperty ?? animation.animationName ?? 'animation';
      moving.add(`${where}: ${what} in progress`);
    }
  }
  return [...moving];
}

/**
 * A razão que o axe espera de um nó: 3:1 para texto grande, 4,5:1 nos demais. O axe a informa nos
 * dados da verificação que não conseguiu terminar; quando não informa, presume-se o valor mais
 * rigoroso.
 *
 * @param {import('axe-core').NodeResult} node
 * @returns {number}
 */
function requiredRatio(node) {
  const stated = node.any.map((check) => check.data?.expectedContrastRatio).find(Boolean);
  return stated ? Number.parseFloat(stated) : 4.5;
}

/**
 * Mede, dentro da página, os textos cujo contraste o axe deixou sem decisão.
 *
 * O axe não decide nada quando algo que ele não consegue analisar pode estar atrás de um texto (um
 * gradiente, uma imagem de fundo, um pseudoelemento, um elemento sobreposto), e também não chama de
 * violação um texto que tem exatamente a cor do próprio fundo. Uma verificação que lê só
 * `violations` deixa tudo isso passar, inclusive um título na cor da própria faixa.
 *
 * Cada texto desses é medido contra as cores que se sabe estarem atrás dele: a cor de fundo opaca
 * mais próxima, ou as cores do gradiente mais próximo. Um gradiente é percorrido de parada em
 * parada em passos pequenos, porque o ponto mais escuro dele pode estar entre duas: os canais mudam
 * de forma linear e a luminância não, e assim um texto preto sobre um gradiente do vermelho ao
 * verde passa nas duas pontas e reprova no meio. A menor razão encontrada é a apontada.
 *
 * O que não pode ser medido é apontado como falha (`ratio: null`), e nunca se presume que esteja
 * certo: uma cor ou camada translúcida, opacidade reduzida no elemento ou em um ancestral, uma
 * imagem de fundo que pode estar atrás do texto, um gradiente fora do sRGB ou com uma parada que
 * não pode ser lida, e um nó dentro de um frame ou de uma shadow tree. Duas coisas não são
 * procuradas e ficam com a revisão manual: um elemento desenhado entre um texto e o fundo dele, e a
 * marca pequena de um controle (veja `onlySmallMarks`).
 *
 * Roda no navegador, e por isso não pode usar nada deste módulo.
 *
 * @param {{selector: string | null, name: string, required: number}[]} nodes
 * @returns {{name: string, required: number, ratio: number | null, against: string}[]}
 */
function measureContrast(nodes) {
  /**
   * Passos entre duas paradas de cor. A luminância é convexa ao longo de um segmento, e por isso
   * poucos bastam.
   */
  const STEPS = 32;

  /** `rgb(r, g, b)` ou `rgba(r, g, b, a)`, como o navegador escreve uma cor sRGB calculada. */
  const parse = (color) => {
    const parts = color.match(/[\d.]+/g)?.map(Number);
    return parts && parts.length >= 3 && /^rgba?\(/.test(color)
      ? { channels: parts.slice(0, 3), alpha: parts[3] ?? 1 }
      : null;
  };
  const luminance = (channels) => {
    const [red, green, blue] = channels.map((value) => {
      const share = value / 255;
      return share <= 0.03928 ? share / 12.92 : ((share + 0.055) / 1.055) ** 2.4;
    });
    return 0.2126 * red + 0.7152 * green + 0.0722 * blue;
  };
  const contrast = (first, second) => {
    const [lighter, darker] = [luminance(first), luminance(second)].sort((a, b) => b - a);
    return (lighter + 0.05) / (darker + 0.05);
  };

  /**
   * Toda cor que um gradiente mostra, ou `null` quando isso não pode ser sabido pelo valor
   * calculado dele: uma imagem entre as camadas, uma parada que não é uma cor sRGB opaca, ou outro
   * espaço de cor.
   */
  const colorsOfGradient = (image) => {
    const stops = (image.match(/rgba?\([^)]+\)/g) ?? []).map(parse);
    // O que sobra depois de retiradas as paradas legíveis tem de ser só os próprios gradientes e os
    // comprimentos deles: qualquer outra função é uma cor em outra notação ou uma imagem.
    const others = image.replace(/rgba?\([^)]+\)/g, '').match(/[a-z-]+\(/g) ?? [];
    const readable = others.every((name) =>
      /^(?:(?:repeating-)?(?:linear|radial|conic)-gradient|calc)\($/.test(name),
    );
    const space = image.match(/\bin ([a-z0-9-]+)/)?.[1] ?? 'srgb';
    if (!readable || space !== 'srgb' || stops.length === 0) {
      return null;
    }
    if (!stops.every((stop) => stop?.alpha === 1)) {
      return null;
    }
    const colors = [stops[0].channels];
    for (let index = 1; index < stops.length; index += 1) {
      const from = stops[index - 1].channels;
      const to = stops[index].channels;
      for (let step = 1; step <= STEPS; step += 1) {
        colors.push(from.map((value, channel) => value + ((to[channel] - value) * step) / STEPS));
      }
    }
    return colors;
  };

  /**
   * Se toda imagem de um fundo é uma marca pequena em um canto (a seta de um select, um ícone de
   * validação): não repetida e cobrindo menos de um quarto do elemento. Um controle dispõe o texto
   * ao lado de uma marca assim, então é contra a cor de baixo que o texto é lido. Uma imagem maior
   * ou repetida pode estar atrás do texto e não pode ser medida.
   */
  const onlySmallMarks = (node, style) => {
    const box = node.getBoundingClientRect();
    const quarter = (box.width * box.height) / 4;
    const repeats = style.backgroundRepeat.split(',').map((value) => value.trim());
    const sizes = style.backgroundSize.split(',').map((value) => value.trim());
    return (
      quarter > 0 &&
      repeats.every((repeat) => repeat === 'no-repeat') &&
      sizes.every((size) => {
        const lengths = size.match(/^([\d.]+)px ([\d.]+)px$/);
        return lengths !== null && Number(lengths[1]) * Number(lengths[2]) < quarter;
      })
    );
  };

  /** As cores atrás de um elemento, ou `null` quando uma camada esconde a resposta. */
  const backgroundsOf = (element) => {
    for (let node = element; node; node = node.parentElement) {
      const style = getComputedStyle(node);
      const image = style.backgroundImage;
      // Um gradiente é pintado sobre a cor de fundo do elemento dele, então ou ele é a resposta ou
      // não há nenhuma: seguir para a cor de baixo mediria uma superfície que ele cobre.
      if (image.includes('gradient(')) {
        return colorsOfGradient(image);
      }
      if (image !== 'none' && !onlySmallMarks(node, style)) {
        return null;
      }
      const solid = parse(style.backgroundColor);
      if (solid?.alpha === 1) {
        return [solid.channels];
      }
      if (!solid || solid.alpha > 0) {
        return null;
      }
    }
    // Nada pintado até a raiz: a tela do navegador, branca no esquema claro que as páginas usam.
    return [[255, 255, 255]];
  };

  /**
   * A cor calculada de um texto é opaca mesmo quando `opacity` deixa o próprio texto mais fraco.
   */
  const isFaded = (element) => {
    for (let node = element; node; node = node.parentElement) {
      if (Number(getComputedStyle(node).opacity) < 1) {
        return true;
      }
    }
    return false;
  };

  return nodes.map(({ selector, name, required }) => {
    const unmeasured = (against) => ({ name, required, ratio: null, against });
    if (!selector) {
      return unmeasured('inside a frame or a shadow tree');
    }
    const element = document.querySelector(selector);
    if (!element) {
      return unmeasured('element not found');
    }
    const foreground = parse(getComputedStyle(element).color);
    if (!foreground || foreground.alpha !== 1 || isFaded(element)) {
      return unmeasured('translucent text');
    }
    const backgrounds = backgroundsOf(element);
    if (!backgrounds) {
      return unmeasured('translucent, pictured or unreadable background');
    }
    const lowest = backgrounds
      .map((background) => ({
        ratio: contrast(foreground.channels, background),
        against: `rgb(${background.map(Math.round).join(', ')})`,
      }))
      .reduce((worst, current) => (current.ratio < worst.ratio ? current : worst));
    return { name, required, ...lowest };
  });
}
