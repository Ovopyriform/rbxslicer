/**
 * print-head-detail-dialog behavioral tests (Rule TE-1). Read-only, no bridge calls.
 *
 * Run: cd ui && npm test
 */

import { html, fixture, expect } from '@open-wc/testing';
import '../src/components/print-head-detail-dialog.js';

const DUAL = {
  id: 'RBX01-DM', name: 'Dual Material 0.4mm 0.4mm', description: 'Two heated nozzles.',
  type: 'DUAL_MATERIAL_HEAD', hardened: false, nozzleDiametersMm: [0.4, 0.4], heaterCount: 2, maxTemperatureC: 280,
};
const HARDENED = {
  id: 'RBXDV-S1', name: 'SingleX Experimental 0.6mm', description: null,
  type: 'SINGLE_MATERIAL_HEAD', hardened: true, nozzleDiametersMm: [0.6], heaterCount: 1, maxTemperatureC: null,
};

/** `label -> value text` for the dialog's detail rows. */
function rows(el) {
  return Object.fromEntries([...el.shadowRoot.querySelectorAll('.row')].map((r) => [
    r.querySelector('.row-label').textContent.trim(),
    r.querySelector('.row-value').textContent.trim(),
  ]));
}

describe('print-head-detail-dialog', () => {

  it('renders nothing without a head', async () => {
    const el = await fixture(html`<print-head-detail-dialog></print-head-detail-dialog>`);

    expect(el.shadowRoot.querySelector('.dialog')).to.equal(null);
  });

  it('shows the head specs, description and fitted printers', async () => {
    const el = await fixture(html`
      <print-head-detail-dialog .head=${DUAL} .fittedOn=${[{ identity: 'a', name: 'RBX-01', colourHex: null }]}></print-head-detail-dialog>
    `);

    expect(el.shadowRoot.querySelector('.desc').textContent).to.equal('Two heated nozzles.');
    expect(rows(el)).to.include({
      Model: 'RBX01-DM', Type: 'Dual material', Nozzles: '0.4 + 0.4 mm',
      Heaters: '2', 'Max nozzle': '280°C', Hardened: 'No',
    });
    expect(el.shadowRoot.querySelector('fitted-on').shadowRoot.textContent.trim()).to.equal('RBX-01');
    expect(el.shadowRoot.querySelector('rbx-pill[tone="warn"]')).to.equal(null);
  });

  it('flags a hardened head and tolerates a missing description and heater limit', async () => {
    const el = await fixture(html`<print-head-detail-dialog .head=${HARDENED}></print-head-detail-dialog>`);

    expect(el.shadowRoot.querySelector('rbx-pill[tone="warn"]').textContent).to.contain('Hardened');
    expect(el.shadowRoot.querySelector('.desc')).to.equal(null);
    expect(rows(el)).to.include({ Hardened: 'Yes', 'Max nozzle': '—' });
    expect(el.shadowRoot.querySelector('fitted-on').shadowRoot.textContent.trim()).to.equal('Not fitted');
  });

  it('says head definitions are not editable', async () => {
    const el = await fixture(html`<print-head-detail-dialog .head=${DUAL}></print-head-detail-dialog>`);

    expect(el.shadowRoot.querySelector('.lock-note').textContent).to.contain("can't be edited");
  });

  it('emits close from the footer button, the scrim and Escape', async () => {
    const el = await fixture(html`<print-head-detail-dialog .head=${DUAL}></print-head-detail-dialog>`);
    let closes = 0;
    el.addEventListener('close', () => { closes += 1; });

    el.shadowRoot.querySelector('.footer rbx-button').click();
    el.shadowRoot.querySelector('.scrim').click();
    window.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));

    expect(closes).to.equal(3);
  });

  it('does not close when the dialog body itself is clicked', async () => {
    const el = await fixture(html`<print-head-detail-dialog .head=${DUAL}></print-head-detail-dialog>`);
    let closes = 0;
    el.addEventListener('close', () => { closes += 1; });

    el.shadowRoot.querySelector('.dialog').click();

    expect(closes).to.equal(0);
  });
});
