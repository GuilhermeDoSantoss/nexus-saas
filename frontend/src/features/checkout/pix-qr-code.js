/**
 * O QR Code de um Pix, desenhado na própria página.
 *
 * O provedor oferece o endereço de uma imagem pronta. Ela não é usada: pedir a imagem diria a um
 * servidor de fora quem está pagando e quando, e a política de segurança da página não permite
 * imagem de outra origem. O código Copia e Cola tem tudo o que o desenho precisa.
 *
 * O desenho é um único caminho SVG, com um retângulo por sequência de módulos escuros. As cores vêm
 * da folha de estilo, e são sempre escuro sobre branco: é o contraste que os leitores esperam.
 */
import { encode } from 'uqr';

const SVG = 'http://www.w3.org/2000/svg';

/** A margem clara em volta do desenho, em módulos: a que a norma do QR Code pede. */
const QUIET_ZONE = 4;

/**
 * Cria o desenho.
 *
 * @param {string} code o código Copia e Cola
 * @param {{ label: string }} options `label` é o nome da imagem para um leitor de tela, que não a
 *   lê: quem o usa copia o código, ao lado
 * @returns {SVGElement}
 */
export function qrCode(code, { label }) {
  // Correção de erro média: resiste a reflexo na tela sem deixar os módulos pequenos demais.
  const { data, size } = encode(code, { ecc: 'M', border: QUIET_ZONE });
  let path = '';
  data.forEach((row, y) => {
    let x = 0;
    while (x < size) {
      const start = x;
      while (x < size && row[x]) {
        x += 1;
      }
      if (x > start) {
        path += `M${start} ${y}h${x - start}v1h-${x - start}z`;
      }
      x += 1;
    }
  });

  const drawing = document.createElementNS(SVG, 'path');
  drawing.setAttribute('d', path);
  const svg = document.createElementNS(SVG, 'svg');
  svg.setAttribute('class', 'nx-qr-code');
  svg.setAttribute('viewBox', `0 0 ${size} ${size}`);
  // Sem suavizar as bordas: módulos vizinhos não podem ficar com um fio claro entre eles.
  svg.setAttribute('shape-rendering', 'crispEdges');
  svg.setAttribute('role', 'img');
  svg.setAttribute('aria-label', label);
  svg.append(drawing);
  return svg;
}
