/**
 * materials-mode behavioral tests (Rule TE-1).
 *
 * The bridge is mocked via window.javaCall (Rule TE-2) so these run without a
 * live Java backend. Java only marshals the raw material set; these tests
 * exercise the UI's own search and facet filtering over it.
 *
 * Run: cd ui && npm test
 */

import { html, fixture, expect } from '@open-wc/testing';

const MATERIALS = [
  { id: 'RBX-PLA-A50001', name: 'Atomic Grey', materialCode: 'PLA', materialName: 'PLA',
    brand: 'Robox', category: 'Generic', displayColourHex: '888780', nozzleTemperatureC: 215,
    origin: 'DEFAULT', mutable: false, deletable: false, resettable: false },
  { id: 'RBX-PTG-B10002', name: 'Clear Blue', materialCode: 'PTG', materialName: 'PETG',
    brand: 'Robox', category: 'Generic', displayColourHex: '185FA5', nozzleTemperatureC: 240,
    origin: 'OVERRIDDEN', mutable: true, deletable: true, resettable: true },
  { id: 'U0123456789ABCDE', name: 'My Custom PLA', materialCode: 'PLA', materialName: 'PLA',
    brand: 'Acme', category: 'User', displayColourHex: 'D85A30', nozzleTemperatureC: 210,
    origin: 'USER', mutable: true, deletable: true, resettable: false },
];

/**
 * Mutable scratch state for the write commands, reset to a fresh copy of {@link MATERIALS}
 * every time `getMaterials` is called — since every test starts with `loadedFixture()`, this
 * isolates each test's writes from every other test's, without a manual reset step.
 */
let materials = MATERIALS.map((m) => ({ ...m }));

window.javaCall = ({ request, onSuccess, onFailure }) => {
  const { command, id, patch } = JSON.parse(request);
  if (command === 'getMaterials') {
    materials = MATERIALS.map((m) => ({ ...m }));
    onSuccess(JSON.stringify(materials));
    return;
  }
  if (command === 'saveMaterial') {
    const index = materials.findIndex((m) => m.id === id);
    if (index === -1) { onFailure(404, `Unknown material: ${id}`); return; }
    materials[index] = { ...materials[index], ...patch };
    onSuccess(JSON.stringify(materials));
    return;
  }
  if (command === 'deleteMaterial') {
    const index = materials.findIndex((m) => m.id === id);
    if (index === -1) { onFailure(404, `Unknown material: ${id}`); return; }
    if (materials[index].origin === 'OVERRIDDEN') {
      const { original, ...rest } = materials[index];
      materials[index] = { ...rest, origin: 'DEFAULT', mutable: false, deletable: false, resettable: false };
    } else {
      materials.splice(index, 1);
    }
    onSuccess(JSON.stringify(materials));
  }
};

import '../src/components/materials-mode.js';

async function loadedFixture() {
  const el = await fixture(html`<materials-mode></materials-mode>`);
  await new Promise((r) => setTimeout(r, 0)); // let the getMaterials() promise settle
  await el.updateComplete;
  return el;
}

function rowNames(el) {
  return [...el.shadowRoot.querySelectorAll('tbody tr .name')].map((n) => n.textContent);
}

