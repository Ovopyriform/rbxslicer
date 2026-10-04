/**
 * library-info-dialog behavioral tests (Rule TE-1).
 *
 * This component makes no bridge calls of its own (Rule L-7/B-5) — these tests drive it purely
 * through its `library`/`saving`/`errorMessage` properties and assert on the events it emits.
 *
 * Run: cd ui && npm test
 */

import { html, fixture, expect } from '@open-wc/testing';
import '../src/components/library-info-dialog.js';

const BUNDLED_LIBRARY = {
  id: 'bundled', name: 'Sample Models', description: 'Bundled with the app.',
  colour: '#639922', path: null, origin: 'BUNDLED', writable: false, modelCount: 8,
};

const USER_LIBRARY = {
  id: 'lib-user-1', name: 'My models', description: null,
  colour: null, path: '/home/user/Model Library.rbxmlib', origin: 'USER', writable: true, modelCount: 3,
};

/** Finds an `<rbx-button>` in the dialog by its exact (trimmed) label text, then clicks its
 *  real inner `<button>` — same pattern as model-detail-dialog.test.js. */
function clickButton(el, text) {
  const button = [...el.shadowRoot.querySelectorAll('rbx-button')].find((b) => b.textContent.trim() === text);
  button.shadowRoot.querySelector('button').click();
}

function findButton(el, text) {
  return [...el.shadowRoot.querySelectorAll('rbx-button')].find((b) => b.textContent.trim() === text);
}

