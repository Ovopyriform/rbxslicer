/**
 * model-library-mode behavioral tests (Rule TE-1).
 *
 * The bridge is mocked via window.javaCall (Rule TE-2) so these run without a live Java backend.
 * Java only marshals the raw model set across every open library; these tests exercise the UI's
 * own search/facet/sort/view-toggle over it.
 *
 * Run: cd ui && npm test
 */

import { html, fixture, expect } from '@open-wc/testing';

const LIBRARIES = [
  { id: 'bundled', name: 'Sample Models', description: null, colour: '639922', path: null, origin: 'BUNDLED', writable: false, modelCount: 2 },
  { id: 'lib-user-1', name: 'My models', description: null, colour: null, path: '/home/user/Model Library.rbxmlib', origin: 'USER', writable: true, modelCount: 1 },
];

const MODELS = [
  { libraryId: 'bundled', libraryName: 'Sample Models', id: 'SAMPLE-001', displayName: '3DBenchy',
    originalFileName: 'benchy.stl', description: 'The torture test.', categories: ['Sample', 'Test prints'],
    format: 'stl', fileSizeBytes: 11264, dateAdded: '2024-01-01T00:00:00Z',
    origin: 'BUNDLED', mutable: false, favourite: false },
  { libraryId: 'bundled', libraryName: 'Sample Models', id: 'SAMPLE-002', displayName: 'Calibration cube',
    originalFileName: 'cube.stl', description: '', categories: ['Sample'],
    format: 'stl', fileSizeBytes: 512, dateAdded: '2024-01-02T00:00:00Z',
    origin: 'BUNDLED', mutable: false, favourite: true },
  { libraryId: 'lib-user-1', libraryName: 'My models', id: 'M0123456789ABCDE', displayName: 'Cable clip',
    originalFileName: 'cable_clip.stl', description: 'My own clip.', categories: ['Functional'],
    format: 'stl', fileSizeBytes: 2048, dateAdded: '2024-01-03T00:00:00Z',
    origin: 'USER', mutable: true, favourite: false },
];

/** Mutable scratch state for the write commands, reset to a fresh copy of the fixtures every
 *  time `getModelLibraries` is called — every test starts with `loadedFixture()`, so this
 *  isolates each test's writes without a manual reset step (mirrors materials-mode.test.js). */
let models = MODELS.map((m) => ({ ...m }));
let libraries = LIBRARIES.map((l) => ({ ...l }));

/** Set by a test to force the next `addModel` call to fail (or, with `message: 'cancelled'`, to
 *  simulate a dismissed file dialog) — reset alongside `models`/`libraries` on every fresh load. */
let addModelFailure = null;

/** Same shape as `addModelFailure`, for `openLibrary`/`createLibrary` respectively. */
let openLibraryFailure = null;
let createLibraryFailure = null;

/** Bumped on every `saveModelThumbnail` call to produce a distinct `thumbnailVersion` per save —
 *  mirrors the real server's `thumbnailUpdatedAt` timestamp (see ModelJson.java), reset alongside
 *  `models`/`libraries` on every fresh load. */
let thumbnailSaveCount = 0;

/** `addLibraryModelToProject` calls received, and a failure a test can force on the next one. */
let addedToProject = [];
let addToProjectFailure = null;

