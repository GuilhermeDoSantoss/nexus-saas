/**
 * Políticas de segurança de conteúdo das páginas, como o servidor de desenvolvimento as envia.
 *
 * A autoridade é o backend: é ele que escreve este cabeçalho em toda página que serve
 * (PageResponseHeaders). A cópia existe para uma página ser escrita e testada sob as mesmas
 * restrições que terá em produção: uma violação aparece no console do navegador enquanto o código é
 * escrito, e não depois de a imagem estar construída. Um teste do backend lê este arquivo e reprova
 * quando os textos diferem, então a cópia não se afasta.
 *
 * O que a política de toda página permite, e por que mais nada:
 *
 *   default-src 'none'      o que não está listado abaixo é recusado;
 *   script-src 'self'       scripts são arquivos desta origem: nenhum na própria página, nenhum
 *                           eval, nenhuma CDN;
 *   style-src 'self'        o mesmo para folhas de estilo: nem atributo style nem elemento <style>;
 *   img-src 'self' data:    `data:` é para as imagens SVG pequenas que o Bootstrap embute na folha
 *                           de estilo dele (seta de seleção, marca de conferido, botão de fechar).
 *                           Uma imagem data: não executa script;
 *   font-src 'self'         a fonte vai junto com a aplicação;
 *   connect-src 'self'      a página só fala com o próprio backend;
 *   frame-ancestors 'none'  a página não pode ser posta em um quadro (clickjacking);
 *   base-uri 'none'         nenhum elemento <base> redireciona endereços relativos;
 *   form-action 'none'      nenhum formulário navega: eles são enviados por script, então o que a
 *                           pessoa digitou nunca acaba em um endereço nem no histórico.
 *
 * Cada política fica em uma linha só: o teste do backend as compara como texto.
 */
// prettier-ignore
export const DOCUMENT_CONTENT_SECURITY_POLICY = "default-src 'none'; script-src 'self'; style-src 'self'; img-src 'self' data:; font-src 'self'; connect-src 'self'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'";

/**
 * A política da página de contratação: a de cima, mais um arquivo, a biblioteca com que o PagBank
 * cifra o cartão (GOV-20).
 *
 * O backend só a envia quando o provedor em uso pede um cartão; nos outros casos a página recebe a
 * de cima. O servidor de desenvolvimento a envia sempre, porque não sabe qual é o provedor, e é sob
 * ela que o caminho do cartão precisa funcionar.
 */
// prettier-ignore
export const CHECKOUT_CONTENT_SECURITY_POLICY = "default-src 'none'; script-src 'self' https://assets.pagseguro.com.br/checkout-sdk-js/rc/dist/browser/pagseguro.min.js; style-src 'self'; img-src 'self' data:; font-src 'self'; connect-src 'self'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'";