describe('library-info-dialog', () => {

  it('renders nothing when no library is set', async () => {
    const el = await fixture(html`<library-info-dialog></library-info-dialog>`);
    expect(el.shadowRoot.querySelector('.scrim')).to.not.exist;
  });

  it("shows a user library's name, colour, description, location and status", async () => {
    const el = await fixture(html`<library-info-dialog .library=${USER_LIBRARY}></library-info-dialog>`);

    expect(el.shadowRoot.querySelector('.title').textContent).to.include('My models');
    expect(el.shadowRoot.textContent).to.include('/home/user/Model Library.rbxmlib');
    expect(el.shadowRoot.textContent).to.include('Read/write');
    expect(el.shadowRoot.textContent).to.include('—'); // no description set
  });

  it("shows a bundled library's colour, description, 'Bundled' location and read-only status", async () => {
    const el = await fixture(html`<library-info-dialog .library=${BUNDLED_LIBRARY}></library-info-dialog>`);

    expect(el.shadowRoot.textContent).to.include('639922');
    expect(el.shadowRoot.textContent).to.include('Bundled with the app.');
    expect(el.shadowRoot.textContent).to.include('Bundled');
    expect(el.shadowRoot.textContent).to.include('Read only');
  });

  it('Edit library is disabled for a read-only (bundled) library, enabled for a writable one', async () => {
    const bundled = await fixture(html`<library-info-dialog .library=${BUNDLED_LIBRARY}></library-info-dialog>`);
    expect(findButton(bundled, 'Edit library').hasAttribute('disabled')).to.be.true;

    const user = await fixture(html`<library-info-dialog .library=${USER_LIBRARY}></library-info-dialog>`);
    expect(findButton(user, 'Edit library').hasAttribute('disabled')).to.be.false;
  });

  it('Reveal in Finder is disabled for a bundled library, enabled for a user one', async () => {
    const bundled = await fixture(html`<library-info-dialog .library=${BUNDLED_LIBRARY}></library-info-dialog>`);
    expect(findButton(bundled, 'Reveal in Finder').hasAttribute('disabled')).to.be.true;

    const user = await fixture(html`<library-info-dialog .library=${USER_LIBRARY}></library-info-dialog>`);
    expect(findButton(user, 'Reveal in Finder').hasAttribute('disabled')).to.be.false;
  });

  it('Reveal in Finder emits library-reveal with {libraryId}', async () => {
    const el = await fixture(html`<library-info-dialog .library=${USER_LIBRARY}></library-info-dialog>`);
    let detail = null;
    el.addEventListener('library-reveal', (e) => { detail = e.detail; });

    clickButton(el, 'Reveal in Finder');

    expect(detail).to.deep.equal({ libraryId: 'lib-user-1' });
  });

  it('entering edit mode does not mutate the library prop (Rule L-10)', async () => {
    const el = await fixture(html`<library-info-dialog .library=${USER_LIBRARY}></library-info-dialog>`);
    clickButton(el, 'Edit library');
    await el.updateComplete;

    const nameInput = el.shadowRoot.querySelector('text-input').shadowRoot.querySelector('input');
    nameInput.value = 'Changed name';
    nameInput.dispatchEvent(new Event('input'));
    await el.updateComplete;

    expect(el.library.name).to.equal('My models');
    expect(el.shadowRoot.querySelector('.title').textContent).to.include('Changed name');
  });

  it('Cancel discards the draft without emitting a save', async () => {
    const el = await fixture(html`<library-info-dialog .library=${USER_LIBRARY}></library-info-dialog>`);
    let saved = false;
    el.addEventListener('library-save', () => { saved = true; });

    clickButton(el, 'Edit library');
    await el.updateComplete;
    const nameInput = el.shadowRoot.querySelector('text-input').shadowRoot.querySelector('input');
    nameInput.value = 'Changed name';
    nameInput.dispatchEvent(new Event('input'));
    await el.updateComplete;

    clickButton(el, 'Cancel');
    await el.updateComplete;

    expect(saved).to.be.false;
    expect(el._editing).to.be.false;
    expect(el.shadowRoot.querySelector('.title').textContent).to.include('My models');
  });

  it('Save changes emits library-save with {libraryId, patch}', async () => {
    const el = await fixture(html`<library-info-dialog .library=${USER_LIBRARY}></library-info-dialog>`);
    let detail = null;
    el.addEventListener('library-save', (e) => { detail = e.detail; });

    clickButton(el, 'Edit library');
    await el.updateComplete;
    const nameInput = el.shadowRoot.querySelector('text-input').shadowRoot.querySelector('input');
    nameInput.value = 'Workshop parts';
    nameInput.dispatchEvent(new Event('input'));
    await el.updateComplete;

    clickButton(el, 'Save changes');

    expect(detail).to.deep.equal({
      libraryId: 'lib-user-1',
      patch: { name: 'Workshop parts', description: '', colour: null },
    });
  });

  it('a colour edit emits library-save with a "#"-prefixed hex', async () => {
    const el = await fixture(html`<library-info-dialog .library=${USER_LIBRARY}></library-info-dialog>`);
    let detail = null;
    el.addEventListener('library-save', (e) => { detail = e.detail; });

    clickButton(el, 'Edit library');
    await el.updateComplete;

    const colourField = el.shadowRoot.querySelector('colour-field');
    await colourField.updateComplete;
    const trigger = colourField.shadowRoot.querySelector('icon-button');
    await trigger.updateComplete;
    trigger.shadowRoot.querySelector('button').click();
    await colourField.updateComplete;
    colourField.shadowRoot.querySelector('.palette button[title="#185FA5"]').click();
    await colourField.updateComplete;
    colourField.shadowRoot.querySelector('.footer rbx-button[variant="primary"]').click();
    await el.updateComplete;

    clickButton(el, 'Save changes');

    expect(detail.patch.colour).to.equal('#185FA5');
  });

  it('Save changes is disabled once the name is cleared', async () => {
    const el = await fixture(html`<library-info-dialog .library=${USER_LIBRARY}></library-info-dialog>`);
    clickButton(el, 'Edit library');
    await el.updateComplete;
    const nameInput = el.shadowRoot.querySelector('text-input').shadowRoot.querySelector('input');
    nameInput.value = '   ';
    nameInput.dispatchEvent(new Event('input'));
    await el.updateComplete;

    expect(findButton(el, 'Save changes').hasAttribute('disabled')).to.be.true;
  });

  it('a rejected write shows the error inline and keeps the dialog in edit mode', async () => {
    const el = await fixture(html`<library-info-dialog .library=${USER_LIBRARY}></library-info-dialog>`);
    clickButton(el, 'Edit library');
    await el.updateComplete;

    el.errorMessage = 'Library is read-only: My models';
    await el.updateComplete;

    expect(el.shadowRoot.querySelector('.error').textContent).to.include('read-only');
    expect(el._editing).to.be.true;
  });

  it('Escape closes the dialog', async () => {
    const el = await fixture(html`<library-info-dialog .library=${USER_LIBRARY}></library-info-dialog>`);
    let closed = false;
    el.addEventListener('close', () => { closed = true; });

    window.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));

    expect(closed).to.be.true;
  });

  it('a scrim click closes the dialog', async () => {
    const el = await fixture(html`<library-info-dialog .library=${USER_LIBRARY}></library-info-dialog>`);
    let closed = false;
    el.addEventListener('close', () => { closed = true; });

    el.shadowRoot.querySelector('.scrim').dispatchEvent(new MouseEvent('click', { bubbles: true }));

    expect(closed).to.be.true;
  });

  it('opening a different library resets any in-progress edit', async () => {
    const el = await fixture(html`<library-info-dialog .library=${USER_LIBRARY}></library-info-dialog>`);
    clickButton(el, 'Edit library');
    await el.updateComplete;
    expect(el._editing).to.be.true;

    el.library = BUNDLED_LIBRARY;
    await el.updateComplete;

    expect(el._editing).to.be.false;
    expect(el.shadowRoot.querySelector('.title').textContent).to.include('Sample Models');
  });
});