window.javaCall = ({ request, onSuccess, onFailure }) => {
  const { command, libraryId, modelId, favourite, patch, imageDataUrl } = JSON.parse(request);
  if (command === 'addLibraryModelToProject') {
    if (addToProjectFailure) { onFailure(addToProjectFailure.code, addToProjectFailure.message); return; }
    addedToProject.push({ libraryId, modelId });
    onSuccess('{}');
    return;
  }
  if (command === 'getModelLibraries') {
    models = MODELS.map((m) => ({ ...m }));
    libraries = LIBRARIES.map((l) => ({ ...l }));
    addModelFailure = null;
    openLibraryFailure = null;
    createLibraryFailure = null;
    thumbnailSaveCount = 0;
    addedToProject = [];
    addToProjectFailure = null;
    onSuccess(JSON.stringify({ libraries, activeLibraryId: 'lib-user-1', models }));
    return;
  }
  if (command === 'openLibrary') {
    if (openLibraryFailure) { onFailure(openLibraryFailure.code, openLibraryFailure.message); return; }
    libraries = [...libraries, {
      id: 'lib-opened', name: 'Opened Library', description: null, colour: null,
      path: '/home/user/Opened Library.rbxmlib', origin: 'USER', writable: true, modelCount: 0,
    }];
    onSuccess(JSON.stringify({ libraries, activeLibraryId: 'lib-user-1', models, libraryId: 'lib-opened' }));
    return;
  }
  if (command === 'createLibrary') {
    if (createLibraryFailure) { onFailure(createLibraryFailure.code, createLibraryFailure.message); return; }
    libraries = [...libraries, {
      id: 'lib-created', name: 'New Library', description: null, colour: null,
      path: '/home/user/New Library.rbxmlib', origin: 'USER', writable: true, modelCount: 0,
    }];
    onSuccess(JSON.stringify({ libraries, activeLibraryId: 'lib-user-1', models, libraryId: 'lib-created' }));
    return;
  }
  if (command === 'addModel') {
    if (addModelFailure) { onFailure(addModelFailure.code, addModelFailure.message); return; }
    const library = libraries.find((l) => l.id === libraryId);
    if (!library) { onFailure(404, `Unknown model library: ${libraryId}`); return; }
    models = [...models, {
      libraryId, libraryName: library.name, id: 'NEW-MODEL', displayName: 'new_part',
      originalFileName: 'new_part.stl', description: '', categories: [],
      format: 'stl', fileSizeBytes: 4096, dateAdded: '2024-06-01T00:00:00Z',
      origin: 'USER', mutable: true, favourite: false,
    }];
    onSuccess(JSON.stringify({ libraries, activeLibraryId: 'lib-user-1', models }));
    return;
  }
  if (command === 'setModelFavourite') {
    const index = models.findIndex((m) => m.libraryId === libraryId && m.id === modelId);
    if (index === -1) { onFailure(404, `Unknown model: ${libraryId}/${modelId}`); return; }
    models[index] = { ...models[index], favourite };
    onSuccess(JSON.stringify({ libraries, activeLibraryId: 'lib-user-1', models }));
    return;
  }
  if (command === 'saveModel') {
    const index = models.findIndex((m) => m.libraryId === libraryId && m.id === modelId);
    if (index === -1) { onFailure(404, `Unknown model: ${libraryId}/${modelId}`); return; }
    if (models[index].origin === 'BUNDLED') { onFailure(409, 'Library is read-only: Sample Models'); return; }
    models[index] = { ...models[index], ...patch };
    onSuccess(JSON.stringify({ libraries, activeLibraryId: 'lib-user-1', models }));
    return;
  }
  if (command === 'saveModelThumbnail') {
    const index = models.findIndex((m) => m.libraryId === libraryId && m.id === modelId);
    if (index === -1) { onFailure(404, `Unknown model: ${libraryId}/${modelId}`); return; }
    if (models[index].origin === 'BUNDLED') { onFailure(409, 'Library is read-only: Sample Models'); return; }
    if (!imageDataUrl) { onFailure(400, 'Missing snapshot image data'); return; }
    thumbnailSaveCount += 1;
    models[index] = { ...models[index], hasThumbnail: true, thumbnailVersion: `v${thumbnailSaveCount}` };
    onSuccess(JSON.stringify({ libraries, activeLibraryId: 'lib-user-1', models }));
    return;
  }
  if (command === 'saveLibrary') {
    const index = libraries.findIndex((l) => l.id === libraryId);
    if (index === -1) { onFailure(404, `Unknown model library: ${libraryId}`); return; }
    if (libraries[index].origin === 'BUNDLED') { onFailure(409, 'Library is read-only: Sample Models'); return; }
    libraries[index] = { ...libraries[index], ...patch };
    onSuccess(JSON.stringify({ libraries, activeLibraryId: 'lib-user-1', models }));
    return;
  }
  if (command === 'closeLibrary') {
    const index = libraries.findIndex((l) => l.id === libraryId);
    if (index === -1) { onFailure(404, `Unknown model library: ${libraryId}`); return; }
    libraries = libraries.filter((l) => l.id !== libraryId);
    models = models.filter((m) => m.libraryId !== libraryId);
    onSuccess(JSON.stringify({ libraries, activeLibraryId: 'lib-user-1', models }));
    return;
  }
  if (command === 'revealLibrary') {
    const index = libraries.findIndex((l) => l.id === libraryId);
    if (index === -1) { onFailure(404, `Unknown model library: ${libraryId}`); return; }
    if (libraries[index].origin === 'BUNDLED') { onFailure(409, 'Bundled libraries have no file on disk'); return; }
    onSuccess(JSON.stringify({ libraries, activeLibraryId: 'lib-user-1', models }));
  }
};

