/**
 * menu-bar Edit menu tests: Copy always selectable; Cut/Paste/etc. only with a text field focused;
 * clicking the menu must not steal focus from that field.
 *
 * Run: cd ui && npm test
 */

import { html, fixture, expect } from '@open-wc/testing';
import '../src/components/menu-bar.js';
import { setUndoTarget } from '../src/state/project-undo.js';
import { setWorkspaceCommands } from '../src/state/workspace-commands.js';

const openMenu = (el, name) => {
  const trigger = [...el.shadowRoot.querySelectorAll('.trigger')].find((t) => t.textContent.trim().startsWith(name));
  trigger.dispatchEvent(new PointerEvent('pointerdown', { bubbles: true, composed: true }));
};
const openEdit = (el) => openMenu(el, 'Edit');
const item = (el, label) =>
  [...el.shadowRoot.querySelectorAll('.item')].find((i) => i.querySelector('span').textContent === label);

describe('menu-bar Edit menu', () => {
  afterEach(() => document.activeElement?.blur());

  it('disables everything but Copy when no text field is focused', async () => {
    const el = await fixture(html`<menu-bar></menu-bar>`);
    openEdit(el);
    await el.updateComplete;
    for (const l of ['Undo', 'Redo', 'Cut', 'Paste', 'Delete', 'Select All'])
      expect(item(el, l).classList.contains('disabled'), l).to.equal(true);
    expect(item(el, 'Copy').classList.contains('disabled')).to.equal(false);
  });

  it('enables all items when a text field is focused, and emits menu-action', async () => {
    const input = await fixture(html`<input type="text" />`);
    input.focus();
    const el = await fixture(html`<menu-bar></menu-bar>`);
    input.focus();
    openEdit(el);
    await el.updateComplete;
    expect(item(el, 'Paste').classList.contains('disabled')).to.equal(false);

    let action = null;
    el.addEventListener('menu-action', (e) => { action = e.detail; });
    item(el, 'Paste').click();
    expect(action).to.equal('edit.paste');
  });

  it('does not emit for a disabled item', async () => {
    const el = await fixture(html`<menu-bar></menu-bar>`);
    openEdit(el);
    await el.updateComplete;
    let fired = false;
    el.addEventListener('menu-action', () => { fired = true; });
    item(el, 'Cut').click();
    expect(fired).to.equal(false);
  });

  it('prevents default on mousedown so a focused field keeps focus', async () => {
    const el = await fixture(html`<menu-bar></menu-bar>`);
    const ev = new MouseEvent('mousedown', { bubbles: true, cancelable: true, composed: true });
    el.dispatchEvent(ev);
    expect(ev.defaultPrevented).to.equal(true);
  });

  describe('with a project undo target', () => {
    afterEach(() => setUndoTarget(null));

    it('enables Undo and Redo only for what the Prepare view can step, without a text field', async () => {
      setUndoTarget({ canUndo: true, canRedo: false, undo() {}, redo() {} });
      const el = await fixture(html`<menu-bar></menu-bar>`);
      openEdit(el);
      await el.updateComplete;
      expect(item(el, 'Undo').classList.contains('disabled')).to.equal(false);
      expect(item(el, 'Redo').classList.contains('disabled')).to.equal(true);
      expect(item(el, 'Cut').classList.contains('disabled')).to.equal(true);
    });

    it('enables Paste from a target with a copied model, leaving Cut off', async () => {
      setUndoTarget({ canUndo: false, canRedo: false, canPaste: true, undo() {}, redo() {} });
      const el = await fixture(html`<menu-bar></menu-bar>`);
      openEdit(el);
      await el.updateComplete;
      expect(item(el, 'Paste').classList.contains('disabled')).to.equal(false);
      expect(item(el, 'Cut').classList.contains('disabled')).to.equal(true);
    });

    it('emits edit.undo from the enabled item', async () => {
      setUndoTarget({ canUndo: true, canRedo: true, undo() {}, redo() {} });
      const el = await fixture(html`<menu-bar></menu-bar>`);
      openEdit(el);
      await el.updateComplete;
      let action = null;
      el.addEventListener('menu-action', (e) => { action = e.detail; });
      item(el, 'Undo').click();
      expect(action).to.equal('edit.undo');
    });
  });
});

describe('menu-bar pointer handling', () => {
  // A real press on an item precedes its click. The document-level close listener must not tear the
  // panel down on that press, or the click never reaches the item.
  const press = (target) => target.dispatchEvent(new PointerEvent('pointerdown', { bubbles: true, composed: true }));

  it('emits menu-action when the item is pressed and then clicked, like a real mouse', async () => {
    const el = await fixture(html`<menu-bar></menu-bar>`);
    let action = null;
    el.addEventListener('menu-action', (e) => { action = e.detail; });
    openMenu(el, 'View');
    await el.updateComplete;

    const library = item(el, 'Library');
    press(library);
    await el.updateComplete;
    item(el, 'Library').click();
    expect(action).to.equal('view.library');
  });

  it('closes the open menu when its trigger is pressed again', async () => {
    const el = await fixture(html`<menu-bar></menu-bar>`);
    openMenu(el, 'View');
    await el.updateComplete;
    expect(el.shadowRoot.querySelector('.panel')).to.not.equal(null);

    openMenu(el, 'View');
    await el.updateComplete;
    expect(el.shadowRoot.querySelector('.panel')).to.equal(null);
  });

  it('closes the open menu when something outside the bar is pressed', async () => {
    const el = await fixture(html`<menu-bar></menu-bar>`);
    openMenu(el, 'View');
    await el.updateComplete;

    press(document.body);
    await el.updateComplete;
    expect(el.shadowRoot.querySelector('.panel')).to.equal(null);
  });
});

describe('menu-bar Project menu', () => {
  afterEach(() => setWorkspaceCommands(null));

  it('offers Slice only while a Workspace command can run it', async () => {
    const el = await fixture(html`<menu-bar></menu-bar>`);
    let action = null;
    el.addEventListener('menu-action', (e) => { action = e.detail; });

    openMenu(el, 'Project');
    await el.updateComplete;
    expect(item(el, 'Slice').classList.contains('disabled')).to.equal(true);
    item(el, 'Slice').click();
    expect(action).to.equal(null);

    openMenu(el, 'Project'); // close
    setWorkspaceCommands({ 'project.slice': { enabled: true, run() {} } });
    openMenu(el, 'Project');
    await el.updateComplete;
    item(el, 'Slice').click();
    expect(action).to.equal('project.slice');
  });

  it('leaves navigation available with nothing registered', async () => {
    const el = await fixture(html`<menu-bar></menu-bar>`);
    openMenu(el, 'View');
    await el.updateComplete;
    expect(item(el, 'Print Heads').classList.contains('disabled')).to.equal(false);
    expect(item(el, 'Prepare').classList.contains('disabled')).to.equal(true);
  });
});
