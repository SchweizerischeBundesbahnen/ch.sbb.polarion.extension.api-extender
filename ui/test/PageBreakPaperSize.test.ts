import { afterEach, describe, expect, it, vi } from 'vitest';
import script from '../../src/main/resources/webapp/api-extender-app/js/page-break-paper-size.js?raw';
import type { FetchMock } from './mockFetch';

// page-break-paper-size.js adds "Paper Size" to the context menu of a page break in the LiveDoc editor. It is a plain
// script of the main Polarion page, not a part of the app. Each test runs it in a page of its own, an iframe, because it
// listens to the page for as long as the page lives.
//
// The tests draw what the script relies on the way Polarion does: the page break in the iframe of the editor, the menu as
// a GWT menu bar in a popup of the main page, and its Orientation submenu as a second popup.

const PAGE_BREAK_ID = 'polarion_wiki macro name=page_break;params=uid=1';
const MENU_ITEM = 'td[role="menuitem"]';
const ON = { pageBreakPaperSize: true };
const OFF = { pageBreakPaperSize: false };

type PolarionWindow = Window & typeof globalThis;

const menuItem = (label: string, submenu: boolean, disabled = false): string =>
  `<tr><td class="polarion-MenuButton${disabled ? ' polarion-MenuButton-disabled' : ''}" role="menuitem"${submenu ? ' aria-haspopup="true"' : ''}>` +
  `<span class="polarion-MenuButton-Label">${label}</span></td>` +
  (submenu ? '<td class="subMenuIcon"></td>' : '') +
  '</tr>';

const documentWithPageBreak = (paperSize: string | null = null, landscape = false): string =>
  `<p>Text</p><div class="polarion-dle-pageBreak" id="${PAGE_BREAK_ID}" data-is-landscape="${landscape}"` +
  (paperSize === null ? '' : ` data-paper-size="${paperSize}"`) +
  '><img id="polarion_type_icon"></div>';

const labels = (items: Iterable<Element>): (string | null)[] => Array.from(items, (item) => item.textContent);

const mouse = (type: string, target: Element): void => {
  const { MouseEvent } = target.ownerDocument.defaultView!;
  target.dispatchEvent(new MouseEvent(type, { bubbles: true, cancelable: true }));
};

/** Lets the observer report an added popup, and the answer of the server arrive. */
const settle = (): Promise<void> => new Promise((resolve) => setTimeout(resolve, 0));

interface MenuOptions {
  orientationDisabled?: boolean;
  /** Whether hovering Orientation opens its submenu, as it does in the Polarion this was written for. */
  orientationSubmenu?: boolean;
  /** Called with a click on Portrait or Landscape, while Polarion turns the page break. */
  onPick?: () => void;
}

class PolarionPage {
  readonly frame = document.createElement('iframe');
  /** Answers without a real body, which would take the browser an unknown time to read. */
  readonly fetch: FetchMock = vi.fn(() => {
    const response = { ok: this.status === 200, status: this.status, json: () => Promise.resolve(this.appearance) };
    return Promise.resolve(response as Response);
  });
  readonly error = vi.fn();
  /** The orientations picked in Polarion's own submenu. */
  readonly picked: (string | null)[] = [];
  /** The one popup which Polarion opens every such menu in: it draws the menu anew, and keeps what else is in the popup. */
  private popup: HTMLElement | null = null;

  constructor(
    public appearance: unknown = ON,
    public status = 200,
  ) {
    this.frame.style.cssText = 'width:1000px;height:600px;border:0';
    document.body.appendChild(this.frame);
    this.goTo('elibrary');
    this.window.fetch = this.fetch;
    this.window.console.error = this.error;
    this.load();
  }

  get window(): PolarionWindow {
    return this.frame.contentWindow as PolarionWindow;
  }

  get document(): Document {
    return this.frame.contentDocument!;
  }

  get menu(): HTMLElement | null {
    return this.document.getElementById('api-extender-paper-size-menu');
  }

  get row(): HTMLElement | null {
    return this.document.getElementById('api-extender-paper-size');
  }

  load(): void {
    const tag = this.document.createElement('script');
    tag.textContent = script;
    this.document.body.appendChild(tag);
  }

