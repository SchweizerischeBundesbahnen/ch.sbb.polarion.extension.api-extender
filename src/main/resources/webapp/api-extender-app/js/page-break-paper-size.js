/*
 * "Paper Size" in the context menu of a page break in the LiveDoc editor.
 *
 * Polarion lets a page break turn the section above it to landscape (Orientation, in the context menu of the page break).
 * This adds the paper size of that section next to the orientation, so that a wide table can get a bigger page of its own.
 * The extension only stores the paper size. The exporters read it.
 *
 * Polarion has no extension point for that menu, so the row is added when the menu opens, the way Polarion draws it:
 * a GWT menu bar in a popup of the main page. The page break itself is in the iframe of the editor, and the mousedown
 * which opens the menu tells which page break the menu is for.
 *
 * The paper size is the attribute data-paper-size of the page break, next to Polarion's own attribute of the orientation.
 * The editor sends it with the page break when it saves. The server would drop it, because it writes a page break back with
 * the attributes it knows, so the extension weaves that class (PageBreakPartWeaver.java).
 *
 * A paper size is chosen with a command of Polarion's own: the orientation the page break already has, picked in the
 * Orientation submenu. This marks the page break as changed, whether or not it changes. Undo puts back the whole element as
 * it was before the command, so the attribute is set when the command is done.
 *
 * The row is there only where an administrator switched it on (Appearance page).
 *
 * Loaded by api-extender-ui.js into the main Polarion page, where Polarion draws the menu. It runs there once and outlasts the
 * documents opened, while the iframe of the editor is made anew for every one of them.
 */
