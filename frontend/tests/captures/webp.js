/**
 * Conversão das capturas para WebP, usada pelos dois scripts desta pasta.
 *
 * O codificador é o do próprio navegador que fez a captura: nenhuma dependência de imagem entra no
 * projeto por causa das telas da documentação e da página de entrada.
 */

const WEBP_QUALITY = 0.84;

/**
 * Converte um PNG para WebP na largura pedida.
 *
 * @param {import('@playwright/test').Page} page uma página em branco
 * @param {Buffer} png
 * @param {number} ratio 1 mantém a largura; 0,5 fica com a metade
 * @returns {Promise<{ bytes: Buffer, width: number, height: number }>}
 */
export async function toWebp(page, png, ratio) {
  const { data, width, height } = await page.evaluate(
    async ([base64, scale, quality]) => {
      const image = new Image();
      image.src = `data:image/png;base64,${base64}`;
      await image.decode();
      const canvas = document.createElement('canvas');
      canvas.width = Math.round(image.naturalWidth * scale);
      canvas.height = Math.round(image.naturalHeight * scale);
      const drawing = canvas.getContext('2d');
      drawing.imageSmoothingQuality = 'high';
      drawing.drawImage(image, 0, 0, canvas.width, canvas.height);
      return {
        data: canvas.toDataURL('image/webp', quality).split(',')[1],
        width: canvas.width,
        height: canvas.height,
      };
    },
    [png.toString('base64'), ratio, WEBP_QUALITY],
  );
  return { bytes: Buffer.from(data, 'base64'), width, height };
}