  goTo(projectId: string): void {
    this.window.location.hash = `#/project/${projectId}/wiki/Specification/Test`;
  }

  /** The iframe of an open document with a page break in it. */
  openDocument(paperSize: string | null = null, landscape = false): HTMLElement {
    this.document.querySelectorAll('iframe').forEach((editor) => editor.remove());
    const editor = this.document.createElement('iframe');
    editor.className = 'polarion-dle-RichTextArea';
    this.document.body.appendChild(editor);
    editor.contentDocument!.body.innerHTML = documentWithPageBreak(paperSize, landscape);
    return editor.contentDocument!.querySelector<HTMLElement>('.polarion-dle-pageBreak')!;
  }

  /** A mousedown on the element, and the menu which Polarion opens for it. */
  async openMenu(
    pressed: Element,
    { orientationDisabled = false, orientationSubmenu = true, onPick = () => {} }: MenuOptions = {},
  ): Promise<HTMLElement> {
    this.closeMenu();
    mouse('mousedown', pressed);
    if (!this.popup) {
      this.popup = this.document.createElement('div');
      this.popup.className = 'polarion-dle-TypeIconContextPopup';
      this.popup.innerHTML = '<div class="popupContent"></div>';
    }
    const popup = this.popup;
    popup.querySelector('.popupContent')!.innerHTML =
      '<div role="menubar" class="polarion-MenuButton-Menu"><table><tbody>' +
      menuItem('Delete', false) +
      menuItem('Insert', true) +
      menuItem('Orientation', true, orientationDisabled) +
      '</tbody></table></div>';
    const [remove, , orientation] = popup.querySelectorAll<HTMLElement>(MENU_ITEM);
    if (orientationSubmenu) {
      orientation.addEventListener('mouseover', () => this.openOrientation(onPick));
    }
    // Hovering an item without a submenu is what closes the open submenu of Polarion
    remove.addEventListener('mouseover', () => this.polarionSubmenus().forEach((open) => open.remove()));
    this.document.body.appendChild(popup);
    await settle();
    return popup;
  }

  /** Closes the menu the way a click beside it does. */
  closeMenu(): void {
    this.popup?.remove();
  }

  /** Opens the paper sizes in the menu of the page break, and returns the items. */
  async openPaperSizes(pageBreak: Element, options?: MenuOptions): Promise<HTMLElement[]> {
    await this.openMenu(pageBreak, options);
    mouse('mouseover', this.row!);
    return Array.from(this.menu!.querySelectorAll<HTMLElement>(MENU_ITEM));
  }

  async choose(pageBreak: Element, paperSize: string, options?: MenuOptions): Promise<void> {
    const items = await this.openPaperSizes(pageBreak, options);
    mouse(
      'click',
      items.find((item) => item.textContent === paperSize)!,
    );
  }

  polarionSubmenus(): HTMLElement[] {
    return Array.from(this.document.querySelectorAll<HTMLElement>('.gwt-MenuBarPopup')).filter(
      (popup) => popup !== this.menu,
    );
  }

  private openOrientation(onPick: () => void): void {
    const submenu = this.document.createElement('div');
    submenu.className = 'gwt-MenuBarPopup';
    submenu.innerHTML = `<table><tbody>${menuItem('Portrait', false)}${menuItem('Landscape', false)}</tbody></table>`;
    submenu.querySelectorAll(MENU_ITEM).forEach((item) =>
      item.addEventListener('click', () => {
        this.picked.push(item.textContent);
        onPick();
      }),
    );
    this.document.body.appendChild(submenu);
  }
}

const checked = (items: HTMLElement[]) => labels(items.filter((item) => item.querySelector('img')));

let page: PolarionPage;

afterEach(() => page.frame.remove());

