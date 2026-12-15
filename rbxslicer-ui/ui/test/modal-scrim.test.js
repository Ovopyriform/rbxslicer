/**
 * Native menus are blocked while any scrim is up, and the Edit commands that stay live must not
 * reach the Prepare model behind it.
 */

import { html, fixture, fixtureCleanup, expect } from '@open-wc/testing';
import '../src/components/app-root.js';
import '../src/design-system/eject-confirm.js';
import '../src/components/file-notice-dialog.js';
import '../src/components/slice-progress-modal.js';
import { isScrimOpen, onScrimChange, reachableUndoTarget } from '../src/state/modal-scrim.js';
import { beginNativeDialog, nativeDialogDismissed } from '../src/state/native-dialog.js';
import { setUndoTarget } from '../src/state/project-undo.js';
import { isEnabled } from '../src/state/menu-availability.js';

afterEach(() => fixtureCleanup());

describe('scrim state', () => {
  afterEach(() => {
    nativeDialogDismissed();
    setUndoTarget(null);
  });

  it('follows a dialog opening, closing and being removed', async () => {
    const changes = [];
    const stop = onScrimChange(() => changes.push(isScrimOpen()));
    const dialog = await fixture(html`<eject-confirm heading="Eject?"></eject-confirm>`);
    expect(isScrimOpen()).to.be.false;

    dialog.open = true;
    await dialog.updateComplete;
    dialog.open = false;
    await dialog.updateComplete;
    dialog.open = true;
    await dialog.updateComplete;
    dialog.remove();
    stop();

    expect(changes).to.deep.equal([true, false, true, false]);
  });

  it('leaves the menus alone for slice progress, which only covers the content area', async () => {
    await fixture(html`<slice-progress-modal open></slice-progress-modal>`);
    expect(isScrimOpen()).to.be.false;
  });

  it('ignores an update that runs after the dialog was removed', async () => {
    const dialog = await fixture(html`<eject-confirm heading="Eject?"></eject-confirm>`);
    dialog.open = true;
    dialog.remove();
    await dialog.updateComplete;
    expect(isScrimOpen()).to.be.false;
  });

  it('counts a dialog shown by its data rather than an open flag', async () => {
    const notice = await fixture(html`<file-notice-dialog></file-notice-dialog>`);
    notice.notice = { title: 't', message: 'm' };
    await notice.updateComplete;
    expect(isScrimOpen()).to.be.true;
  });

  it('counts a native file dialog, and hides the Prepare model from Edit while up', () => {
    const target = { canUndo: true };
    setUndoTarget(target);
    expect(reachableUndoTarget()).to.equal(target);

    beginNativeDialog();

    expect(isScrimOpen()).to.be.true;
    expect(reachableUndoTarget()).to.be.null;
    expect(isEnabled('edit.undo')).to.be.false;
    expect(isEnabled('file.newProject')).to.be.false;
  });
});

describe('app-root behind a scrim', () => {
  let originalJavaCall;
  let blocked;

  beforeEach(() => {
    blocked = [];
    originalJavaCall = window.javaCall;
    window.javaCall = ({ request, onSuccess }) => {
      const msg = JSON.parse(request);
      if (msg.command === 'setMenusBlocked') blocked.push(msg.blocked);
      if (msg.command === 'handshake') onSuccess(JSON.stringify({ ok: true, javaVersion: 1 }));
      else if (msg.command === 'getPrintHeads') onSuccess('[]');
      else onSuccess('{}');
    };
  });

  afterEach(() => {
    window.javaCall = originalJavaCall;
    setUndoTarget(null);
  });

  it('blocks the menus while a dialog is up, ignores menu actions, and restores them after', async () => {
    const el = await fixture(html`<app-root></app-root>`);
    await new Promise((r) => setTimeout(r, 50));
    expect(blocked).to.deep.equal([false]);
    const opened = [];
    el.shadowRoot.getElementById('shell').openProject = (action) => opened.push(action);
    let undone = 0;
    setUndoTarget({ canUndo: true, undo: () => { undone += 1; } });
    const dialog = await fixture(html`<eject-confirm heading="Eject?" open></eject-confirm>`);

    window.__appBridge.onMenuAction('file.newProject');
    window.__appBridge.onMenuAction('edit.undo');
    expect(blocked).to.deep.equal([false, true]);
    expect(opened).to.deep.equal([]);
    expect(undone).to.equal(0);

    dialog.open = false;
    await dialog.updateComplete;
    window.__appBridge.onMenuAction('file.newProject');
    expect(blocked).to.deep.equal([false, true, false]);
    expect(opened).to.deep.equal(['create']);
  });
});