import '../src/components/model-library-mode.js';

async function loadedFixture() {
  const el = await fixture(html`<model-library-mode></model-library-mode>`);
  await new Promise((r) => setTimeout(r, 0)); // let the getModelLibraries() promise settle
  await el.updateComplete;
  return el;
}

async function settle(el) {
  await new Promise((r) => setTimeout(r, 0));
  await el.updateComplete;
}

/** Waits out #onSearchInput's 180ms debounce, then a render — use after dispatching an `input`
 *  event on `.search input`. */
async function settleSearch(el) {
  await new Promise((r) => setTimeout(r, 200));
  await el.updateComplete;
}

/** Grid-mode card names, read off `model-card`'s own `name` property rather than piercing its
 *  nested shadow root. */
function cardNames(el) {
  return [...el.shadowRoot.querySelectorAll('model-card')].map((c) => c.name);
}

function switchToList(el) {
  const buttons = el.shadowRoot.querySelector('rbx-segmented-control').shadowRoot.querySelectorAll('button');
  buttons[1].click(); // [grid, list]
  return el.updateComplete;
}

function rowNames(el) {
  return [...el.shadowRoot.querySelectorAll('tbody tr .name')].map((n) => n.textContent);
}

function sidebarItem(el, label) {
  return [...el.shadowRoot.querySelectorAll('.item')]
    .find((i) => i.querySelector('.label')?.textContent === label);
}

/** Finds an `<rbx-button>` in the sidebar footer by its exact (trimmed) label text. */
function footerButton(el, text) {
  return [...el.shadowRoot.querySelectorAll('.sidebar-footer rbx-button')]
    .find((b) => b.textContent.trim() === text);
}

/** Finds a `.choice` card inside `add-library-modal` by its `.choice-title` text (mirrors
 *  new-material-modal.test.js's own `choice` helper). */
function choice(modal, title) {
  return [...modal.shadowRoot.querySelectorAll('.choice')]
    .find((c) => c.querySelector('.choice-title').textContent.trim().includes(title));
}

