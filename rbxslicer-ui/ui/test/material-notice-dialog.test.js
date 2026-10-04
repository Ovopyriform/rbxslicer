/**
 * material-notice-dialog behavioral tests (Rule TE-1).
 *
 * Purely property-driven, no bridge calls: tells the user a reel added a material to the library,
 * and the only way out is acknowledging it (`close`).
 *
 * Run: cd ui && npm test
 */

import { html, fixture, expect, oneEvent } from '@open-wc/testing';
import '../src/components/material-notice-dialog.js';

const CREATED = {
  seq: 1, kind: 'CREATED', materialId: 'U123', materialName: 'Mystery PLA', printerName: 'Bench Robox', reelNumber: 0,
};
const OVERRIDDEN = { ...CREATED, seq: 2, kind: 'OVERRIDDEN', materialId: 'RBX-PLA-NT001', materialName: 'Natural Clear', reelNumber: 1 };

describe('material-notice-dialog', () => {
  it('renders nothing without a notice', async () => {
    const el = await fixture(html`<material-notice-dialog></material-notice-dialog>`);
    expect(el.shadowRoot.querySelector('.dialog')).to.equal(null);
  });

  it('says a new material was added, naming it, the printer and the 1-based reel', async () => {
    const el = await fixture(html`<material-notice-dialog .notice=${CREATED}></material-notice-dialog>`);
    const text = el.shadowRoot.querySelector('.dialog').textContent;
    expect(text).to.contain('New material added');
    expect(text).to.contain('Mystery PLA');
    expect(text).to.contain('Bench Robox');
    expect(text).to.contain('Reel 1');
  });

  it('says an override was created for a modified bundled material', async () => {
    const el = await fixture(html`<material-notice-dialog .notice=${OVERRIDDEN}></material-notice-dialog>`);
    const text = el.shadowRoot.querySelector('.dialog').textContent;
    expect(text).to.contain('override');
    expect(text).to.contain('Natural Clear');
    expect(text).to.contain('Reel 2');
  });

  it('closes on OK', async () => {
    const el = await fixture(html`<material-notice-dialog .notice=${CREATED}></material-notice-dialog>`);
    setTimeout(() => el.shadowRoot.querySelector('rbx-button').shadowRoot.querySelector('button').click());
    await oneEvent(el, 'close');
  });

  it('closes on Escape', async () => {
    const el = await fixture(html`<material-notice-dialog .notice=${CREATED}></material-notice-dialog>`);
    setTimeout(() => window.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' })));
    await oneEvent(el, 'close');
  });
});