describe('materials-mode', () => {

  it('lists every material returned by the bridge', async () => {
    const el = await loadedFixture();
    expect(rowNames(el)).to.have.members(['Atomic Grey', 'Clear Blue', 'My Custom PLA']);
  });

  it('search narrows rows by name, id, brand and category', async () => {
    const el = await loadedFixture();
    const input = el.shadowRoot.querySelector('.search input');

    input.value = 'acme';
    input.dispatchEvent(new Event('input'));
    await el.updateComplete;

    expect(rowNames(el)).to.deep.equal(['My Custom PLA']);
  });

  it('a "by type" facet click shows only materials of that type', async () => {
    const el = await loadedFixture();
    const plaItem = [...el.shadowRoot.querySelectorAll('.item')]
      .find((i) => i.querySelector('.label')?.textContent === 'PLA');

    plaItem.click();
    await el.updateComplete;

    expect(rowNames(el)).to.have.members(['Atomic Grey', 'My Custom PLA']);
  });

  it('a "by definition" facet click shows only materials with that origin', async () => {
    const el = await loadedFixture();
    const userItem = [...el.shadowRoot.querySelectorAll('.item')]
      .find((i) => i.querySelector('.label')?.textContent === 'User');

    userItem.click();
    await el.updateComplete;

    expect(rowNames(el)).to.deep.equal(['My Custom PLA']);
  });

  it('search and facet combine (AND, not OR)', async () => {
    const el = await loadedFixture();
    const input = el.shadowRoot.querySelector('.search input');
    input.value = 'pla';
    input.dispatchEvent(new Event('input'));
    await el.updateComplete;

    const userItem = [...el.shadowRoot.querySelectorAll('.item')]
      .find((i) => i.querySelector('.label')?.textContent === 'User');
    userItem.click();
    await el.updateComplete;

    expect(rowNames(el)).to.deep.equal(['My Custom PLA']);
  });

  it('"All materials" clears an active facet', async () => {
    const el = await loadedFixture();
    const userItem = [...el.shadowRoot.querySelectorAll('.item')]
      .find((i) => i.querySelector('.label')?.textContent === 'User');
    userItem.click();
    await el.updateComplete;

    const allItem = [...el.shadowRoot.querySelectorAll('.item')]
      .find((i) => i.querySelector('.label')?.textContent === 'All materials');
    allItem.click();
    await el.updateComplete;

    expect(rowNames(el)).to.have.length(3);
  });

  it('clicking a row opens the detail dialog for that material', async () => {
    const el = await loadedFixture();
    const dialog = () => el.shadowRoot.querySelector('material-detail-dialog');
    expect(dialog().material).to.equal(null);

    const rowEl = [...el.shadowRoot.querySelectorAll('tbody tr')]
      .find((r) => r.querySelector('.name').textContent === 'Clear Blue');
    rowEl.click();
    await el.updateComplete;

    expect(dialog().material.id).to.equal('RBX-PTG-B10002');
  });

  it('closing the detail dialog clears the selection', async () => {
    const el = await loadedFixture();
    const dialog = () => el.shadowRoot.querySelector('material-detail-dialog');

    el.shadowRoot.querySelector('tbody tr').click();
    await el.updateComplete;
    expect(dialog().material).to.not.equal(null);

    dialog().dispatchEvent(new CustomEvent('close', { bubbles: true, composed: true }));
    await el.updateComplete;
    expect(dialog().material).to.equal(null);
  });

  it('shows an empty state when nothing matches', async () => {
    const el = await loadedFixture();
    const input = el.shadowRoot.querySelector('.search input');
    input.value = 'no such material anywhere';
    input.dispatchEvent(new Event('input'));
    await el.updateComplete;

    expect(rowNames(el)).to.have.length(0);
    expect(el.shadowRoot.querySelector('.table-wrap .state').textContent).to.contain('No materials match');
  });

  // ── Writes ────────────────────────────────────────────────────────────────

  function openRow(el, name) {
    const row = [...el.shadowRoot.querySelectorAll('tbody tr')]
      .find((r) => r.querySelector('.name').textContent === name);
    row.click();
  }

  async function settle(el) {
    await new Promise((r) => setTimeout(r, 0)); // let the write's promise settle
    await el.updateComplete;
  }

  it('a material-save from the dialog refreshes the list and re-points the dialog at the new value', async () => {
    const el = await loadedFixture();
    const dialog = () => el.shadowRoot.querySelector('material-detail-dialog');
    openRow(el, 'Atomic Grey');
    await el.updateComplete;

    dialog().dispatchEvent(new CustomEvent('material-save', {
      detail: { id: 'RBX-PLA-A50001', patch: { name: 'Renamed Grey' } },
      bubbles: true,
      composed: true,
    }));
    await settle(el);

    expect(rowNames(el)).to.include('Renamed Grey');
    expect(dialog().material.name).to.equal('Renamed Grey');
  });

  it('a material-delete with mode "reset" demotes the row and keeps the dialog open', async () => {
    const el = await loadedFixture();
    const dialog = () => el.shadowRoot.querySelector('material-detail-dialog');
    openRow(el, 'Clear Blue');
    await el.updateComplete;

    dialog().dispatchEvent(new CustomEvent('material-delete', {
      detail: { id: 'RBX-PTG-B10002', mode: 'reset' },
      bubbles: true,
      composed: true,
    }));
    await settle(el);

    expect(dialog().material).to.not.equal(null);
    expect(dialog().material.origin).to.equal('DEFAULT');
  });

  it('a material-delete with mode "delete" removes the row and closes the dialog', async () => {
    const el = await loadedFixture();
    const dialog = () => el.shadowRoot.querySelector('material-detail-dialog');
    openRow(el, 'My Custom PLA');
    await el.updateComplete;

    dialog().dispatchEvent(new CustomEvent('material-delete', {
      detail: { id: 'U0123456789ABCDE', mode: 'delete' },
      bubbles: true,
      composed: true,
    }));
    await settle(el);

    expect(dialog().material).to.equal(null);
    expect(rowNames(el)).to.not.include('My Custom PLA');
  });

  it('a rejected write surfaces the error inline and leaves the list unchanged', async () => {
    const el = await loadedFixture();
    const dialog = () => el.shadowRoot.querySelector('material-detail-dialog');
    const before = rowNames(el);
    openRow(el, 'Atomic Grey');
    await el.updateComplete;

    dialog().dispatchEvent(new CustomEvent('material-save', {
      detail: { id: 'NOPE-DOES-NOT-EXIST', patch: { name: 'x' } },
      bubbles: true,
      composed: true,
    }));
    await settle(el);

    expect(dialog().errorMessage).to.equal('Unknown material: NOPE-DOES-NOT-EXIST');
    expect(rowNames(el)).to.deep.equal(before);
  });

});
