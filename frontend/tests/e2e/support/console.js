/**
 * Collects what a page writes to the console and every failure it raises.
 *
 * A screen is not done because it rendered: a blocked resource, a content security policy
 * violation or an uncaught error leaves the page looking right while something is broken. Tests
 * call `expectClean()` at the end of the paths in which nothing should go wrong.
 */
import { expect } from '@playwright/test';

/**
 * @param {import('@playwright/test').Page} page
 * @returns {{ problems: string[], expectClean: () => void }}
 */
export function watchConsole(page) {
  const problems = [];
  page.on('console', (message) => {
    if (message.type() === 'error' || message.type() === 'warning') {
      problems.push(`${message.type()}: ${message.text()}`);
    }
  });
  page.on('pageerror', (error) => problems.push(`uncaught: ${error.message}`));
  page.on('requestfailed', (request) => {
    // A navigation that replaces the page aborts the requests still in flight; that is not a fault.
    if (request.failure()?.errorText !== 'net::ERR_ABORTED') {
      problems.push(`request failed: ${request.url()} ${request.failure()?.errorText}`);
    }
  });
  return { problems, expectClean: () => expect(problems).toEqual([]) };
}
