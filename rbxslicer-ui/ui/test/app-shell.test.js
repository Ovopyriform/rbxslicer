/**
 * app-shell unit tests (Rule TE-1) — focused on `openLibrary()`/`openProject()`, the entry
 * points the File menu's "New Library…"/"Open Library…"/"New Project…"/"Open Project…" items
 * reach through (app-root.js#_handleMenuAction).
 *
 * The bridge is mocked via window.javaCall (Rule TE-2). model-library-mode.js's own
 * `applyOpenedLibrary`/`showAddLibraryError` behaviour (what a fresh state does once handed off)
 * is covered in model-library-mode.test.js — these tests prove openLibrary()/openProject() pop
 * the dialog *before* navigating (a cancelled dialog leaves `_mode` untouched), and that they
 * navigate and hand off correctly on both success and a real failure.
 *
 * Run: cd ui && npm test
 */

import { html, fixture, expect } from '@open-wc/testing';

/** Set by a test to force the next createLibrary/openLibrary call to fail. */
let libraryFailure = null;
/** Set by a test to force the next createProject/openProject call to fail. */
let projectFailure = null;
/** Set by a test to make the next openProject ask which printer to use. */
let printerChoice = null;

/** Every request the bridge was sent, in order. */
const requests = [];

window.javaCall = ({ request, onSuccess, onFailure }) => {
  const { command } = JSON.parse(request);
  requests.push(JSON.parse(request));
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
  if (command === 'createProject' || command === 'openProject') {
    if (projectFailure) { onFailure(projectFailure.code, projectFailure.message); return; }
    onSuccess(JSON.stringify(printerChoice ? { printerChoice } : {}));
    return;
  }
  onFailure(500, `unmocked command: ${command}`);
};

import '../src/components/app-shell.js';

describe('app-shell', () => {

  beforeEach(() => {
    libraryFailure = null;
    projectFailure = null;
    printerChoice = null;
    requests.length = 0;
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

  it('openProject asks which printer to use when Java cannot decide', async () => {
    printerChoice = { path: '/p/vase.rbxproj', projectName: 'Vase', modelId: 'RBX10', modelName: 'RoboxPRO',
      currentPrinter: null, matchingPrinters: [], canCreateVirtual: true };
    const el = await fixture(html`<app-shell></app-shell>`);
    el._mode = 'library';
    await el.updateComplete;

    await el.openProject('open', '/p/vase.rbxproj');

    expect(el._mode).to.equal('workspace');
    const modal = el.shadowRoot.querySelector('workspace-mode').shadowRoot.querySelector('printer-choice-modal');
    expect(modal.choice).to.deep.equal(printerChoice);
  });

  it('openProject does not navigate away while the dialog is in flight, and stays put on cancel', async () => {
    projectFailure = { code: 0, message: 'cancelled' };
    const el = await fixture(html`<app-shell></app-shell>`);
    el._mode = 'library'; // deliberately not the target mode, so a stray navigation is visible
    await el.updateComplete;

    await el.openProject('create');

    expect(el._mode).to.equal('library');
  });

  it('openProject("create") switches to Workspace mode once the dialog succeeds', async () => {
    const el = await fixture(html`<app-shell></app-shell>`);
    el._mode = 'library';
    await el.updateComplete;

    await el.openProject('create');

    expect(el._mode).to.equal('workspace');
    expect(el.shadowRoot.querySelector('workspace-mode')).to.exist;
  });

  it('openProject("open") switches to Workspace mode once the dialog succeeds', async () => {
    const el = await fixture(html`<app-shell></app-shell>`);
    el._mode = 'library';
    await el.updateComplete;

    await el.openProject('open');

    expect(el._mode).to.equal('workspace');
  });

  it('a rejected create/open still navigates to Workspace mode and surfaces the error there', async () => {
    projectFailure = { code: 404, message: 'No printer selected' };
    const el = await fixture(html`<app-shell></app-shell>`);
    el._mode = 'library';
    await el.updateComplete;

    await el.openProject('create');

    expect(el._mode).to.equal('workspace');
    const workspaceMode = el.shadowRoot.querySelector('workspace-mode');
    await workspaceMode.updateComplete;
    expect(workspaceMode._panelError).to.include('No printer selected');
  });

  // A file the OS asked the app to open names its path directly; the dialog is the no-path case.

  it('openProject("open", path) sends the path, so Java opens it without a dialog', async () => {
    const el = await fixture(html`<app-shell></app-shell>`);

    await el.openProject('open', '/home/me/bracket.rbxproj');

    const sent = requests.find((r) => r.command === 'openProject');
    expect(sent.path).to.equal('/home/me/bracket.rbxproj');
    expect(el._mode).to.equal('workspace');
  });

  it('openLibrary("open", path) sends the path, and still opens Library mode on the result', async () => {
    const el = await fixture(html`<app-shell></app-shell>`);

    await el.openLibrary('open', '/home/me/mine.rbxmlib');

    const sent = requests.find((r) => r.command === 'openLibrary');
    expect(sent.path).to.equal('/home/me/mine.rbxmlib');
    expect(el._mode).to.equal('library');
  });

  it('openProject("open") with no path sends none, so Java shows its dialog', async () => {
    const el = await fixture(html`<app-shell></app-shell>`);

    await el.openProject('open');

    const sent = requests.find((r) => r.command === 'openProject');
    expect(sent).to.not.have.property('path');
  });
});