describe('model-library-mode', () => {

  it('lists every model across every open library, in the grid view by default', async () => {
    const el = await loadedFixture();
    expect(cardNames(el)).to.have.members(['3DBenchy', 'Calibration cube', 'Cable clip']);
  });

  it('search is debounced — filtering does not apply until the debounce window elapses', async () => {
    const el = await loadedFixture();
    const input = el.shadowRoot.querySelector('.search input');

    input.value = 'clip';
    input.dispatchEvent(new Event('input'));
    await settle(el); // well under the 180ms debounce window

    expect(cardNames(el)).to.have.members(['3DBenchy', 'Calibration cube', 'Cable clip']);

    await settleSearch(el);

    expect(cardNames(el)).to.deep.equal(['Cable clip']);
  });

  it('search narrows models by name, file name, description and category', async () => {
    const el = await loadedFixture();
    const input = el.shadowRoot.querySelector('.search input');

    input.value = 'clip';
    input.dispatchEvent(new Event('input'));
    await settleSearch(el);

    expect(cardNames(el)).to.deep.equal(['Cable clip']);
  });

  it('a "by library" facet click shows only models from that library', async () => {
    const el = await loadedFixture();
    sidebarItem(el, 'My models').click();
    await el.updateComplete;

    expect(cardNames(el)).to.deep.equal(['Cable clip']);
  });

  it('a "by category" facet click shows only models carrying that category', async () => {
    const el = await loadedFixture();
    sidebarItem(el, 'Test prints').click();
    await el.updateComplete;

    expect(cardNames(el)).to.deep.equal(['3DBenchy']);
  });

  it('search and a facet combine (AND, not OR)', async () => {
    const el = await loadedFixture();
    sidebarItem(el, 'Sample Models').click();
    await el.updateComplete;
    const input = el.shadowRoot.querySelector('.search input');
    input.value = 'cube';
    input.dispatchEvent(new Event('input'));
    await settleSearch(el);

    expect(cardNames(el)).to.deep.equal(['Calibration cube']);
  });

  it('shows an empty state when nothing matches', async () => {
    const el = await loadedFixture();
    const input = el.shadowRoot.querySelector('.search input');
    input.value = 'nonexistent';
    input.dispatchEvent(new Event('input'));
    await settleSearch(el);

    expect(el.shadowRoot.querySelector('.state')?.textContent).to.equal('No models match.');
  });

  it('toggling to the list view renders the same models as table rows', async () => {
    const el = await loadedFixture();
    await switchToList(el);

    expect(rowNames(el)).to.have.members(['3DBenchy', 'Calibration cube', 'Cable clip']);
  });

  it('sorting by size orders largest first', async () => {
    const el = await loadedFixture();
    await switchToList(el);
    const select = el.shadowRoot.querySelector('.toolbar select');
    select.value = 'Size';
    select.dispatchEvent(new Event('change'));
    await el.updateComplete;

    expect(rowNames(el)).to.deep.equal(['3DBenchy', 'Cable clip', 'Calibration cube']);
  });

  // ── Favourites ────────────────────────────────────────────────────────────

  it('the favourites facet counts and filters to starred models', async () => {
    const el = await loadedFixture();
    expect(sidebarItem(el, 'Favourites').querySelector('.count').textContent).to.equal('1');

    sidebarItem(el, 'Favourites').click();
    await el.updateComplete;

    await switchToList(el);
    expect(rowNames(el)).to.deep.equal(['Calibration cube']);
  });

  it('clicking a row favourite star toggles it without opening the detail dialog', async () => {
    const el = await loadedFixture();
    await switchToList(el);
    const benchyRow = [...el.shadowRoot.querySelectorAll('tbody tr')]
      .find((tr) => tr.querySelector('.name').textContent === '3DBenchy');

    benchyRow.querySelector('.fav').click();
    await settle(el);

    expect(el.shadowRoot.querySelector('model-detail-dialog').model).to.be.null;
    expect(benchyRow.querySelector('.fav').classList.contains('on')).to.be.true;
  });

  it('Enter on a favourite star toggles it, matching a click', async () => {
    const el = await loadedFixture();
    await switchToList(el);
    const benchyRow = [...el.shadowRoot.querySelectorAll('tbody tr')]
      .find((tr) => tr.querySelector('.name').textContent === '3DBenchy');
    const star = benchyRow.querySelector('.fav');

    star.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true, composed: true }));
    await settle(el);

    expect(star.classList.contains('on')).to.be.true;
  });

  it('a rejected favourite write surfaces its message in the toolbar, not the dialog', async () => {
    const el = await loadedFixture();
    await switchToList(el);
    // Force a 404 by favouriting a model id that doesn't exist in the mock's current set.
    el._models = [...el._models, { ...MODELS[0], id: 'GONE', displayName: 'Ghost' }];
    await el.updateComplete;
    const ghostRow = [...el.shadowRoot.querySelectorAll('tbody tr')]
      .find((tr) => tr.querySelector('.name').textContent === 'Ghost');

    ghostRow.querySelector('.fav').click();
    await settle(el);

    expect(el.shadowRoot.querySelector('.fav-error')?.textContent).to.include('Unknown model');
  });

  // ── Add to project ────────────────────────────────────────────────────────

  async function openCableClip(el) {
    await switchToList(el);
    [...el.shadowRoot.querySelectorAll('tbody tr')]
      .find((tr) => tr.querySelector('.name').textContent === 'Cable clip').click();
    await settle(el);
    return el.shadowRoot.querySelector('model-detail-dialog');
  }

  it('"Add to project" is enabled only while a saved active project exists', async () => {
    const el = await loadedFixture();
    const dialog = await openCableClip(el);
    expect(dialog.canAddToProject).to.be.false;

    el.appState.update({ projects: [{ path: '/tmp/a.rbxproj', projectName: 'a', lastModified: null, state: 'saved', active: true }] });
    await el.updateComplete;
    expect(dialog.canAddToProject).to.be.true;
  });

  it('adding to the project sends the model, closes the dialog and navigates to Workspace', async () => {
    const el = await loadedFixture();
    el.appState.update({ projects: [{ path: '/tmp/a.rbxproj', projectName: 'a', lastModified: null, state: 'saved', active: true }] });
    const dialog = await openCableClip(el);
    let navigated = null;
    el.addEventListener('navigate', (e) => { navigated = e.detail; });

    dialog.dispatchEvent(new CustomEvent('model-add-to-project', {
      detail: { libraryId: 'lib-user-1', modelId: 'M0123456789ABCDE' }, bubbles: true, composed: true,
    }));
    await settle(el);

    expect(addedToProject).to.deep.equal([{ libraryId: 'lib-user-1', modelId: 'M0123456789ABCDE' }]);
    expect(navigated).to.deep.equal({ mode: 'workspace' });
    expect(el.shadowRoot.querySelector('model-detail-dialog').model).to.be.null;
  });

  it('a failed add stays in the dialog with the error and does not navigate', async () => {
    const el = await loadedFixture();
    el.appState.update({ projects: [{ path: '/tmp/a.rbxproj', projectName: 'a', lastModified: null, state: 'saved', active: true }] });
    const dialog = await openCableClip(el);
    addToProjectFailure = { code: 400, message: 'Cannot read cable_clip.stl' };
    let navigated = false;
    el.addEventListener('navigate', () => { navigated = true; });

    dialog.dispatchEvent(new CustomEvent('model-add-to-project', {
      detail: { libraryId: 'lib-user-1', modelId: 'M0123456789ABCDE' }, bubbles: true, composed: true,
    }));
    await settle(el);

    expect(navigated).to.be.false;
    expect(dialog.errorMessage).to.equal('Cannot read cable_clip.stl');
    expect(dialog.model).to.not.be.null;
  });

  // ── Metadata edit ─────────────────────────────────────────────────────────

  it('Edit is disabled for a model in a read-only (bundled) library', async () => {
    const el = await loadedFixture();
    await switchToList(el);
    const benchyRow = [...el.shadowRoot.querySelectorAll('tbody tr')]
      .find((tr) => tr.querySelector('.name').textContent === '3DBenchy');
    benchyRow.click();
    await settle(el);

    const dialog = el.shadowRoot.querySelector('model-detail-dialog');
    const editButton = [...dialog.shadowRoot.querySelectorAll('rbx-button')]
      .find((b) => b.textContent.trim() === 'Edit');
    expect(editButton.hasAttribute('disabled')).to.be.true;
  });

  it('saving a metadata edit on a mutable model refreshes the list', async () => {
    const el = await loadedFixture();
    await switchToList(el);
    const clipRow = [...el.shadowRoot.querySelectorAll('tbody tr')]
      .find((tr) => tr.querySelector('.name').textContent === 'Cable clip');
    clipRow.click();
    await settle(el);

    const dialog = el.shadowRoot.querySelector('model-detail-dialog');
    [...dialog.shadowRoot.querySelectorAll('rbx-button')]
      .find((b) => b.textContent.trim() === 'Edit').shadowRoot.querySelector('button').click();
    await dialog.updateComplete;

    const nameInput = dialog.shadowRoot.querySelector('text-input').shadowRoot.querySelector('input');
    nameInput.value = 'Renamed clip';
    nameInput.dispatchEvent(new Event('input'));
    await dialog.updateComplete;

    [...dialog.shadowRoot.querySelectorAll('rbx-button')]
      .find((b) => b.textContent.trim() === 'Save changes').shadowRoot.querySelector('button').click();
    await settle(el);

    expect(rowNames(el)).to.include('Renamed clip');
  });

  it('a second thumbnail save shows the new snapshot, not the previous one', async () => {
    const el = await loadedFixture();
    await switchToList(el);
    const clipRow = [...el.shadowRoot.querySelectorAll('tbody tr')]
      .find((tr) => tr.querySelector('.name').textContent === 'Cable clip');
    clipRow.click();
    await settle(el);

    const dialog = el.shadowRoot.querySelector('model-detail-dialog');
    const rowImg = () => [...el.shadowRoot.querySelectorAll('tbody tr')]
      .find((tr) => tr.querySelector('.name').textContent === 'Cable clip')
      .querySelector('.row-thumb img');

    dialog.dispatchEvent(new CustomEvent('model-thumbnail-save', {
      detail: { libraryId: 'lib-user-1', modelId: 'M0123456789ABCDE', imageDataUrl: 'data:image/png;base64,AAAA' },
      bubbles: true,
      composed: true,
    }));
    await settle(el);
    const firstSrc = rowImg().src;
    expect(firstSrc).to.include('?v=v1');

    dialog.dispatchEvent(new CustomEvent('model-thumbnail-save', {
      detail: { libraryId: 'lib-user-1', modelId: 'M0123456789ABCDE', imageDataUrl: 'data:image/png;base64,BBBB' },
      bubbles: true,
      composed: true,
    }));
    await settle(el);

    // thumbnailVersion is server-sourced (ModelJson.java's thumbnailUpdatedAt) and arrives as
    // part of the same `_models` state assignment that already triggers a render — no
    // client-side version tracking or manual requestUpdate() needed for the row to pick it up.
    expect(rowImg().src).to.include('?v=v2');
    expect(rowImg().src).to.not.equal(firstSrc);
  });

  it('a rejected metadata save keeps the dialog open with the draft intact', async () => {
    const el = await loadedFixture();
    await switchToList(el);
    const benchyRow = [...el.shadowRoot.querySelectorAll('tbody tr')]
      .find((tr) => tr.querySelector('.name').textContent === '3DBenchy');
    benchyRow.click();
    await settle(el);

    const dialog = el.shadowRoot.querySelector('model-detail-dialog');
    // Force edit mode directly — Benchy's own Edit button is disabled (read-only library) — to
    // exercise the write-rejection path itself, which saveModel's mock always 409s for BUNDLED.
    dialog._editing = true;
    dialog._draft = { displayName: 'New name', description: 'x' };
    await dialog.updateComplete;

    [...dialog.shadowRoot.querySelectorAll('rbx-button')]
      .find((b) => b.textContent.trim() === 'Save changes').shadowRoot.querySelector('button').click();
    await settle(el);

    expect(dialog.model).to.not.be.null;
    expect(dialog._editing).to.be.true;
    expect(dialog.errorMessage).to.include('read-only');
  });

  // ── Library info + eject ─────────────────────────────────────────────────

  it('a library row carries info and eject actions, both enabled for a bundled library too', async () => {
    const el = await loadedFixture();

    const bundledActions = [...sidebarItem(el, 'Sample Models').querySelectorAll('.item-action')];
    expect(bundledActions).to.have.lengthOf(2);
    const bundledEject = bundledActions.find((a) => a.title === 'Close library');
    expect(bundledEject.getAttribute('aria-disabled')).to.equal('false');

    const userActions = [...sidebarItem(el, 'My models').querySelectorAll('.item-action')];
    const userEject = userActions.find((a) => a.title === 'Close library');
    expect(userEject.getAttribute('aria-disabled')).to.equal('false');
  });

  it('clicking the info action opens the library info dialog without selecting the row', async () => {
    const el = await loadedFixture();
    const infoAction = sidebarItem(el, 'My models').querySelector('.item-action[title="Library info"]');

    infoAction.click();
    await el.updateComplete;

    expect(el._filter).to.equal('all'); // the row click was not also triggered
    const dialog = el.shadowRoot.querySelector('library-info-dialog');
    expect(dialog.library.id).to.equal('lib-user-1');
  });

  it('ejecting a bundled library removes it from the sidebar and its models from the grid', async () => {
    const el = await loadedFixture();

    sidebarItem(el, 'Sample Models').querySelector('.item-action[title="Close library"]').click();
    await settle(el);

    expect(el._libraries.map((l) => l.id)).to.not.include('bundled');
    expect(cardNames(el)).to.deep.equal(['Cable clip']);
  });

  it('ejecting the library the sidebar is currently filtered on resets the filter to all models', async () => {
    const el = await loadedFixture();
    sidebarItem(el, 'My models').click();
    await el.updateComplete;
    expect(el._filter).to.equal('lib:lib-user-1');

    sidebarItem(el, 'My models').querySelector('.item-action[title="Close library"]').click();
    await settle(el);

    expect(el._filter).to.equal('all');
    expect(el._libraries.map((l) => l.id)).to.not.include('lib-user-1');
    expect(cardNames(el)).to.deep.equal(['3DBenchy', 'Calibration cube']);
  });

  it("a library row's dot uses its manifest colour when set, and the old fallback when it is not", async () => {
    const el = await loadedFixture();

    expect(sidebarItem(el, 'Sample Models').querySelector('.dot').style.background).to.equal('rgb(99, 153, 34)'); // #639922
    expect(sidebarItem(el, 'My models').querySelector('.dot').style.background).to.equal('var(--info)');
  });

  it('opening library info, editing, and saving refreshes the sidebar dot colour', async () => {
    const el = await loadedFixture();
    sidebarItem(el, 'My models').querySelector('.item-action[title="Library info"]').click();
    await settle(el);

    const dialog = el.shadowRoot.querySelector('library-info-dialog');
    [...dialog.shadowRoot.querySelectorAll('rbx-button')]
      .find((b) => b.textContent.trim() === 'Edit library').shadowRoot.querySelector('button').click();
    await dialog.updateComplete;

    const colourField = dialog.shadowRoot.querySelector('colour-field');
    await colourField.updateComplete;
    const colourFieldTrigger = colourField.shadowRoot.querySelector('icon-button');
    await colourFieldTrigger.updateComplete;
    colourFieldTrigger.shadowRoot.querySelector('button').click();
    await colourField.updateComplete;
    colourField.shadowRoot.querySelector('.palette button[title="#185FA5"]').click();
    await colourField.updateComplete;
    colourField.shadowRoot.querySelector('.footer rbx-button[variant="primary"]').click();
    await dialog.updateComplete;

    [...dialog.shadowRoot.querySelectorAll('rbx-button')]
      .find((b) => b.textContent.trim() === 'Save changes').shadowRoot.querySelector('button').click();
    await settle(el);

    expect(sidebarItem(el, 'My models').querySelector('.dot').style.background).to.equal('rgb(24, 95, 165)'); // #185FA5
  });

  // ── Add model ─────────────────────────────────────────────────────────────

  it('Add model is disabled when no open library is writable', async () => {
    const el = await loadedFixture();
    el._libraries = el._libraries.map((l) => ({ ...l, writable: false }));
    await el.updateComplete;

    expect(footerButton(el, 'Add model').hasAttribute('disabled')).to.be.true;
  });

  it('with exactly one writable library, clicking Add model targets it directly with no picker', async () => {
    const el = await loadedFixture();

    footerButton(el, 'Add model').shadowRoot.querySelector('button').click();
    await settle(el);

    expect(el.shadowRoot.querySelector('add-model-library-modal').open).to.be.false;
    expect(cardNames(el)).to.include('new_part');
    expect(el._models.find((m) => m.id === 'NEW-MODEL').libraryId).to.equal('lib-user-1');
  });

  it('with more than one writable library, clicking Add model opens a picker; choosing one adds to it', async () => {
    const el = await loadedFixture();
    // Add the second library to the mock's own backing store too, not just the component's
    // state — the subsequent addModel call resolves libraryId against `libraries`, not `el._libraries`.
    libraries = [...libraries, {
      id: 'lib-user-2', name: 'Second models', description: null, colour: null,
      path: '/home/user/Second.rbxmlib', origin: 'USER', writable: true, modelCount: 0,
    }];
    el._libraries = libraries;
    await el.updateComplete;

    footerButton(el, 'Add model').shadowRoot.querySelector('button').click();
    await el.updateComplete;

    const picker = el.shadowRoot.querySelector('add-model-library-modal');
    expect(picker.open).to.be.true;
    expect(picker.libraries.map((l) => l.id)).to.have.members(['lib-user-1', 'lib-user-2']);

    const select = picker.shadowRoot.querySelector('select');
    select.value = 'lib-user-2';
    select.dispatchEvent(new Event('change'));
    await picker.updateComplete;
    [...picker.shadowRoot.querySelectorAll('rbx-button')]
      .find((b) => b.textContent.trim() === 'Add').shadowRoot.querySelector('button').click();
    await settle(el);

    expect(picker.open).to.be.false;
    expect(el._models.find((m) => m.id === 'NEW-MODEL').libraryId).to.equal('lib-user-2');
  });

  it('a rejected add surfaces its message next to the button', async () => {
    const el = await loadedFixture();
    addModelFailure = { code: 409, message: 'Library is read-only: My models' };

    footerButton(el, 'Add model').shadowRoot.querySelector('button').click();
    await settle(el);

    expect(el.shadowRoot.querySelector('.footer-error')?.textContent).to.include('read-only');
  });

  it('a cancelled file dialog is a silent no-op', async () => {
    const el = await loadedFixture();
    addModelFailure = { code: 0, message: 'cancelled' };

    footerButton(el, 'Add model').shadowRoot.querySelector('button').click();
    await settle(el);

    expect(el.shadowRoot.querySelector('.footer-error')).to.not.exist;
  });

  // ── Add library ───────────────────────────────────────────────────────────

  it('clicking Add library opens the create-or-open chooser', async () => {
    const el = await loadedFixture();

    footerButton(el, 'Add library').shadowRoot.querySelector('button').click();
    await el.updateComplete;

    expect(el.shadowRoot.querySelector('add-library-modal').open).to.be.true;
  });

  it('choosing "Open existing library" calls openLibrary, refreshes the sidebar and selects it', async () => {
    const el = await loadedFixture();

    footerButton(el, 'Add library').shadowRoot.querySelector('button').click();
    await el.updateComplete;
    const modal = el.shadowRoot.querySelector('add-library-modal');
    choice(modal, 'Open existing library').click();
    await modal.updateComplete;
    [...modal.shadowRoot.querySelectorAll('rbx-button')]
      .find((b) => b.textContent.trim() === 'Continue').shadowRoot.querySelector('button').click();
    await settle(el);

    expect(modal.open).to.be.false;
    expect(el._libraries.map((l) => l.id)).to.include('lib-opened');
    expect(el._filter).to.equal('lib:lib-opened');
  });

  it('choosing "Create new library" calls createLibrary, refreshes the sidebar and selects it', async () => {
    const el = await loadedFixture();

    footerButton(el, 'Add library').shadowRoot.querySelector('button').click();
    await el.updateComplete;
    const modal = el.shadowRoot.querySelector('add-library-modal');
    await modal.updateComplete;
    // 'create' is the default selection — Continue alone exercises it.
    [...modal.shadowRoot.querySelectorAll('rbx-button')]
      .find((b) => b.textContent.trim() === 'Continue').shadowRoot.querySelector('button').click();
    await settle(el);

    expect(modal.open).to.be.false;
    expect(el._libraries.map((l) => l.id)).to.include('lib-created');
    expect(el._filter).to.equal('lib:lib-created');
  });

  it('a rejected create surfaces its message next to the button', async () => {
    const el = await loadedFixture();
    createLibraryFailure = { code: 400, message: 'archiveFile already exists' };

    footerButton(el, 'Add library').shadowRoot.querySelector('button').click();
    await el.updateComplete;
    const modal = el.shadowRoot.querySelector('add-library-modal');
    await modal.updateComplete;
    [...modal.shadowRoot.querySelectorAll('rbx-button')]
      .find((b) => b.textContent.trim() === 'Continue').shadowRoot.querySelector('button').click();
    await settle(el);

    expect(el.shadowRoot.querySelector('.footer-error')?.textContent).to.include('already exists');
  });

  it('a cancelled create/open dialog is a silent no-op', async () => {
    const el = await loadedFixture();
    createLibraryFailure = { code: 0, message: 'cancelled' };

    footerButton(el, 'Add library').shadowRoot.querySelector('button').click();
    await el.updateComplete;
    const modal = el.shadowRoot.querySelector('add-library-modal');
    await modal.updateComplete;
    [...modal.shadowRoot.querySelectorAll('rbx-button')]
      .find((b) => b.textContent.trim() === 'Continue').shadowRoot.querySelector('button').click();
    await settle(el);

    expect(el.shadowRoot.querySelector('.footer-error')).to.not.exist;
  });

  it('applyOpenedLibrary (File menu flow, via app-shell.js) applies a handed-off state and selects that library', async () => {
    const el = await loadedFixture();
    const state = { libraries: el._libraries, activeLibraryId: el._activeLibraryId, models: el._models };

    el.applyOpenedLibrary(state, 'lib-user-1');

    expect(el._filter).to.equal('lib:lib-user-1');
    expect(el._addLibraryError).to.equal('');
  });

  it('showAddLibraryError (File menu flow, via app-shell.js) surfaces the message in the footer slot', async () => {
    const el = await loadedFixture();

    el.showAddLibraryError('archiveFile already exists');
    await el.updateComplete;

    expect(el.shadowRoot.querySelector('.footer-error')?.textContent).to.include('already exists');
  });
});
