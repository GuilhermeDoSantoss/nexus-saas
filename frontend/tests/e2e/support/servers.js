/**
 * Onde os testes de navegador encontram cada tipo de página.
 *
 * As páginas do produto são testadas como são entregues: o `vite preview` serve a saída do build
 * (`dist/`), os mesmos arquivos que a imagem da aplicação leva, e assim um defeito que só existe no
 * bundle (a ordem das folhas de estilo, um pedaço que não carrega, uma violação da política de
 * conteúdo pela saída do build) reprova um teste. A referência do design system é uma ferramenta de
 * desenvolvimento que fica fora do build de propósito, e por isso é testada onde ela vive, no
 * servidor de desenvolvimento. Os dois servidores enviam os cabeçalhos de página da produção
 * (vite.config.js).
 */

/** A saída do build servida pelo `vite preview`: todas as páginas do produto. */
export const BUILT_PAGES_URL = 'http://localhost:4173';

/** O servidor de desenvolvimento: a referência do design system. */
export const DEVELOPMENT_URL = 'http://localhost:5173';
