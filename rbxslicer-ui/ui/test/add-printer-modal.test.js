/**
 * add-printer-modal behavioral tests (Rule TE-1).
 *
 * Focused on the "Virtual printer" section — the model dropdown renders one option per
 * `printerModels` entry, and Add dispatches a composed `add-virtual-printer` event carrying the
 * selected model id and the typed display name. This component never calls the bridge itself
 * (Rule B-5/L-7), so no window.javaCall mock is needed.
 *
 * Run: cd ui && npm test
 */

import { html, fixture, expect } from '@open-wc/testing';
import '../src/components/add-printer-modal.js';

const PRINTER_MODELS = [
  { id: 'RBX01', name: 'Robox' },
  { id: 'RBX02', name: 'RoboxDual' },
  { id: 'RBX10', name: 'RoboxPRO' },
];

describe('add-printer-modal', () => {

  it('renders one option per printer model, defaulting to the first', async () => {
    const el = await fixture(html`
      <add-printer-modal open .printerModels=${PRINTER_MODELS}></add-printer-modal>
    `);

    const options = el.shadowRoot.querySelectorAll('.select-field select option');
    expect(options.length).to.equal(3);
    expect([...options].map((o) => o.value)).to.deep.equal(['RBX01', 'RBX02', 'RBX10']);
    expect([...options].map((o) => o.textContent)).to.deep.equal(['Robox', 'RoboxDual', 'RoboxPRO']);
    expect(el._virtualModel).to.equal('RBX01');
  });

  it('adding a virtual printer dispatches add-virtual-printer with the selected model and typed name', async () => {
    const el = await fixture(html`
      <add-printer-modal open .printerModels=${PRINTER_MODELS}></add-printer-modal>
    `);

    const select = el.shadowRoot.querySelector('.select-field select');
    select.value = 'RBX10';
    select.dispatchEvent(new Event('change'));
    await el.updateComplete;

    const nameInput = el.shadowRoot.querySelector('.virtual-row text-input');
    nameInput.dispatchEvent(new CustomEvent('input-change', { detail: { value: 'Workshop RBX10' } }));
    await el.updateComplete;

    let detail = null;
    el.addEventListener('add-virtual-printer', (e) => { detail = e.detail; });
    el.shadowRoot.querySelector('.virtual-row rbx-button').click();

    expect(detail).to.deep.equal({ model: 'RBX10', displayName: 'Workshop RBX10' });
  });

  it('the Add button is disabled while busy or with no model available', async () => {
    const busy = await fixture(html`
      <add-printer-modal open busy .printerModels=${PRINTER_MODELS}></add-printer-modal>
    `);
    expect(busy.shadowRoot.querySelector('.virtual-row rbx-button').disabled).to.equal(true);

    const noModels = await fixture(html`
      <add-printer-modal open .printerModels=${[]}></add-printer-modal>
    `);
    expect(noModels._virtualModel).to.equal('');
    expect(noModels.shadowRoot.querySelector('.virtual-row rbx-button').disabled).to.equal(true);
  });

  it('resets the virtual-printer selection every time the modal re-opens', async () => {
    const el = await fixture(html`
      <add-printer-modal open .printerModels=${PRINTER_MODELS}></add-printer-modal>
    `);
    el._virtualModel = 'RBX10';
    el._virtualName = 'Leftover';
    el.open = false;
    await el.updateComplete;

    el.open = true;
    await el.updateComplete;

    expect(el._virtualModel).to.equal('RBX01');
    expect(el._virtualName).to.equal('');
  });

});
