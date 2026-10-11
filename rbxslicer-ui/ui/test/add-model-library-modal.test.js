/**
 * add-model-library-modal behavioral tests (Rule TE-1).
 *
 * Run: cd ui && npm test
 */

import { html, fixture, expect } from '@open-wc/testing';
import '../src/components/add-model-library-modal.js';

const LIBRARIES = [
  { id: 'lib-b', name: 'B models' },
  { id: 'lib-a', name: 'A models' },
];

/** Finds an `<rbx-button>` in the footer by its exact (trimmed) label text. */
function footerButton(el, text) {
  return [...el.shadowRoot.querySelectorAll('rbx-button')].find((b) => b.textContent.trim() === text);
}

/** Clicks a design-system button/icon-button element via its real inner `<button>`. */
function click(el) {
  el.shadowRoot.querySelector('button').click();
}

describe('add-model-library-modal', () => {

  it('renders nothing when closed', async () => {
    const el = await fixture(html`<add-model-library-modal .libraries=${LIBRARIES}></add-model-library-modal>`);
    expect(el.shadowRoot.querySelector('.scrim')).to.not.exist;
  });

  it('lists the libraries sorted by name, keyed by id, with the first selected by default', async () => {
    const el = await fixture(html`<add-model-library-modal ?open=${true} .libraries=${LIBRARIES}></add-model-library-modal>`);
    const options = [...el.shadowRoot.querySelectorAll('option')];
    expect(options.map((o) => o.textContent)).to.deep.equal(['A models', 'B models']);
    expect(options.map((o) => o.value)).to.deep.equal(['lib-a', 'lib-b']);
    expect(el.shadowRoot.querySelector('select').value).to.equal('lib-a');
  });

  it('Add emits library-chosen with the selected id', async () => {
    const el = await fixture(html`<add-model-library-modal ?open=${true} .libraries=${LIBRARIES}></add-model-library-modal>`);
    const select = el.shadowRoot.querySelector('select');
    select.value = 'lib-b';
    select.dispatchEvent(new Event('change'));
    await el.updateComplete;

    let detail = null;
    el.addEventListener('library-chosen', (e) => { detail = e.detail; });
    footerButton(el, 'Add').shadowRoot.querySelector('button').click();

    expect(detail).to.deep.equal({ libraryId: 'lib-b' });
  });

  it('Add is disabled with no libraries to choose from', async () => {
    const el = await fixture(html`<add-model-library-modal ?open=${true} .libraries=${[]}></add-model-library-modal>`);
    expect(footerButton(el, 'Add').disabled).to.be.true;
  });

  it('resets to the first library every time it reopens', async () => {
    const el = await fixture(html`<add-model-library-modal ?open=${true} .libraries=${LIBRARIES}></add-model-library-modal>`);
    const select = el.shadowRoot.querySelector('select');
    select.value = 'lib-b';
    select.dispatchEvent(new Event('change'));
    await el.updateComplete;

    el.open = false;
    await el.updateComplete;
    el.open = true;
    await el.updateComplete;

    expect(el.shadowRoot.querySelector('select').value).to.equal('lib-a');
  });

  it('dispatches close when the close button is clicked', async () => {
    const el = await fixture(html`<add-model-library-modal ?open=${true} .libraries=${LIBRARIES}></add-model-library-modal>`);
    let closed = false;
    el.addEventListener('close', () => { closed = true; });

    click(el.shadowRoot.querySelector('icon-button'));

    expect(closed).to.be.true;
  });

  it('dispatches close when Cancel is clicked', async () => {
    const el = await fixture(html`<add-model-library-modal ?open=${true} .libraries=${LIBRARIES}></add-model-library-modal>`);
    let closed = false;
    el.addEventListener('close', () => { closed = true; });

    footerButton(el, 'Cancel').shadowRoot.querySelector('button').click();

    expect(closed).to.be.true;
  });

  it('dispatches close on Escape while open', async () => {
    const el = await fixture(html`<add-model-library-modal ?open=${true} .libraries=${LIBRARIES}></add-model-library-modal>`);
    let closed = false;
    el.addEventListener('close', () => { closed = true; });

    window.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));

    expect(closed).to.be.true;
  });

  it('dispatches close on a scrim click', async () => {
    const el = await fixture(html`<add-model-library-modal ?open=${true} .libraries=${LIBRARIES}></add-model-library-modal>`);
    let closed = false;
    el.addEventListener('close', () => { closed = true; });

    el.shadowRoot.querySelector('.scrim').dispatchEvent(new MouseEvent('click', { bubbles: true }));

    expect(closed).to.be.true;
  });

});

describe('add-model-library-modal custom copy', () => {
  it('shows the supplied heading, message and button labels', async () => {
    const el = await fixture(html`<add-model-library-modal ?open=${true} .libraries=${LIBRARIES}
      heading="Also add part.stl to a library?" message="Reuse it later."
      confirmLabel="Add to library" cancelLabel="Not now"></add-model-library-modal>`);

    expect(el.shadowRoot.querySelector('.title').textContent).to.equal('Also add part.stl to a library?');
    expect(el.shadowRoot.querySelector('.message').textContent).to.equal('Reuse it later.');
    expect(footerButton(el, 'Add to library')).to.exist;
    expect(footerButton(el, 'Not now')).to.exist;
  });
});
