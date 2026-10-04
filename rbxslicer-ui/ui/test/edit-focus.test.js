/**
 * edit-focus behavioral tests: the Edit menu only offers Cut/Paste/Undo/Redo/Select all when a
 * writable text field is focused; read-only values stay copy-only.
 *
 * Run: cd ui && npm test
 */

import { html, fixture, expect } from '@open-wc/testing';
import { isEditableFocus, installEditMenuSync } from '../src/state/edit-focus.js';
import '../src/design-system/text-input.js';

describe('isEditableFocus', () => {
  afterEach(() => document.activeElement?.blur());

  it('is true for a focused writable text input', async () => {
    const el = await fixture(html`<input type="text" />`);
    el.focus();
    expect(isEditableFocus()).to.equal(true);
  });

  it('is true for an input nested in a shadow root (text-input)', async () => {
    const el = await fixture(html`<text-input value="x"></text-input>`);
    el.focus();
    expect(isEditableFocus()).to.equal(true);
  });

  it('is false for a read-only input', async () => {
    const el = await fixture(html`<input type="text" readonly />`);
    el.focus();
    expect(isEditableFocus()).to.equal(false);
  });

  it('is false for non-text inputs and plain focusable text', async () => {
    const box = await fixture(html`<input type="checkbox" />`);
    box.focus();
    expect(isEditableFocus()).to.equal(false);
    const div = await fixture(html`<div tabindex="0">value</div>`);
    div.focus();
    expect(isEditableFocus()).to.equal(false);
  });

  it('is true for a writable textarea, false for a readonly one', async () => {
    const rw = await fixture(html`<textarea></textarea>`);
    rw.focus();
    expect(isEditableFocus()).to.equal(true);
    const ro = await fixture(html`<textarea readonly></textarea>`);
    ro.focus();
    expect(isEditableFocus()).to.equal(false);
  });
});

describe('installEditMenuSync', () => {
  it('keeps only Copy enabled with no text field focused, and enables the rest on focus', async () => {
    const calls = [];
    const api = { setMenuState: async (s) => { calls.push(s); return {}; } };
    const input = await fixture(html`<input type="text" />`);
    input.blur();
    const uninstall = installEditMenuSync(api);
    try {
      expect(calls).to.have.length(1);
      expect(calls[0]['edit.copy']).to.equal(true);
      expect(calls[0]['edit.cut']).to.equal(false);
      expect(calls[0]['edit.paste']).to.equal(false);

      input.focus();
      expect(calls).to.have.length(2);
      expect(calls[1]['edit.cut']).to.equal(true);
      expect(calls[1]['edit.paste']).to.equal(true);
      expect(calls[1]['edit.copy']).to.equal(true);
    } finally {
      uninstall();
      input.blur();
    }
  });

  it('does not re-send when the answer is unchanged', async () => {
    const calls = [];
    const api = { setMenuState: async (s) => { calls.push(s); return {}; } };
    const a = await fixture(html`<input type="text" />`);
    const b = await fixture(html`<input type="text" />`);
    const uninstall = installEditMenuSync(api);
    try {
      a.focus();
      const n = calls.length;
      b.focus();
      await new Promise((r) => setTimeout(r, 10));
      expect(calls.length).to.equal(n);
    } finally {
      uninstall();
      b.blur();
    }
  });
});
