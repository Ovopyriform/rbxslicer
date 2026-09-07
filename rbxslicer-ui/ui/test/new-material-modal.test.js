/**
 * new-material-modal behavioral tests (Rule TE-1).
 *
 * Run: cd ui && npm test
 */

import { html, fixture, expect } from '@open-wc/testing';
import '../src/components/new-material-modal.js';

const MATERIALS = [
  { id: 'RBX-PLA-A50001', name: 'Atomic Grey', category: 'Generic' },
  { id: 'U0123456789ABCDE', name: 'Custom Blend', category: 'User' },
];

/** Finds an `<rbx-button>` in the footer by its exact (trimmed) label text. */
function footerButton(el, text) {
  return [...el.shadowRoot.querySelectorAll('rbx-button')].find((b) => b.textContent.trim() === text);
}

/** Clicks a design-system button/icon-button element via its real inner `<button>`. */
function click(el) {
  el.shadowRoot.querySelector('button').click();
}

function choice(el, title) {
  return [...el.shadowRoot.querySelectorAll('.choice')]
    .find((c) => c.querySelector('.choice-title').textContent.trim().includes(title));
}

describe('new-material-modal', () => {

  it('renders nothing when closed', async () => {
    const el = await fixture(html`<new-material-modal .materials=${MATERIALS}></new-material-modal>`);
    expect(el.shadowRoot.querySelector('.scrim')).to.not.exist;
  });

  it('shows both choice cards when open, with "Start fresh" selected by default', async () => {
    const el = await fixture(html`<new-material-modal ?open=${true} .materials=${MATERIALS}></new-material-modal>`);
    expect(choice(el, 'Start fresh')).to.exist;
    expect(choice(el, 'Copy an existing material')).to.exist;
    expect(choice(el, 'Start fresh').getAttribute('aria-checked')).to.equal('true');
    expect(choice(el, 'Copy an existing material').getAttribute('aria-checked')).to.equal('false');
  });

  it('shows no copy-from select until "Copy an existing material" is picked', async () => {
    const el = await fixture(html`<new-material-modal ?open=${true} .materials=${MATERIALS}></new-material-modal>`);
    expect(el.shadowRoot.querySelector('select')).to.not.exist;

    choice(el, 'Copy an existing material').click();
    await el.updateComplete;

    expect(el.shadowRoot.querySelector('select')).to.exist;
  });

  it('the copy-from options are the material names, sorted, keyed by id', async () => {
    const el = await fixture(html`<new-material-modal ?open=${true} .materials=${MATERIALS}></new-material-modal>`);
    choice(el, 'Copy an existing material').click();
    await el.updateComplete;

    const options = [...el.shadowRoot.querySelectorAll('option')];
    expect(options.map((o) => o.textContent)).to.deep.equal(['Atomic Grey', 'Custom Blend']);
    expect(options.map((o) => o.value)).to.deep.equal(['RBX-PLA-A50001', 'U0123456789ABCDE']);
  });

  it('Continue on "start fresh" emits material-new with source: null', async () => {
    const el = await fixture(html`<new-material-modal ?open=${true} .materials=${MATERIALS}></new-material-modal>`);
    let detail = null;
    el.addEventListener('material-new', (e) => { detail = e.detail; });

    footerButton(el, 'Continue').shadowRoot.querySelector('button').click();

    expect(detail).to.deep.equal({ source: null });
  });

  it('Continue after picking a copy source emits material-new with that material', async () => {
    const el = await fixture(html`<new-material-modal ?open=${true} .materials=${MATERIALS}></new-material-modal>`);
    choice(el, 'Copy an existing material').click();
    await el.updateComplete;
    const select = el.shadowRoot.querySelector('select');
    select.value = 'U0123456789ABCDE';
    select.dispatchEvent(new Event('change'));
    await el.updateComplete;

    let detail = null;
    el.addEventListener('material-new', (e) => { detail = e.detail; });
    footerButton(el, 'Continue').shadowRoot.querySelector('button').click();

    expect(detail.source.id).to.equal('U0123456789ABCDE');
  });

  it('Continue is disabled in copy mode with no materials to copy from', async () => {
    const el = await fixture(html`<new-material-modal ?open=${true} .materials=${[]}></new-material-modal>`);
    choice(el, 'Copy an existing material').click();
    await el.updateComplete;

    expect(footerButton(el, 'Continue').disabled).to.be.true;
  });

  it('resets to "start fresh" every time it reopens', async () => {
    const el = await fixture(html`<new-material-modal ?open=${true} .materials=${MATERIALS}></new-material-modal>`);
    choice(el, 'Copy an existing material').click();
    await el.updateComplete;

    el.open = false;
    await el.updateComplete;
    el.open = true;
    await el.updateComplete;

    expect(choice(el, 'Start fresh').getAttribute('aria-checked')).to.equal('true');
    expect(el.shadowRoot.querySelector('select')).to.not.exist;
  });

  it('dispatches close when the close button is clicked', async () => {
    const el = await fixture(html`<new-material-modal ?open=${true} .materials=${MATERIALS}></new-material-modal>`);
    let closed = false;
    el.addEventListener('close', () => { closed = true; });

    click(el.shadowRoot.querySelector('icon-button'));

    expect(closed).to.be.true;
  });

  it('dispatches close when Cancel is clicked', async () => {
    const el = await fixture(html`<new-material-modal ?open=${true} .materials=${MATERIALS}></new-material-modal>`);
    let closed = false;
    el.addEventListener('close', () => { closed = true; });

    footerButton(el, 'Cancel').shadowRoot.querySelector('button').click();

    expect(closed).to.be.true;
  });

  it('dispatches close on Escape while open', async () => {
    const el = await fixture(html`<new-material-modal ?open=${true} .materials=${MATERIALS}></new-material-modal>`);
    let closed = false;
    el.addEventListener('close', () => { closed = true; });

    window.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));

    expect(closed).to.be.true;
  });

  it('dispatches close on a scrim click', async () => {
    const el = await fixture(html`<new-material-modal ?open=${true} .materials=${MATERIALS}></new-material-modal>`);
    let closed = false;
    el.addEventListener('close', () => { closed = true; });

    el.shadowRoot.querySelector('.scrim').dispatchEvent(new MouseEvent('click', { bubbles: true }));

    expect(closed).to.be.true;
  });

});
