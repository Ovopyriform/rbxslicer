/**
 * Which menu commands the page will run: Cut and Select all need a focused text field; Undo, Redo and
 * Paste also follow the Prepare view's project; Workspace commands follow what registered them.
 *
 * Run: cd ui && npm test
 */

import { html, fixture, expect } from '@open-wc/testing';
import { isEnabled } from '../src/state/menu-availability.js';
import { setUndoTarget } from '../src/state/project-undo.js';
import { setWorkspaceCommands } from '../src/state/workspace-commands.js';

const EDIT = ['edit.undo', 'edit.redo', 'edit.cut', 'edit.paste', 'edit.delete', 'edit.selectAll'];

describe('menu availability', () => {
  afterEach(() => {
    document.activeElement?.blur();
    setUndoTarget(null);
    setWorkspaceCommands(null);
  });

  it('disables everything but Copy when no text field is focused', () => {
    for (const id of EDIT) expect(isEnabled(id), id).to.equal(false);
    expect(isEnabled('edit.copy')).to.equal(true);
  });

  it('enables the text editing commands while a text field is focused, but not Delete', async () => {
    const input = await fixture(html`<input type="text" />`);
    input.focus();
    for (const id of EDIT) expect(isEnabled(id), id).to.equal(id !== 'edit.delete');
  });

  it('follows what the Prepare view can step and paste', () => {
    setUndoTarget({ canUndo: true, canRedo: false, canPaste: true, undo() {}, redo() {} });
    expect(isEnabled('edit.undo')).to.equal(true);
    expect(isEnabled('edit.redo')).to.equal(false);
    expect(isEnabled('edit.paste')).to.equal(true);
    expect(isEnabled('edit.cut')).to.equal(false);
  });

  it('offers a Workspace command only while one can run it, and leaves navigation alone', () => {
    expect(isEnabled('project.slice')).to.equal(false);
    expect(isEnabled('view.heads')).to.equal(true);
    setWorkspaceCommands({ 'project.slice': { enabled: true, run() {} } });
    expect(isEnabled('project.slice')).to.equal(true);
  });
});
