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
  { id: 'bundled', name: 'Sample Models', description: null, origin: 'BUNDLED', writable: false, modelCount: 2 },
  { id: 'lib-user-1', name: 'My models', description: null, origin: 'USER', writable: true, modelCount: 1 },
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

window.javaCall = ({ request, onSuccess, onFailure }) => {
  const { command, libraryId, modelId, favourite, patch } = JSON.parse(request);
  if (command === 'getModelLibraries') {
    models = MODELS.map((m) => ({ ...m }));
    onSuccess(JSON.stringify({ libraries: LIBRARIES, activeLibraryId: 'lib-user-1', models }));
    return;
  }
  if (command === 'setModelFavourite') {
    const index = models.findIndex((m) => m.libraryId === libraryId && m.id === modelId);
    if (index === -1) { onFailure(404, `Unknown model: ${libraryId}/${modelId}`); return; }
    models[index] = { ...models[index], favourite };
    onSuccess(JSON.stringify({ libraries: LIBRARIES, activeLibraryId: 'lib-user-1', models }));
    return;
  }
  if (command === 'saveModel') {
    const index = models.findIndex((m) => m.libraryId === libraryId && m.id === modelId);
    if (index === -1) { onFailure(404, `Unknown model: ${libraryId}/${modelId}`); return; }
    if (models[index].origin === 'BUNDLED') { onFailure(409, 'Library is read-only: Sample Models'); return; }
    models[index] = { ...models[index], ...patch };
    onSuccess(JSON.stringify({ libraries: LIBRARIES, activeLibraryId: 'lib-user-1', models }));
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

describe('model-library-mode', () => {

  it('lists every model across every open library, in the grid view by default', async () => {
    const el = await loadedFixture();
    expect(cardNames(el)).to.have.members(['3DBenchy', 'Calibration cube', 'Cable clip']);
  });

  it('search narrows models by name, file name, description and category', async () => {
    const el = await loadedFixture();
    const input = el.shadowRoot.querySelector('.search input');

    input.value = 'clip';
    input.dispatchEvent(new Event('input'));
    await el.updateComplete;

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
    await el.updateComplete;

    expect(cardNames(el)).to.deep.equal(['Calibration cube']);
  });

  it('shows an empty state when nothing matches', async () => {
    const el = await loadedFixture();
    const input = el.shadowRoot.querySelector('.search input');
    input.value = 'nonexistent';
    input.dispatchEvent(new Event('input'));
    await el.updateComplete;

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
});