(function () {
    'use strict';

    if (window.apiExtenderPageBreakPaperSize) {
        return;
    }

    const PAPER_SIZE = 'data-paper-size';
    // The setting of the Appearance page, with the one of the repository for a project which has none of its own
    const APPEARANCE_URL = '/polarion/api-extender/rest/internal/settings/appearance/names/Default/content?scope=';

    // The ids are the values of the attribute, a contract with the exporters (see USER_GUIDE.md)
    const PAPER_SIZES = [
        {id: 'A5', name: 'A5'},
        {id: 'A4', name: 'A4'},
        {id: 'A3', name: 'A3'},
        {id: 'B5', name: 'B5'},
        {id: 'B4', name: 'B4'},
        {id: 'JIS_B5', name: 'JIS-B5'},
        {id: 'JIS_B4', name: 'JIS-B4'},
        {id: 'LETTER', name: 'Letter'},
        {id: 'LEGAL', name: 'Legal'},
        {id: 'LEDGER', name: 'Ledger'},
    ];

    const EDITOR_FRAME = 'iframe.polarion-dle-RichTextArea';
    const PAGE_BREAK = '.polarion-dle-pageBreak';
    const CONTEXT_POPUP = 'polarion-dle-TypeIconContextPopup';
    const SUBMENU_POPUP = 'gwt-MenuBarPopup';
    const MENU_ITEM = 'td[role="menuitem"]';
    const SELECTED = 'polarion-MenuButton-selected';
    const SUBMENU_ICON_SELECTED = 'subMenuIcon-selected';
    const CHECKMARK = '/polarion/ria/images/bubble_panel/checkmark.png';

    const ROW_ID = 'api-extender-paper-size';
    const MENU_ID = 'api-extender-paper-size-menu';

    const watchedDocuments = new WeakSet();
    let pressedPageBreak = null; // the page break the last mousedown in the editor was on, if it was on one
    let projectId = null; // the project whose appearance was read last
    let offered = Promise.resolve(false); // whether that project offers the paper sizes

    /** The paper size of the page break, or null for the one of the whole document. */
    function paperSizeOf(pageBreak) {
        const size = pageBreak.getAttribute(PAPER_SIZE);
        return PAPER_SIZES.some(known => known.id === size) ? size : null;
    }

    function dispatchMouse(type, element) {
        element.dispatchEvent(new MouseEvent(type, {bubbles: true, cancelable: true}));
    }

    /** Polarion's own submenu (of Insert or Orientation) which is open, if one is. */
    function openSubmenu() {
        return Array.from(document.getElementsByClassName(SUBMENU_POPUP)).find(popup => popup.id !== MENU_ID) || null;
    }

    function isDisabled(item) {
        return /disabled/i.test(item.className);
    }

    function editorDocumentOf(frame) {
        try {
            return frame.contentDocument;
        } catch (e) {
            return null; // not the editor of this origin
        }
    }

    /** The current project, from the location hash of Polarion, or '' outside a project. */
    function currentProjectId() {
        const match = /\/project\/([\w.-]+)/.exec(window.location.hash);
        return match ? match[1] : '';
    }

    /** Read again for every document opened, so a change on the Appearance page needs no reload of the Polarion page. */
    function readAppearance() {
        projectId = currentProjectId();
        offered = fetch(APPEARANCE_URL + encodeURIComponent(projectId ? 'project/' + projectId + '/' : ''), {cache: 'no-store'})
            .then(response => response.ok ? response.json() : Promise.reject(new Error('HTTP ' + response.status)))
            .then(appearance => appearance.pageBreakPaperSize === true)
            .catch(function (error) {
                console.error('[api-extender] Cannot read whether to offer the paper size of page breaks, so the menu does not offer it.', error);
                return false;
            });
    }

    /**
     * Writes the paper size on the grey bar which Polarion draws for a page break. It is a stylesheet in the head, because
     * the editor saves the body.
     */
    function labelPageBreaks(editorDocument) {
        const label = value => PAGE_BREAK + '[' + PAPER_SIZE + (value ? '="' + value + '"' : '') + ']::after';
        const style = editorDocument.createElement('style');
        style.textContent = label() + ' {position: absolute; top: 5px; inset-inline-start: 40px; font: 10px/11px sans-serif; color: #555;}\n'
            + PAPER_SIZES.map(size => label(size.id) + ' {content: "' + size.name + '";}').join('\n');
        editorDocument.head.appendChild(style);
    }

    function watchEditor(frame) {
        const editorDocument = editorDocumentOf(frame);
        if (!editorDocument) {
            return;
        }
        const opened = !watchedDocuments.has(editorDocument);
        if (opened || projectId !== currentProjectId()) {
            readAppearance();
        }
        if (!opened) {
            return;
        }
        watchedDocuments.add(editorDocument);
        offered.then(yes => yes && labelPageBreaks(editorDocument));
        editorDocument.addEventListener('mousedown', function (event) {
            const target = event.target;
            pressedPageBreak = target && typeof target.closest === 'function' ? target.closest(PAGE_BREAK) : null;
        }, true);
    }

    function watchEditors() {
        document.querySelectorAll(EDITOR_FRAME).forEach(watchEditor);
    }

    /**
     * The rows of Polarion's submenus, with its look: the frame of a GWT menu popup around a menu bar, an item
     * with a checkmark for the paper size the page break has and an item without an icon for every other one.
     */
    function buildMenu(current, choose) {
        const menu = document.createElement('div');
        menu.id = MENU_ID;
        menu.className = SUBMENU_POPUP + ' polarion-MenuButton-MenuPopup';
        menu.style.position = 'absolute';
        menu.style.overflow = 'visible';
        menu.style.zIndex = '110';
        // Positioned in the narrow popup of the menu, which would otherwise fold a checkmark and its label apart
        menu.style.whiteSpace = 'nowrap';
        menu.innerHTML = '<div><table cellspacing="0" cellpadding="0"><tbody>'
            + '<tr class="menuPopupTop"><td class="menuPopupTopLeft"><div class="menuPopupTopLeftInner"></div></td>'
            + '<td class="menuPopupTopCenter"><div class="menuPopupTopCenterInner"></div></td>'
            + '<td class="menuPopupTopRight"><div class="menuPopupTopRightInner"></div></td></tr>'
            + '<tr class="menuPopupMiddle"><td class="menuPopupMiddleLeft"><div class="menuPopupMiddleLeftInner"></div></td>'
            + '<td class="menuPopupMiddleCenter"><div class="menuPopupMiddleCenterInner menuPopupContent">'
            + '<div role="menubar" class="polarion-MenuButton-Menu polarion-MenuButton-Menu-vertical"><table><tbody></tbody></table></div>'
            + '</div></td>'
            + '<td class="menuPopupMiddleRight"><div class="menuPopupMiddleRightInner"></div></td></tr>'
            + '<tr class="menuPopupBottom"><td class="menuPopupBottomLeft"><div class="menuPopupBottomLeftInner"></div></td>'
            + '<td class="menuPopupBottomCenter"><div class="menuPopupBottomCenterInner"></div></td>'
            + '<td class="menuPopupBottomRight"><div class="menuPopupBottomRightInner"></div></td></tr>'
            + '</tbody></table></div>';

        const rows = menu.querySelector('[role="menubar"] tbody');
        const choices = [{id: null, name: 'Default', title: 'The section above has the paper size of the whole document'}]
            .concat(PAPER_SIZES.map(size => ({id: size.id, name: size.name, title: 'The section above has the paper size ' + size.name})));
        choices.forEach(function (choice) {
            const checked = choice.id === current;
            const item = document.createElement('td');
            item.className = 'polarion-MenuButton ' + (checked ? 'polarion-MenuButton-MenuItemWithIcon' : 'polarion-MenuButton-noIcon');
            item.setAttribute('role', 'menuitem');
            item.setAttribute('colspan', '2');
            item.title = choice.title;
            item.dataset.paperSize = choice.id || '';
            if (checked) {
                const icon = document.createElement('img');
                icon.className = 'polarion-MenuButton-Icon';
                icon.src = CHECKMARK;
                item.appendChild(icon);
            }
            const label = document.createElement('span');
            label.className = 'polarion-MenuButton-Label';
            label.textContent = choice.name;
            item.appendChild(label);
            item.addEventListener('mouseover', () => item.classList.add(SELECTED));
            item.addEventListener('mouseout', () => item.classList.remove(SELECTED));
            item.addEventListener('click', function (event) {
                event.stopPropagation();
                choose(choice.id);
            });
            const row = document.createElement('tr');
            row.appendChild(item);
            rows.appendChild(row);
        });
        return menu;
    }

    /**
     * Adds the Paper Size row under Orientation, as a copy of Orientation's own row, so that it looks the same
     * whatever Polarion's theme does with it.
     */
    function extend(popup, pageBreak) {
        const rows = popup.querySelector('[role="menubar"] > table > tbody');
        if (!popup.isConnected || !pageBreak.isConnected || !rows) {
            return;
        }
        const previous = rows.querySelector('#' + ROW_ID);
        if (previous) {
            previous.closest('tr').remove();
        }
        // Delete, Insert, Orientation: the last item with a submenu is Orientation, and Delete has none
        const items = Array.from(rows.querySelectorAll(':scope > tr > ' + MENU_ITEM));
        const orientation = items.filter(item => item.getAttribute('aria-haspopup') === 'true').pop();
        const plainItem = items.find(item => item.getAttribute('aria-haspopup') !== 'true');
        if (!orientation || !plainItem) {
            return;
        }

        const row = orientation.closest('tr').cloneNode(true);
        const item = row.querySelector(MENU_ITEM);
        item.id = ROW_ID;
        item.classList.remove(SELECTED);
        item.removeAttribute('title');
        item.querySelector('.polarion-MenuButton-Label').textContent = 'Paper Size';
        row.querySelectorAll('.' + SUBMENU_ICON_SELECTED).forEach(cell => cell.classList.remove(SUBMENU_ICON_SELECTED));
        rows.appendChild(row);
        if (isDisabled(orientation)) {
            return; // a page break which cannot be turned cannot be resized either
        }

        const menuBar = rows.closest('[role="menubar"]');
        const closeMenu = function () {
            const menu = popup.querySelector('#' + MENU_ID);
            if (menu) {
                menu.remove();
            }
            item.classList.remove(SELECTED);
            row.querySelectorAll('.subMenuIcon').forEach(cell => cell.classList.remove(SUBMENU_ICON_SELECTED));
        };

        const choose = function (size) {
            closeMenu();
            // Polarion's own command for the orientation the page break already has (Portrait, then Landscape, in
            // its submenu): it is what there is to save and to undo. Undo goes back to the page break as it is when
            // the command starts, so the paper size is set once it is done.
            dispatchMouse('mouseover', orientation);
            const submenu = openSubmenu();
            const choices = submenu ? submenu.querySelectorAll(MENU_ITEM) : [];
            const current = choices.length === 2 ? choices[pageBreak.getAttribute('data-is-landscape') === 'true' ? 1 : 0] : null;
            if (current) {
                dispatchMouse('click', current);
                if (size) {
                    pageBreak.setAttribute(PAPER_SIZE, size);
                } else {
                    pageBreak.removeAttribute(PAPER_SIZE);
                }
            } else {
                console.error('[api-extender] The Orientation submenu of the page break was not found, so its paper size stays as it was.');
            }
        };

        const openMenu = function () {
            if (popup.querySelector('#' + MENU_ID)) {
                return;
            }
            // Polarion's own submenu stays open over a row which is not one of its own, and hovering an item without
            // a submenu is what closes it; leaving that item again takes its highlight away
            if (openSubmenu()) {
                dispatchMouse('mouseover', plainItem);
                dispatchMouse('mouseout', plainItem);
            }
            item.classList.add(SELECTED);
            row.querySelectorAll('.subMenuIcon').forEach(cell => cell.classList.add(SUBMENU_ICON_SELECTED));

            const menu = buildMenu(paperSizeOf(pageBreak), choose);
            // Inside the popup, not beside it: a mousedown outside its popup is what makes Polarion close a menu
            popup.appendChild(menu);
            const popupBox = popup.getBoundingClientRect();
            const rowBox = row.getBoundingClientRect();
            menu.style.left = (rowBox.right - popupBox.left) + 'px';
            // Beside its row, or as far above it as it takes to be in the window as a whole
            const menuBox = menu.getBoundingClientRect();
            const outside = Math.max(0, rowBox.top + menuBox.height - window.innerHeight);
            menu.style.top = (rowBox.top - popupBox.top - Math.min(outside, rowBox.top)) + 'px';
        };

        item.addEventListener('mouseover', openMenu);
        menuBar.addEventListener('mouseover', function (event) {
            if (!row.contains(event.target)) {
                closeMenu();
            }
        });
    }

    function start() {
        // The iframe of the editor comes and goes with the LiveDoc open in it. It has a temporary document at first,
        // which Polarion replaces before the iframe is loaded. The load event does not bubble, but it can be captured.
        document.addEventListener('load', function (event) {
            if (event.target instanceof HTMLIFrameElement && event.target.matches(EDITOR_FRAME)) {
                watchEditor(event.target);
            }
        }, true);
        watchEditors();

        new MutationObserver(function (mutations) {
            mutations.forEach(function (mutation) {
                mutation.addedNodes.forEach(function (node) {
                    if (node.nodeType === Node.ELEMENT_NODE && node.classList.contains(CONTEXT_POPUP)) {
                        // Polarion opens every such menu in the same popup: paper sizes which were open when the last
                        // menu was closed are still in it
                        node.querySelectorAll('#' + MENU_ID).forEach(menu => menu.remove());
                        watchEditors();
                        const pageBreak = pressedPageBreak; // null in the menu of anything else
                        if (pageBreak) {
                            offered.then(yes => yes && extend(node, pageBreak));
                        }
                    }
                });
            });
        }).observe(document.body, {childList: true});
    }

    window.apiExtenderPageBreakPaperSize = true;

    if (document.body) {
        start();
    } else {
        document.addEventListener('DOMContentLoaded', start);
    }
})();