describe('Paper Size in the context menu of a page break', () => {
  it('comes after Orientation', async () => {
    page = new PolarionPage();
    const popup = await page.openMenu(page.openDocument().querySelector('img')!);

    expect(labels(popup.querySelectorAll('.polarion-MenuButton-Label'))).toEqual([
      'Delete',
      'Insert',
      'Orientation',
      'Paper Size',
    ]);
    expect(page.row!.getAttribute('aria-haspopup')).toBe('true');
  });

  it('is added once however often the script is loaded', async () => {
    page = new PolarionPage();
    page.load();
    const popup = await page.openMenu(page.openDocument());

    expect(page.fetch).toHaveBeenCalledTimes(1);
    expect(popup.querySelectorAll(MENU_ITEM)).toHaveLength(4);
  });

  // Polarion opens a LiveDoc this way: the iframe has a temporary document first
  it('is there after the editor replaced the document in its iframe', async () => {
    page = new PolarionPage();
    page.openDocument();
    const editor = page.document.querySelector('iframe')!;
    const loaded = new Promise((resolve) => editor.addEventListener('load', resolve, { once: true }));
    editor.srcdoc = documentWithPageBreak('A3');
    await loaded;

    await page.openMenu(editor.contentDocument!.querySelector('.polarion-dle-pageBreak')!);

    expect(page.row).not.toBeNull();
  });

  it('is not in the menu of anything else', async () => {
    page = new PolarionPage();
    await page.openMenu(page.openDocument().ownerDocument.querySelector('p')!);

    expect(page.row).toBeNull();
  });

  it('shows the paper sizes on hover, with a checkmark at the one of the page break', async () => {
    page = new PolarionPage();
    const items = await page.openPaperSizes(page.openDocument('A3'));

    expect(labels(items)).toEqual([
      'Default',
      'A5',
      'A4',
      'A3',
      'B5',
      'B4',
      'JIS-B5',
      'JIS-B4',
      'Letter',
      'Legal',
      'Ledger',
    ]);
    expect(checked(items)).toEqual(['A3']);
    // A mousedown outside the popup of the menu makes Polarion close the menu
    expect(page.document.querySelector('.polarion-dle-TypeIconContextPopup')!.contains(page.menu)).toBe(true);
  });

  it('closes the Orientation submenu when the paper sizes open', async () => {
    page = new PolarionPage();
    const popup = await page.openMenu(page.openDocument());
    mouse('mouseover', popup.querySelectorAll(MENU_ITEM)[2]);
    expect(page.polarionSubmenus()).toHaveLength(1);

    mouse('mouseover', page.row!);

    expect(page.polarionSubmenus()).toHaveLength(0);
    expect(page.menu).not.toBeNull();
  });

  it('closes the paper sizes when the pointer goes to another row', async () => {
    page = new PolarionPage();
    await page.openPaperSizes(page.openDocument());

    mouse('mouseover', page.document.querySelector(MENU_ITEM)!);

    expect(page.menu).toBeNull();
  });

  it.each([
    ['another page break', '.polarion-dle-pageBreak'],
    ['anything else', 'p'],
  ])('leaves no paper sizes in the menu of %s when it was closed without choosing one', async (_, next) => {
    page = new PolarionPage();
    const pageBreak = page.openDocument('A3');
    await page.openPaperSizes(pageBreak);
    page.closeMenu();

    await page.openMenu(pageBreak.ownerDocument.querySelector(next)!);

    expect(page.menu).toBeNull();
  });

  it('keeps the paper sizes inside the window', async () => {
    page = new PolarionPage();
    const popup = await page.openMenu(page.openDocument());
    popup.style.cssText = 'position:fixed;left:0;bottom:0';

    mouse('mouseover', page.row!);

    expect(page.menu!.getBoundingClientRect().height).toBeGreaterThan(0);
    expect(page.menu!.getBoundingClientRect().bottom).toBeLessThanOrEqual(page.window.innerHeight);
  });

  it('opens no paper sizes where the orientation cannot be changed', async () => {
    page = new PolarionPage();
    await page.openMenu(page.openDocument(), { orientationDisabled: true });

    mouse('mouseover', page.row!);

    expect(page.menu).toBeNull();
  });
});

