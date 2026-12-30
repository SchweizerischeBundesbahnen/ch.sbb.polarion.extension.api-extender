import { afterEach, describe, expect, it, vi } from 'vitest';
import { cleanup, render } from 'vitest-browser-react';
import { page } from 'vitest/browser';
import App from '../src/App';
import { installFetchMock } from './mockFetch';
import { settleBeforeCapture, settleLayout } from './visualHelpers';

// Docker-only snapshots of the Appearance page. There are two, because a project which inherits the configuration of the
// Default Repository shows it disabled, and a project with one of its own shows it editable.

const origUrl = window.location.pathname + window.location.search;

afterEach(() => {
  cleanup();
  vi.unstubAllGlobals();
  window.history.replaceState({}, '', origUrl);
});

describe.skipIf(!__PIXEL_REFERENCES__)('Appearance page visual', () => {
  it.each([
    ['appearance-inherited', ''],
    ['appearance-configured', 'project/elibrary/'],
  ])('%s', async (name, foundIn) => {
    installFetchMock([
      { match: /\/settings\/appearance\/names\?/, json: [{ name: 'Default', scope: foundIn }] },
      { match: /\/names\/Default\/content/, json: { pageBreakPaperSize: true } },
    ]);
    window.history.replaceState({}, '', '?feature=appearance&embedded=true&scope=project/elibrary/');
    await render(<App />);

    await vi.waitFor(() => expect(document.querySelector('#page-break-paper-size')).not.toBeNull());
    const app = document.querySelector('.app') as HTMLElement;
    await settleLayout();
    await page.viewport(1280, Math.ceil(app.scrollHeight) + 40);
    await settleBeforeCapture();
    await expect(page.elementLocator(app)).toMatchScreenshot(name);
  });
});
