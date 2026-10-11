/**
 * add-model-modal behavioral tests (Rule TE-1).
 *
 * Run: cd ui && npm test
 */

import { html, fixture, expect } from '@open-wc/testing';
import '../src/components/add-model-modal.js';

function footerButton(el, text) {
  return [...el.shadowRoot.querySelectorAll('rbx-button')].find((b) => b.textContent.trim() === text);
}

function choice(el, title) {
  return [...el.shadowRoot.querySelectorAll('.choice')]
    .find((c) => c.querySelector('.choice-title').textContent.trim().includes(title));
}

describe('add-model-modal', () => {

  it('renders nothing when closed', async () => {
    const el = await fixture(html`<add-model-modal></add-model-modal>`);
    expect(el.shadowRoot.querySelector('.scrim')).to.not.exist;
  });

  it('offers library and file, with "From library" selected by default', async () => {
    const el = await fixture(html`<add-model-modal ?open=${true}></add-model-modal>`);
    expect(choice(el, 'From library').getAttribute('aria-checked')).to.equal('true');
    expect(choice(el, 'From file').getAttribute('aria-checked')).to.equal('false');
  });

  it('Continue emits model-source-chosen with the default, then with the picked mode', async () => {
    const el = await fixture(html`<add-model-modal ?open=${true}></add-model-modal>`);
    const seen = [];
    el.addEventListener('model-source-chosen', (e) => seen.push(e.detail));

    footerButton(el, 'Continue').shadowRoot.querySelector('button').click();
    choice(el, 'From file').click();
    await el.updateComplete;
    footerButton(el, 'Continue').shadowRoot.querySelector('button').click();

    expect(seen).to.deep.equal([{ mode: 'library' }, { mode: 'file' }]);
  });

  it('Cancel emits close', async () => {
    const el = await fixture(html`<add-model-modal ?open=${true}></add-model-modal>`);
    let closed = false;
    el.addEventListener('close', () => { closed = true; });

    footerButton(el, 'Cancel').shadowRoot.querySelector('button').click();

    expect(closed).to.be.true;
  });
});
