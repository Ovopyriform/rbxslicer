/**
 * Accelerator matching: a key press must resolve to exactly the command Java bound it to, and keys the
 * app does not take (native text editing, unavailable commands) must be left to the browser.
 *
 * Run: cd ui && npm test
 */

import { expect } from '@open-wc/testing';
import { matchAccelerator, shouldHandle } from '../src/state/accelerators.js';

const accel = (id, key, mods = {}) => ({ id, key, ctrl: false, shift: false, alt: false, meta: false, ...mods });
const press = (key, mods = {}) => ({ key, ctrlKey: false, shiftKey: false, altKey: false, metaKey: false, ...mods });

const TABLE = [
  accel('file.newProject', 'N', { ctrl: true }),
  accel('edit.undo', 'Z', { ctrl: true }),
  accel('edit.redo', 'Z', { ctrl: true, shift: true }),
  accel('app.settings', ',', { ctrl: true }),
  accel('view.library', '2', { ctrl: true }),
];

describe('matchAccelerator', () => {
  it('matches a letter regardless of the case the browser reports', () => {
    expect(matchAccelerator(TABLE, press('n', { ctrlKey: true }))).to.equal('file.newProject');
    expect(matchAccelerator(TABLE, press('N', { ctrlKey: true }))).to.equal('file.newProject');
  });

  it('tells Ctrl+Z from Ctrl+Shift+Z', () => {
    expect(matchAccelerator(TABLE, press('z', { ctrlKey: true }))).to.equal('edit.undo');
    expect(matchAccelerator(TABLE, press('Z', { ctrlKey: true, shiftKey: true }))).to.equal('edit.redo');
  });

  it('matches digits and comma', () => {
    expect(matchAccelerator(TABLE, press('2', { ctrlKey: true }))).to.equal('view.library');
    expect(matchAccelerator(TABLE, press(',', { ctrlKey: true }))).to.equal('app.settings');
  });

  it('ignores a key without the bound modifiers, or with extra ones', () => {
    expect(matchAccelerator(TABLE, press('n'))).to.equal(null);
    expect(matchAccelerator(TABLE, press('n', { ctrlKey: true, altKey: true }))).to.equal(null);
    expect(matchAccelerator(TABLE, press('Control', { ctrlKey: true }))).to.equal(null);
  });

  it('matches nothing against an empty table (macOS)', () => {
    expect(matchAccelerator([], press('n', { ctrlKey: true }))).to.equal(null);
  });
});

describe('shouldHandle', () => {
  it('takes an enabled command', () => {
    expect(shouldHandle('file.newProject', { editable: false, enabled: true })).to.equal(true);
  });

  it('leaves an unavailable command to the browser', () => {
    expect(shouldHandle('edit.selectAll', { editable: false, enabled: false })).to.equal(false);
  });

  it('leaves native editing shortcuts to a focused text field', () => {
    for (const id of ['edit.undo', 'edit.redo', 'edit.cut', 'edit.copy', 'edit.paste', 'edit.selectAll'])
      expect(shouldHandle(id, { editable: true, enabled: true }), id).to.equal(false);
  });

  it('still takes app commands while a text field is focused', () => {
    expect(shouldHandle('view.library', { editable: true, enabled: true })).to.equal(true);
  });
});