describe('Choosing a paper size', () => {
  it.each([
    ['Letter', 'LETTER'],
    ['JIS-B5', 'JIS_B5'],
  ])('stores %s as %s', async (label, value) => {
    page = new PolarionPage();
    const pageBreak = page.openDocument();

    await page.choose(pageBreak, label);

    expect(pageBreak.getAttribute('data-paper-size')).toBe(value);
    expect(page.menu).toBeNull();
  });

  // The command of Polarion is what makes the editor save the page break
  it.each([
    [false, 'Portrait'],
    [true, 'Landscape'],
  ])('picks the orientation which the page break has (landscape: %s)', async (landscape, orientation) => {
    page = new PolarionPage();

    await page.choose(page.openDocument(null, landscape), 'A3');

    expect(page.picked).toEqual([orientation]);
  });

  // Undo puts back the element as it was when the command started
  it('changes the page break only after that command, and never its id', async () => {
    page = new PolarionPage();
    const pageBreak = page.openDocument();
    const before = pageBreak.outerHTML;
    let whenPicked = '';

    await page.choose(pageBreak, 'A3', { onPick: () => (whenPicked = pageBreak.outerHTML) });

    expect(whenPicked).toBe(before);
    expect(pageBreak.id).toBe(PAGE_BREAK_ID);
  });

  it('moves the checkmark, and removes the paper size with Default', async () => {
    page = new PolarionPage();
    const pageBreak = page.openDocument('A3');

    await page.choose(pageBreak, 'B4');
    expect(checked(await page.openPaperSizes(pageBreak))).toEqual(['B4']);

    await page.choose(pageBreak, 'Default');
    expect(checked(await page.openPaperSizes(pageBreak))).toEqual(['Default']);
    expect(pageBreak.hasAttribute('data-paper-size')).toBe(false);
  });

  it('leaves the page break as it was when it cannot make the editor save it', async () => {
    page = new PolarionPage();
    const pageBreak = page.openDocument();

    // An Orientation which opens no submenu, as a later Polarion might draw its menu
    await page.choose(pageBreak, 'A3', { orientationSubmenu: false });

    expect(pageBreak.hasAttribute('data-paper-size')).toBe(false);
    expect(page.error).toHaveBeenCalledWith(expect.stringContaining('Orientation submenu'));
  });
});

describe('The label of a page break', () => {
  const label = (pageBreak: HTMLElement) =>
    pageBreak.ownerDocument.defaultView!.getComputedStyle(pageBreak, '::after').content;

  it('names the paper size, without becoming a part of the document', async () => {
    page = new PolarionPage();
    const pageBreak = page.openDocument('JIS_B5');
    const body = pageBreak.ownerDocument.body.innerHTML;
    await settle();

    expect(label(pageBreak)).toBe('"JIS-B5"');
    expect(pageBreak.ownerDocument.body.innerHTML).toBe(body);
  });

  it.each<[string, string | null, unknown]>([
    ['there is no paper size', null, ON],
    ['the paper size is unknown', 'A0', ON],
    ['the option is off', 'A3', OFF],
  ])('is not there when %s', async (_, paperSize, appearance) => {
    page = new PolarionPage(appearance);
    const pageBreak = page.openDocument(paperSize);
    await settle();

    expect(label(pageBreak)).toBe('none');
  });
});

describe('Where the paper sizes are offered', () => {
  it.each<[string, unknown, number, number]>([
    ['switched off', OFF, 200, 0],
    ['not known because of an error', {}, 500, 1],
  ])('nowhere when the option is %s', async (_, appearance, status, errors) => {
    page = new PolarionPage(appearance, status);
    await page.openMenu(page.openDocument('A3'));

    expect(page.row).toBeNull();
    expect(page.error).toHaveBeenCalledTimes(errors);
  });

  it('asks for the project of the document', async () => {
    page = new PolarionPage();
    page.openDocument();

    expect(page.fetch.mock.calls.map(([url]) => url)).toEqual([
      '/polarion/api-extender/rest/internal/settings/appearance/names/Default/content?scope=project%2Felibrary%2F',
    ]);
  });

  it('asks again for the next document, so a changed option needs no reload', async () => {
    page = new PolarionPage(OFF);
    await page.openMenu(page.openDocument());
    expect(page.row).toBeNull();

    page.appearance = ON;
    page.goTo('drivepilot');
    await page.openMenu(page.openDocument());

    expect(page.row).not.toBeNull();
    expect(page.fetch.mock.calls.at(-1)![0]).toContain('scope=project%2Fdrivepilot%2F');
  });
});
