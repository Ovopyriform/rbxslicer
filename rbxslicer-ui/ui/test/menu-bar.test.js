/**
 * menu-bar Edit menu tests: Copy always selectable; Cut/Paste/etc. only with a text field focused;
 * clicking the menu must not steal focus from that field.
 *
 * Run: cd ui && npm test
 */

import { html, fixture, expect } from '@open-wc/testing';
import '../src/components/menu-bar.js';
import { setUndoTarget } from '../src/state/project-undo.js';

const openEdit = (el) => {
  const trigger = [...el.shadowRoot.querySelectorAll('.trigger')].find((t) => t.textContent.trim().startsWith('Edit'));
  trigger.dispatchEvent(new PointerEvent('pointerdown', { bubbles: true, composed: true }));
};
const item = (el, label) =>
  [...el.shadowRoot.querySelectorAll('.item')].find((i) => i.querySelector('span').textContent === label);

describe('menu-bar Edit menu', () => {
  afterEach(() => document.activeElement?.blur());

  it('disables everything but Copy when no text field is focused', async () => {
    const el = await fixture(html`<menu-bar></menu-bar>`);
    openEdit(el);
    await el.updateComplete;
    for (const l of ['Undo', 'Redo', 'Cut', 'Paste', 'Select all'])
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
