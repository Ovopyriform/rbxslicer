/**
 * app-shell unit tests (Rule TE-1) — focused on `openLibrary()`, the entry point the File
 * menu's "New library…"/"Open library…" items reach through (app-root.js#_handleMenuAction).
 *
 * The bridge is mocked via window.javaCall (Rule TE-2). model-library-mode.js's own
 * `applyOpenedLibrary`/`showAddLibraryError` behaviour (what a fresh state does once handed off)
 * is covered in model-library-mode.test.js — these tests prove openLibrary() pops the dialog
 * *before* navigating (a cancelled dialog leaves `_mode` untouched), and that it navigates and
 * hands off correctly on both success and a real failure.
 *
 * Run: cd ui && npm test
 */

import { html, fixture, expect } from '@open-wc/testing';

/** Set by a test to force the next createLibrary/openLibrary call to fail. */
let libraryFailure = null;

window.javaCall = ({ request, onSuccess, onFailure }) => {
  const { command } = JSON.parse(request);
  if (command === 'getModelLibraries') {
    onSuccess(JSON.stringify({ libraries: [], activeLibraryId: null, models: [] }));
    return;
  }
  if (command === 'createLibrary' || command === 'openLibrary') {
    if (libraryFailure) { onFailure(libraryFailure.code, libraryFailure.message); return; }
    onSuccess(JSON.stringify({
      libraries: [{ id: 'lib-new', name: 'New Library', description: null, colour: null,
        path: '/home/user/New Library.rbxmlib', origin: 'USER', writable: true, modelCount: 0 }],
      activeLibraryId: null,
      models: [],
      libraryId: 'lib-new',
    }));
    return;
  }
  onFailure(500, `unmocked command: ${command}`);
};

import '../src/components/app-shell.js';

describe('app-shell', () => {

  beforeEach(() => {
    libraryFailure = null;
  });

  it('does not navigate away while the dialog is in flight, and stays put on cancel', async () => {
    libraryFailure = { code: 0, message: 'cancelled' };
    const el = await fixture(html`<app-shell></app-shell>`);

    await el.openLibrary('create');

    expect(el._mode).to.equal('workspace');
    expect(el.shadowRoot.querySelector('model-library-mode')).to.not.exist;
  });

  it('openLibrary("create") switches to Library mode and selects the created library only after the dialog succeeds', async () => {
    const el = await fixture(html`<app-shell></app-shell>`);

    await el.openLibrary('create');

    expect(el._mode).to.equal('library');
    const libraryMode = el.shadowRoot.querySelector('model-library-mode');
    expect(libraryMode).to.exist;
    await libraryMode.updateComplete;
    expect(libraryMode._filter).to.equal('lib:lib-new');
  });

  it('openLibrary("open") switches to Library mode and selects the opened library', async () => {
    const el = await fixture(html`<app-shell></app-shell>`);

    await el.openLibrary('open');

    const libraryMode = el.shadowRoot.querySelector('model-library-mode');
    await libraryMode.updateComplete;
    expect(libraryMode._filter).to.equal('lib:lib-new');
  });

  it('a rejected create/open still navigates to Library mode and surfaces the error there', async () => {
    libraryFailure = { code: 400, message: 'archiveFile already exists' };
    const el = await fixture(html`<app-shell></app-shell>`);

    await el.openLibrary('create');

    expect(el._mode).to.equal('library');
    const libraryMode = el.shadowRoot.querySelector('model-library-mode');
    await libraryMode.updateComplete;
    expect(libraryMode._addLibraryError).to.include('already exists');
  });

});
