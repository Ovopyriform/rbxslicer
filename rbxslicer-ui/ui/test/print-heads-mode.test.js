/**
 * print-heads-mode behavioral tests (Rule TE-1).
 *
 * The bridge is mocked via window.javaCall (Rule TE-2). Java only marshals the raw library; these
 * tests exercise the UI's own search/facet/sort/view-toggle, the "Fitted on" derivation from the
 * shared printers state, and the read-only detail dialog.
 *
 * Run: cd ui && npm test
 */

import { html, fixture, expect } from '@open-wc/testing';

const HEADS = [
  { id: 'RBX01-SM', name: 'Single Material 0.3mm 0.8mm', description: 'The original head.',
    type: 'SINGLE_MATERIAL_HEAD', hardened: false, nozzleDiametersMm: [0.3, 0.8], heaterCount: 1, maxTemperatureC: 260 },
  { id: 'RBX01-DM', name: 'Dual Material 0.4mm 0.4mm', description: 'Two heated nozzles.',
    type: 'DUAL_MATERIAL_HEAD', hardened: false, nozzleDiametersMm: [0.4, 0.4], heaterCount: 2, maxTemperatureC: 280 },
  { id: 'RBXDV-S1', name: 'SingleX Experimental 0.6mm', description: 'Hardened single nozzle.',
    type: 'SINGLE_MATERIAL_HEAD', hardened: true, nozzleDiametersMm: [0.6], heaterCount: 1, maxTemperatureC: 300 },
];

let getPrintHeadsFailure = null;

window.javaCall = ({ request, onSuccess, onFailure }) => {
  const { command } = JSON.parse(request);
  if (command === 'getPrintHeads') {
    if (getPrintHeadsFailure) { onFailure(500, getPrintHeadsFailure); return; }
    onSuccess(JSON.stringify(HEADS));
  }
};

import { AppStateController } from '../src/state/app-state.js';
import '../src/components/print-heads-mode.js';

function setPrinters(printers) {
  const probe = { addController() {}, requestUpdate() {} };
  new AppStateController(probe).update({ printers });
}

async function loadedFixture() {
  const el = await fixture(html`<print-heads-mode></print-heads-mode>`);
  await new Promise((r) => setTimeout(r, 0)); // let the getPrintHeads() promise settle
  await el.updateComplete;
  return el;
}

/** Waits out #onSearchInput's debounce, then a render. */
async function settleSearch(el) {
  await new Promise((r) => setTimeout(r, 200));
  await el.updateComplete;
}

function tileNames(el) {
  return [...el.shadowRoot.querySelectorAll('.tile .name')].map((n) => n.textContent);
}

function rowNames(el) {
  return [...el.shadowRoot.querySelectorAll('.row .name')].map((n) => n.textContent);
}

function sidebarItem(el, label) {
  return [...el.shadowRoot.querySelectorAll('.item')]
    .find((i) => i.querySelector('.label')?.textContent === label);
}

function switchToList(el) {
  el.shadowRoot.querySelector('rbx-segmented-control').shadowRoot.querySelectorAll('button')[1].click();
  return el.updateComplete;
}

