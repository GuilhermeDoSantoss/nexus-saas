/**
 * Pages that show data of a session must not come back from the browser's history as they were.
 *
 * Going back or forward, a browser may restore a page from its back/forward cache: the document
 * reappears exactly as it was left, scripts frozen in place, and no request is made. For a page
 * behind the session that means showing the data of a session that may have ended since (the
 * person signed out and pressed Back), with controls still in the state they had when the page was
 * left. The page cannot find out by itself, because nothing runs again and nothing is fetched.
 *
 * The `pageshow` event is what does run, with `persisted` true for a restored page. The page is
 * then loaded again, so it asks the backend for the session like any first visit, and is hidden
 * meanwhile so the stale content is not even flashed.
 */

/**
 * Reloads the page whenever the browser restores it from the back/forward cache.
 *
 * Call once, from the script of every page that renders session data.
 *
 * @param {object} [options]
 * @param {() => void} [options.reload] loads the page again; replaceable so the rule can be tested
 * @returns {void}
 */
export function reloadWhenRestoredFromHistory({ reload = () => window.location.reload() } = {}) {
  window.addEventListener('pageshow', (event) => {
    if (event.persisted) {
      document.documentElement.hidden = true;
      reload();
    }
  });
}
