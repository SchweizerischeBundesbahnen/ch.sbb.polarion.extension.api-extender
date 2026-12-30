import { afterEach, describe, expect, it, vi } from 'vitest';
import { cleanup, render } from 'vitest-browser-react';
import { userEvent } from 'vitest/browser';
import App from '../src/App';
import { type FetchMock, type Route, installFetchMock, jsonResponse } from './mockFetch';

// The Appearance page: what it saves, and how a project moves between a configuration of its own and the one of the
// Default Repository. Inheriting is the absence of a setting in the project, not a stored flag.

const origUrl = window.location.pathname + window.location.search;

const OWN = [{ name: 'Default', scope: 'project/elibrary/' }];
const INHERITED = [{ name: 'Default', scope: '' }];

/** @param names what `settings/appearance/names` answers: the scope in which each setting was found. */
const routes = (names: { name: string; scope: string }[], pageBreakPaperSize = false): Route[] => [
  { match: /\/settings\/appearance\/names\?/, json: names },
  { match: /\/names\/Default\/content\?.*revision=/, json: { pageBreakPaperSize: !pageBreakPaperSize } },
  { match: /\/names\/Default\/content/, json: { pageBreakPaperSize } },
  { match: /\/settings\/appearance\/default-content/, json: { pageBreakPaperSize: false } },
  {
    match: /\/names\/Default\/revisions/,
    json: [{ name: '42', date: '2026-12-30 10:00', author: 'admin', baseline: '', description: '' }],
  },
  { method: 'PUT', match: /\/names\/Default\/content/ },
  { method: 'DELETE', match: /\/names\/Default/ },
];

const open = async (list: Route[], scope = 'project/elibrary/'): Promise<FetchMock> => {
  const fetchMock = installFetchMock(list);
  window.history.replaceState({}, '', `?feature=appearance&embedded=true&scope=${scope}`);
  await render(<App />);
  return fetchMock;
};

const paperSize = () => document.querySelector<HTMLInputElement>('#page-break-paper-size');
const inherit = () => document.querySelector<HTMLInputElement>('#appearance-inherit');
const options = () => document.querySelector<HTMLFieldSetElement>('.appearance-options');

const button = (label: string) =>
  Array.from(document.querySelectorAll<HTMLElement>('button, .sbb-btn')).find((b) => b.textContent?.trim() === label);

const click = async (label: string) => {
  await vi.waitFor(() => expect(button(label)).toBeTruthy());
  await userEvent.click(button(label)!);
};

const requests = (fetchMock: FetchMock, method: string) =>
  fetchMock.mock.calls.filter(([, init]) => init?.method === method);

const shown = () => vi.waitFor(() => expect(paperSize()).toBeTruthy());

afterEach(() => {
  cleanup();
  vi.unstubAllGlobals();
  window.history.replaceState({}, '', origUrl);
});

describe('Appearance page', () => {
  it('saves the option in the project it is opened in', async () => {
    const fetchMock = await open(routes(OWN));
    await shown();
    expect(paperSize()!.checked).toBe(false);

    await userEvent.click(paperSize()!);
    await click('Save');

    await vi.waitFor(() => expect(document.body.textContent).toContain('Data successfully saved.'));
    const [[url, init]] = requests(fetchMock, 'PUT');
    expect(url).toContain('scope=project%2Felibrary%2F');
    expect(JSON.parse(String(init!.body))).toEqual({ pageBreakPaperSize: true });
  });

  it('shows the values a project inherits, and does not let them be edited', async () => {
    await open(routes(INHERITED, true));
    await shown();

    expect(inherit()!.checked).toBe(true);
    expect(paperSize()!.checked).toBe(true);
    expect(options()!.disabled).toBe(true);
  });

  it('gives a project a configuration of its own', async () => {
    const fetchMock = await open(routes(INHERITED, true));
    await shown();

    await userEvent.click(inherit()!);
    await userEvent.click(paperSize()!);
    await click('Save');

    await vi.waitFor(() => expect(requests(fetchMock, 'PUT')).toHaveLength(1));
    expect(JSON.parse(String(requests(fetchMock, 'PUT')[0][1]!.body))).toEqual({ pageBreakPaperSize: false });
  });

  it('deletes the configuration of a project which goes back to inheriting', async () => {
    const fetchMock = await open(routes(OWN));
    await shown();
    expect(inherit()!.checked).toBe(false);

    await userEvent.click(inherit()!);
    await click('Save');

    await vi.waitFor(() => expect(requests(fetchMock, 'DELETE')).toHaveLength(1));
    expect(requests(fetchMock, 'DELETE')[0][0]).toContain('scope=project%2Felibrary%2F');
    expect(requests(fetchMock, 'PUT')).toHaveLength(0);
  });

  it('deletes nothing when the project already inherits', async () => {
    const fetchMock = await open(routes(INHERITED));
    await shown();

    await click('Save');

    await vi.waitFor(() => expect(document.body.textContent).toContain('now uses the configuration'));
    expect(requests(fetchMock, 'DELETE')).toHaveLength(0);
    expect(requests(fetchMock, 'PUT')).toHaveLength(0);
  });

  it('offers no inheriting in the Default Repository', async () => {
    await open(routes(INHERITED), '');
    await shown();

    expect(inherit()).toBeNull();
    expect(options()!.disabled).toBe(false);
  });

  it('shows the message of the server when a save fails', async () => {
    await open([
      { method: 'PUT', match: /content/, status: 403, json: { message: 'No permission to save' } },
      ...routes(OWN),
    ]);
    await shown();

    await click('Save');

    await vi.waitFor(() => expect(document.body.textContent).toContain('No permission to save'));
  });

  it('loads the default values without saving them', async () => {
    const fetchMock = await open(routes(OWN, true));
    await shown();
    expect(paperSize()!.checked).toBe(true);

    await click('Default');
    await click('OK');

    await vi.waitFor(() => expect(paperSize()!.checked).toBe(false));
    expect(requests(fetchMock, 'PUT')).toHaveLength(0);
  });

  it('reverts the changes on Cancel', async () => {
    await open(routes(OWN));
    await shown();
    await userEvent.click(paperSize()!);

    await click('Cancel');
    await click('OK');

    await vi.waitFor(() => expect(paperSize()!.checked).toBe(false));
  });

  it('loads a revision without saving it', async () => {
    const fetchMock = await open(routes(OWN));
    await shown();

    await click('Revisions');
    await vi.waitFor(() => expect(document.querySelector('.revert-to-revision-button')).not.toBeNull());
    await userEvent.click(document.querySelector('.revert-to-revision-button')!);

    await vi.waitFor(() => expect(paperSize()!.checked).toBe(true));
    expect(requests(fetchMock, 'PUT')).toHaveLength(0);
  });

  it('offers Retry instead of the form until the configuration was read', async () => {
    let fail = true;
    await open([
      {
        match: /\/names\/Default\/content/,
        respond: () => (fail ? jsonResponse({}, 500) : jsonResponse({ pageBreakPaperSize: true })),
      },
      ...routes(OWN),
    ]);
    await vi.waitFor(() => expect(document.body.textContent).toContain('Error occurred loading the data'));
    expect(paperSize()).toBeNull();
    expect(button('Save')).toBeUndefined();

    fail = false;
    await click('Retry');

    await shown();
    expect(paperSize()!.checked).toBe(true);
    expect(document.body.textContent).not.toContain('Error occurred loading the data');
  });
});