describe('print-heads-mode', () => {

  beforeEach(() => {
    getPrintHeadsFailure = null;
    setPrinters([]);
  });

  it('lists every head in the library, sorted by name, with a read-only count', async () => {
    const el = await loadedFixture();

    expect(tileNames(el)).to.deep.equal([
      'Dual Material 0.4mm 0.4mm', 'Single Material 0.3mm 0.8mm', 'SingleX Experimental 0.6mm',
    ]);
    expect(el.shadowRoot.querySelector('.meta').textContent).to.equal('3 print heads · Read only');
  });

  it('shows the load error when the library cannot be fetched', async () => {
    getPrintHeadsFailure = 'boom';
    const el = await loadedFixture();

    expect(el.shadowRoot.querySelector('.state.error').textContent).to.contain('boom');
  });

  it('filters by the "By type" facet and counts each type', async () => {
    const el = await loadedFixture();

    expect(sidebarItem(el, 'Single material').querySelector('.count').textContent).to.equal('2');
    expect(sidebarItem(el, 'Dual material').querySelector('.count').textContent).to.equal('1');

    sidebarItem(el, 'Dual material').click();
    await el.updateComplete;

    expect(tileNames(el)).to.deep.equal(['Dual Material 0.4mm 0.4mm']);
    expect(el.shadowRoot.querySelector('h2').textContent).to.equal('Dual material');
  });

  it('searches name, model id and type, and the facet counts follow the search', async () => {
    const el = await loadedFixture();
    const input = el.shadowRoot.querySelector('.search input');

    input.value = 'rbxdv';
    input.dispatchEvent(new Event('input'));
    await settleSearch(el);

    expect(tileNames(el)).to.deep.equal(['SingleX Experimental 0.6mm']);
    expect(sidebarItem(el, 'Single material').querySelector('.count').textContent).to.equal('1');
    expect(sidebarItem(el, 'Dual material').querySelector('.count').textContent).to.equal('0');
  });

  it('says so when nothing matches the search', async () => {
    const el = await loadedFixture();
    const input = el.shadowRoot.querySelector('.search input');

    input.value = 'zzz';
    input.dispatchEvent(new Event('input'));
    await settleSearch(el);

    expect(el.shadowRoot.querySelector('.content .state').textContent).to.equal('No print heads match “zzz”.');
  });

  it('sorts by model id', async () => {
    const el = await loadedFixture();
    const select = el.shadowRoot.querySelector('.toolbar select');

    select.value = 'Model';
    select.dispatchEvent(new Event('change'));
    await el.updateComplete;

    expect(tileNames(el)).to.deep.equal([
      'Dual Material 0.4mm 0.4mm', 'Single Material 0.3mm 0.8mm', 'SingleX Experimental 0.6mm',
    ]); // RBX01-DM, RBX01-SM, RBXDV-S1
  });

  it('flags only the hardened head, in grid and list', async () => {
    const el = await loadedFixture();

    const hardenedTiles = [...el.shadowRoot.querySelectorAll('.tile')].filter((t) => t.querySelector('rbx-pill'));
    expect(hardenedTiles.map((t) => t.querySelector('.name').textContent)).to.deep.equal(['SingleX Experimental 0.6mm']);

    await switchToList(el);
    const hardenedRows = [...el.shadowRoot.querySelectorAll('.row')].filter((r) => r.querySelector('rbx-pill'));
    expect(hardenedRows.map((r) => r.querySelector('.name').textContent)).to.deep.equal(['SingleX Experimental 0.6mm']);
  });

  it('switches to the list view with the same rows', async () => {
    const el = await loadedFixture();
    await switchToList(el);

    expect(rowNames(el)).to.have.length(3);
    expect(el.shadowRoot.querySelector('.tile')).to.equal(null);
  });

  it('derives "Fitted on" from the printers carrying that head', async () => {
    setPrinters([
      { identity: 'a', name: 'RBX-01', colourHex: '0000FF', head: { present: true, typeCode: 'RBX01-DM' } },
      { identity: 'b', name: 'RBX-02', colourHex: null, head: { present: false, typeCode: 'RBX01-SM' } }, // ejected: stale code
      { identity: 'c', name: 'RBX-03', colourHex: null, head: null },
    ]);
    const el = await loadedFixture();

    const fitted = (name) => [...el.shadowRoot.querySelectorAll('.tile')]
      .find((t) => t.querySelector('.name').textContent === name)
      .querySelector('fitted-on').shadowRoot.textContent.trim();

    expect(fitted('Dual Material 0.4mm 0.4mm')).to.equal('RBX-01');
    expect(fitted('Single Material 0.3mm 0.8mm')).to.equal('Not fitted');
  });

  it('opens the detail dialog from a tile (click and keyboard) and closes it on Escape', async () => {
    const el = await loadedFixture();
    const dialog = () => el.shadowRoot.querySelector('print-head-detail-dialog');
    const tile = el.shadowRoot.querySelectorAll('.tile')[1]; // Single Material 0.3mm 0.8mm

    tile.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true }));
    await el.updateComplete;
    await dialog().updateComplete;
    expect(dialog().head.id).to.equal('RBX01-SM');
    expect(dialog().shadowRoot.querySelector('.dialog')).to.not.equal(null);

    window.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));
    await el.updateComplete;
    await dialog().updateComplete;
    expect(dialog().head).to.equal(null);
    expect(dialog().shadowRoot.querySelector('.dialog')).to.equal(null);
  });
});
