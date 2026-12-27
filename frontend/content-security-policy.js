/**
 * Content security policy of the pages, as the development server sends it.
 *
 * The authority is the backend: it writes this header on every page it serves
 * (PageResponseHeaders). The copy here exists so that a page is developed and tested under
 * the same restrictions it will have in production; a violation shows up in the browser console
 * while the code is being written, not after the image is built. A backend test reads this file and
 * fails when the two policies differ, so the copy cannot drift.
 *
 * What the policy allows, and why nothing else:
 *
 *   default-src 'none'      whatever is not listed below is refused;
 *   script-src 'self'       scripts are files of this origin: no inline script, no eval, no CDN;
 *   style-src 'self'        the same for style sheets: no style attribute, no <style> element;
 *   img-src 'self' data:    `data:` is for the small SVG images Bootstrap embeds in its style
 *                           sheet (select arrow, check mark, close button). A data: image cannot
 *                           run script;
 *   font-src 'self'         the typeface is shipped with the application;
 *   connect-src 'self'      the page talks to its own backend only;
 *   frame-ancestors 'none'  the page cannot be framed (clickjacking);
 *   base-uri 'none'         no <base> element can redirect relative addresses;
 *   form-action 'none'      no form navigates: forms are sent by script, so a field typed by a
 *                           person never ends up in an address or in the history.
 *
 * Keep the policy on one line: the backend test compares it as text.
 */
// prettier-ignore
export const DOCUMENT_CONTENT_SECURITY_POLICY = "default-src 'none'; script-src 'self'; style-src 'self'; img-src 'self' data:; font-src 'self'; connect-src 'self'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'";
