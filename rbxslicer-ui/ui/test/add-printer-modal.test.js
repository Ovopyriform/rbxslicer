/**
 * add-printer-modal behavioral tests (Rule TE-1).
 *
 * Focused on the virtual-printer sub-view (the design's "Add a virtual printer" flow): a link in
 * the main view opens a sub-view with a display name, a model dropdown (one option per
 * `printerModels` entry), and a print head dropdown filtered to the chosen model's
 * `compatibleHeads`; Create dispatches a composed `add-virtual-printer` event carrying the model
 * id, display name and head id. This component never calls the bridge itself (Rule B-5/L-7), so
 * no window.javaCall mock is needed.
 *
 * Run: cd ui && npm test
 */

import { html, fixture, expect } from '@open-wc/testing';
import '../src/components/add-printer-modal.js';

const PRINTER_MODELS = [
  { id: 'RBX01', name: 'Robox', compatibleHeads: ['RBX01-SM', 'RBX01-DM'] },
  { id: 'RBX02', name: 'RoboxDual', compatibleHeads: ['RBX01-DM'] },
  { id: 'RBX10', name: 'RoboxPRO', compatibleHeads: ['RBX01-DM', 'RBXDV-S1'] },
];

const PRINT_HEADS = [
  { id: 'RBX01-SM', name: 'Single Material Head' },
  { id: 'RBX01-DM', name: 'Dual Material Head' },
  { id: 'RBXDV-S1', name: 'Single Lite Head' },
];

const open = () => fixture(html`
  <add-printer-modal open .printerModels=${PRINTER_MODELS} .printHeads=${PRINT_HEADS}></add-printer-modal>
`);

const openVirtual = async () => {
  const el = await open();
  el.shadowRoot.querySelector('.js-virtual').click();
  await el.updateComplete;
  return el;
};

const choose = async (el, selector, value) => {
  const select = el.shadowRoot.querySelector(selector);
  select.value = value;
  select.dispatchEvent(new Event('change'));
  await el.updateComplete;
};

describe('add-printer-modal', () => {

  it('footer is a single Close button that closes the modal — no Cancel or Connect', async () => {
    const el = await open();
    const buttons = [...el.shadowRoot.querySelectorAll('.footer rbx-button')];
    expect(buttons.map((b) => b.textContent.trim())).to.deep.equal(['Close']);

    let closed = 0;
    el.addEventListener('close', () => { closed += 1; });
    buttons[0].click();
    expect(closed).to.equal(1);
  });

  it('offers a virtual-printer link that opens the sub-view, and Back returns to the main view', async () => {
    const el = await open();
    expect(el.shadowRoot.querySelector('[aria-label="Add a printer"]')).to.not.equal(null);

    el.shadowRoot.querySelector('.js-virtual').click();
    await el.updateComplete;
    expect(el.shadowRoot.querySelector('[aria-label="Add a virtual printer"]')).to.not.equal(null);

    el.shadowRoot.querySelector('.js-back').click();
    await el.updateComplete;
    expect(el.shadowRoot.querySelector('[aria-label="Add a printer"]')).to.not.equal(null);
  });

  it('renders one model option per printer model, defaulting to the first', async () => {
    const el = await openVirtual();

    const options = el.shadowRoot.querySelectorAll('.js-virtual-model option');
    expect([...options].map((o) => o.value)).to.deep.equal(['RBX01', 'RBX02', 'RBX10']);
    expect([...options].map((o) => o.textContent)).to.deep.equal(['Robox', 'RoboxDual', 'RoboxPRO']);
    expect(el._virtualModel).to.equal('RBX01');
  });

  it('lists only the chosen model\'s compatible heads, resetting the head when the model changes', async () => {
    const el = await openVirtual();
    const heads = () => [...el.shadowRoot.querySelectorAll('.js-virtual-head option')].map((o) => o.value);

    expect(heads()).to.deep.equal(['RBX01-SM', 'RBX01-DM']);
    expect(el._virtualHead).to.equal('RBX01-SM');

    await choose(el, '.js-virtual-head', 'RBX01-DM');
    await choose(el, '.js-virtual-model', 'RBX10');

    expect(heads()).to.deep.equal(['RBX01-DM', 'RBXDV-S1']);
    expect(el._virtualHead).to.equal('RBX01-DM');
  });

  it('picks up the head library when it arrives after the modal has opened', async () => {
    const el = await fixture(html`
      <add-printer-modal open .printerModels=${PRINTER_MODELS}></add-printer-modal>
    `);
    expect(el._virtualHead).to.equal('');

    el.printHeads = PRINT_HEADS;
    await el.updateComplete;

    expect(el._virtualHead).to.equal('RBX01-SM');
  });

  it('Create dispatches add-virtual-printer with the model, typed name and chosen head', async () => {
    const el = await openVirtual();
    await choose(el, '.js-virtual-model', 'RBX10');
    await choose(el, '.js-virtual-head', 'RBXDV-S1');
    el.shadowRoot.querySelector('text-input')
      .dispatchEvent(new CustomEvent('input-change', { detail: { value: 'Workshop RBX10' } }));
    await el.updateComplete;

    let detail = null;
    el.addEventListener('add-virtual-printer', (e) => { detail = e.detail; });
    el.shadowRoot.querySelector('.js-create').click();

    expect(detail).to.deep.equal({ model: 'RBX10', displayName: 'Workshop RBX10', head: 'RBXDV-S1' });
  });

  it('Create is disabled while busy, with no model, or with no head available', async () => {
    const busy = await openVirtual();
    busy.busy = true;
    await busy.updateComplete;
    expect(busy.shadowRoot.querySelector('.js-create').disabled).to.equal(true);

    const noModels = await fixture(html`<add-printer-modal open .printerModels=${[]}></add-printer-modal>`);
    noModels.shadowRoot.querySelector('.js-virtual').click();
    await noModels.updateComplete;
    expect(noModels._virtualModel).to.equal('');
    expect(noModels.shadowRoot.querySelector('.js-create').disabled).to.equal(true);

    const noHeads = await fixture(html`
      <add-printer-modal open .printerModels=${PRINTER_MODELS}></add-printer-modal>
    `);
    noHeads.shadowRoot.querySelector('.js-virtual').click();
    await noHeads.updateComplete;
    expect(noHeads.shadowRoot.querySelector('.js-create').disabled).to.equal(true);
  });

  it('resets the virtual-printer selection and view every time the modal re-opens', async () => {
    const el = await openVirtual();
    await choose(el, '.js-virtual-model', 'RBX10');
    el._virtualName = 'Leftover';
    el.open = false;
    await el.updateComplete;

    el.open = true;
    await el.updateComplete;

    expect(el._virtualModel).to.equal('RBX01');
    expect(el._virtualHead).to.equal('RBX01-SM');
    expect(el._virtualName).to.equal('');
    expect(el._virtualOpen).to.equal(false);
  });

});
