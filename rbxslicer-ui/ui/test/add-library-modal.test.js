/**
 * add-library-modal behavioral tests (Rule TE-1).
 *
 * Run: cd ui && npm test
 */

import { html, fixture, expect } from '@open-wc/testing';
import '../src/components/add-library-modal.js';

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

describe('add-library-modal', () => {

  it('renders nothing when closed', async () => {
    const el = await fixture(html`<add-library-modal></add-library-modal>`);
    expect(el.shadowRoot.querySelector('.scrim')).to.not.exist;
  });

  it('shows both choice cards when open, with "Create new library" selected by default', async () => {
    const el = await fixture(html`<add-library-modal ?open=${true}></add-library-modal>`);
    expect(choice(el, 'Create new library')).to.exist;
    expect(choice(el, 'Open existing library')).to.exist;
    expect(choice(el, 'Create new library').getAttribute('aria-checked')).to.equal('true');
    expect(choice(el, 'Open existing library').getAttribute('aria-checked')).to.equal('false');
  });

  it('clicking a choice card selects it', async () => {
    const el = await fixture(html`<add-library-modal ?open=${true}></add-library-modal>`);

    choice(el, 'Open existing library').click();
    await el.updateComplete;

    expect(choice(el, 'Open existing library').getAttribute('aria-checked')).to.equal('true');
    expect(choice(el, 'Create new library').getAttribute('aria-checked')).to.equal('false');
  });

  it('Continue on the default selection emits library-source-chosen with mode: create', async () => {
    const el = await fixture(html`<add-library-modal ?open=${true}></add-library-modal>`);
    let detail = null;
    el.addEventListener('library-source-chosen', (e) => { detail = e.detail; });

    footerButton(el, 'Continue').shadowRoot.querySelector('button').click();

    expect(detail).to.deep.equal({ mode: 'create' });
  });

  it('Continue after picking "Open existing library" emits mode: open', async () => {
    const el = await fixture(html`<add-library-modal ?open=${true}></add-library-modal>`);
    choice(el, 'Open existing library').click();
    await el.updateComplete;

    let detail = null;
    el.addEventListener('library-source-chosen', (e) => { detail = e.detail; });
    footerButton(el, 'Continue').shadowRoot.querySelector('button').click();

    expect(detail).to.deep.equal({ mode: 'open' });
  });

  it('resets to "Create new library" every time it reopens', async () => {
    const el = await fixture(html`<add-library-modal ?open=${true}></add-library-modal>`);
    choice(el, 'Open existing library').click();
    await el.updateComplete;

    el.open = false;
    await el.updateComplete;
    el.open = true;
    await el.updateComplete;

    expect(choice(el, 'Create new library').getAttribute('aria-checked')).to.equal('true');
  });

  it('dispatches close when the close button is clicked', async () => {
    const el = await fixture(html`<add-library-modal ?open=${true}></add-library-modal>`);
    let closed = false;
    el.addEventListener('close', () => { closed = true; });

    click(el.shadowRoot.querySelector('icon-button'));

    expect(closed).to.be.true;
  });

  it('dispatches close when Cancel is clicked', async () => {
    const el = await fixture(html`<add-library-modal ?open=${true}></add-library-modal>`);
    let closed = false;
    el.addEventListener('close', () => { closed = true; });

    footerButton(el, 'Cancel').shadowRoot.querySelector('button').click();

    expect(closed).to.be.true;
  });

  it('dispatches close on Escape while open', async () => {
    const el = await fixture(html`<add-library-modal ?open=${true}></add-library-modal>`);
    let closed = false;
    el.addEventListener('close', () => { closed = true; });

    window.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));

    expect(closed).to.be.true;
  });

  it('dispatches close on a scrim click', async () => {
    const el = await fixture(html`<add-library-modal ?open=${true}></add-library-modal>`);
    let closed = false;
    el.addEventListener('close', () => { closed = true; });

    el.shadowRoot.querySelector('.scrim').dispatchEvent(new MouseEvent('click', { bubbles: true }));

    expect(closed).to.be.true;
  });

});
