/**
 * Virtual-printer head / material selection tests (Rule TE-1): the picker modal itself, the option
 * builders, and the head / materials sections' virtual branch (change instead of eject).
 *
 * Run: cd ui && npm test
 */

import { html, fixture, expect, oneEvent, aTimeout } from '@open-wc/testing';
import '../src/components/library-picker-modal.js';
import '../src/components/printer-head-section.js';
import '../src/components/printer-materials-section.js';
import { headPickerOptions, materialPickerOptions, materialTypes } from '../src/components/printer-hardware.js';

const HEADS = [
  { id: 'RBX01-SM', name: 'Single Material Head', type: 'SINGLE_MATERIAL_HEAD', hardened: false, nozzleDiametersMm: [0.3, 0.8], heaterCount: 1 },
  { id: 'RBX01-DM', name: 'Dual Material Head', type: 'DUAL_MATERIAL_HEAD', hardened: false, nozzleDiametersMm: [0.4, 0.8], heaterCount: 2 },
  { id: 'RBXDV-S1', name: 'Single Lite Head', type: 'SINGLE_MATERIAL_HEAD', hardened: true, nozzleDiametersMm: [0.4], heaterCount: 1 },
];
const MATERIALS = [
  { id: 'RBX-PLA-NT001', name: 'Natural PLA', materialName: 'PLA', category: 'Generic', displayColourHex: 'F1EFE8', filled: false },
  { id: 'RBX-PTG-BK001', name: 'Black PETG', materialName: 'PETG', category: 'Generic', displayColourHex: '1A1A1A', filled: false },
  { id: 'RBX-PTG-CFBK1', name: 'Carbon Fibre PETG', materialName: 'PETG', category: 'User', displayColourHex: '2C2C2A', filled: true },
];

const VIRTUAL = (over) => ({
  identity: 'VP1', name: 'Bench', model: 'Robox', connectionType: 'VIRTUAL', status: 'idle',
  compatibleHeads: ['RBX01-SM', 'RBX01-DM'],
  head: { present: true, typeCode: 'RBX01-SM', name: 'Single Material Head', heaterCount: 1, compatible: true },
  reels: [
    { reel: 0, present: true, loaded: true, name: 'Atomic Grey', materialId: 'RBX-PLA-NT001', materialName: 'PLA', colourHex: '888780', remainingPct: 100 },
    { reel: 1, present: false, loaded: false, name: '', materialName: null, colourHex: '' },
  ],
  ...over,
});

/** Answers each bridge command from `replies` (a value, or an Error to reject) and records calls. */
function installMock(replies, calls = []) {
  window.javaCall = ({ request, onSuccess, onFailure }) => {
    const msg = JSON.parse(request);
    calls.push(msg);
    const reply = replies[msg.command] ?? {};
    if (reply instanceof Error) onFailure(400, reply.message);
    else onSuccess(JSON.stringify(reply));
  };
  return calls;
}
const flush = () => aTimeout(10);

describe('option builders', () => {

  it('headPickerOptions offers only the printer\'s compatible heads, flagging hardened ones', () => {
    const options = headPickerOptions(HEADS, { compatibleHeads: ['RBX01-DM', 'RBXDV-S1'] });

    expect(options.map((o) => o.value)).to.deep.equal(['RBX01-DM', 'RBXDV-S1']);
    expect(options[0].pill).to.equal(undefined);
    expect(options[1].pill).to.equal('Hardened');
    expect(options[1].sub).to.equal('RBXDV-S1 · Single material · 0.4 mm');
  });

  it('materialPickerOptions blocks a filled material on a soft head while the rule is on', () => {
    const soft = materialPickerOptions(MATERIALS, HEADS[0], true);
    expect(soft.map((o) => o.disabledReason)).to.deep.equal([
      '', '', 'Needs a hardened head — RBX01-SM is not',
    ]);
  });

  it('materialPickerOptions allows a filled material on a hardened head, or with the rule off', () => {
    expect(materialPickerOptions(MATERIALS, HEADS[2], true).every((o) => !o.disabledReason)).to.equal(true);
    expect(materialPickerOptions(MATERIALS, HEADS[0], false).every((o) => !o.disabledReason)).to.equal(true);
  });

  it('materialTypes lists each material type once, in first-seen order', () => {
    expect(materialTypes(MATERIALS)).to.deep.equal(['PLA', 'PETG']);
  });
});

describe('library-picker-modal', () => {
  const OPTIONS = [
    { value: 'a', title: 'Alpha', sub: 'first', group: 'X' },
    { value: 'b', title: 'Beta', sub: 'second', group: 'Y' },
    { value: 'c', title: 'Gamma', sub: 'third', group: 'Y', disabledReason: 'Needs a hardened head — A is not' },
  ];
  const rows = (el) => [...el.shadowRoot.querySelectorAll('.option')];
  const primary = (el) => el.shadowRoot.querySelector('.footer rbx-button[variant="primary"]');
  const modal = () => fixture(html`
    <library-picker-modal open heading="Change thing" confirmLabel="Use it" .options=${OPTIONS} current="a"></library-picker-modal>
  `);

  it('renders nothing while closed', async () => {
    const el = await fixture(html`<library-picker-modal .options=${OPTIONS}></library-picker-modal>`);
    expect(el.shadowRoot.querySelector('.dialog')).to.equal(null);
  });

  it('pre-selects the current option and keeps the primary button disabled until another is chosen', async () => {
    const el = await modal();
    expect(rows(el)[0].getAttribute('aria-pressed')).to.equal('true');
    expect(primary(el).disabled).to.equal(true);

    rows(el)[1].click();
    await el.updateComplete;
    expect(primary(el).disabled).to.equal(false);
  });

  it('fires pick with the chosen value', async () => {
    const el = await modal();
    rows(el)[1].click();
    await el.updateComplete;

    setTimeout(() => primary(el).shadowRoot.querySelector('button').click());
    const e = await oneEvent(el, 'pick');
    expect(e.detail.value).to.equal('b');
  });

  it('shows a disabled option\'s reason instead of its subtitle and cannot select it', async () => {
    const el = await modal();
    const gamma = rows(el)[2];

    expect(gamma.disabled).to.equal(true);
    expect(gamma.textContent).to.contain('Needs a hardened head — A is not');
    expect(gamma.textContent).to.not.contain('third');
  });

  it('filters rows by tab', async () => {
    const el = await fixture(html`
      <library-picker-modal open .options=${OPTIONS} .filters=${['X', 'Y']}></library-picker-modal>
    `);
    expect(rows(el)).to.have.length(3);

    el.shadowRoot.querySelector('rbx-segmented-control')
      .dispatchEvent(new CustomEvent('sc-change', { detail: { value: 'Y' } }));
    await el.updateComplete;
    expect(rows(el).map((r) => r.querySelector('.option-title').textContent)).to.deep.equal(['Beta', 'Gamma']);
  });

  it('fires cancel on Escape and on a scrim click, and shows errorMessage', async () => {
    const el = await modal();
    el.errorMessage = 'Boom';
    await el.updateComplete;
    expect(el.shadowRoot.querySelector('.error').textContent).to.equal('Boom');

    setTimeout(() => window.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' })));
    await oneEvent(el, 'cancel');
    setTimeout(() => el.shadowRoot.querySelector('.scrim').click());
    await oneEvent(el, 'cancel');
  });
});

describe('printer-head-section — virtual printer', () => {
  afterEach(() => { delete window.javaCall; });

  it('shows a swap button instead of eject', async () => {
    const el = await fixture(html`<printer-head-section .printer=${VIRTUAL()}></printer-head-section>`);
    const card = el.shadowRoot.querySelector('head-card');

    expect(card.swappable).to.equal(true);
    expect(card.ejectable).to.equal(false);
    expect(card.shadowRoot.querySelector('swap-button')).to.not.equal(null);
    expect(card.shadowRoot.querySelector('eject-button')).to.equal(null);
  });

  it('uses the single-nozzle glyph for a one-nozzle head and the double otherwise', async () => {
    const icon = async (head) => {
      const el = await fixture(html`<printer-head-section .printer=${VIRTUAL({ head })}></printer-head-section>`);
      return el.shadowRoot.querySelector('head-card').icon;
    };
    const base = { present: true, typeCode: 'X', name: 'X', compatible: true };

    expect(await icon({ ...base, nozzleCount: 1 })).to.equal('printHeadSingle');
    expect(await icon({ ...base, nozzleCount: 2 })).to.equal('printHead');
    expect(await icon({ ...base, nozzleCount: null })).to.equal('printHead');
  });

  it('opens the picker over the compatible heads only, then sets the chosen head', async () => {
    const calls = installMock({ getPrintHeads: HEADS, setVirtualHead: {} });
    const el = await fixture(html`<printer-head-section .printer=${VIRTUAL()}></printer-head-section>`);

    el.shadowRoot.querySelector('head-card').shadowRoot.querySelector('swap-button')
      .shadowRoot.querySelector('button').click();
    await flush();
    await el.updateComplete;

    const picker = el.shadowRoot.querySelector('library-picker-modal');
    expect(picker.open).to.equal(true);
    expect(picker.options.map((o) => o.value)).to.deep.equal(['RBX01-SM', 'RBX01-DM']);
    expect(picker.current).to.equal('RBX01-SM');

    picker.dispatchEvent(new CustomEvent('pick', { detail: { value: 'RBX01-DM' } }));
    await flush();
    await el.updateComplete;

    expect(calls.map((c) => c.command)).to.deep.equal(['getPrintHeads', 'setVirtualHead']);
    expect(calls[1].head).to.equal('RBX01-DM');
    expect(picker.open).to.equal(false);
  });

  it('keeps the picker open and shows the error when the change is refused', async () => {
    installMock({ getPrintHeads: HEADS, setVirtualHead: new Error('Dual is not compatible with Robox') });
    const el = await fixture(html`<printer-head-section .printer=${VIRTUAL()}></printer-head-section>`);
    el.shadowRoot.querySelector('head-card').shadowRoot.querySelector('swap-button')
      .shadowRoot.querySelector('button').click();
    await flush();

    const picker = el.shadowRoot.querySelector('library-picker-modal');
    picker.dispatchEvent(new CustomEvent('pick', { detail: { value: 'RBX01-DM' } }));
    await flush();
    await el.updateComplete;

    expect(picker.open).to.equal(true);
    expect(picker.errorMessage).to.equal('Dual is not compatible with Robox');
  });

  it('makes the empty bay a clickable "choose" target', async () => {
    installMock({ getPrintHeads: HEADS });
    const el = await fixture(html`
      <printer-head-section .printer=${VIRTUAL({ head: { present: false, typeCode: '', name: null } })}></printer-head-section>
    `);
    const empty = el.shadowRoot.querySelector('slot-empty-card');
    expect(empty.clickable).to.equal(true);
    expect(empty.hint).to.equal('Choose a head from the library to slice');

    empty.click();
    await flush();
    await el.updateComplete;
    expect(el.shadowRoot.querySelector('library-picker-modal').open).to.equal(true);
  });

  it('the empty head bay carries its own swap button, which opens the picker', async () => {
    installMock({ getPrintHeads: HEADS });
    const el = await fixture(html`
      <printer-head-section .printer=${VIRTUAL({ head: { present: false, typeCode: '', name: null } })}></printer-head-section>
    `);
    const empty = el.shadowRoot.querySelector('slot-empty-card');
    expect(empty.swappable).to.equal(true);

    empty.shadowRoot.querySelector('swap-button').shadowRoot.querySelector('button').click();
    await flush();
    await el.updateComplete;

    expect(el.shadowRoot.querySelector('library-picker-modal').open).to.equal(true);
  });

  it('leaves a real printer\'s eject untouched', async () => {
    const el = await fixture(html`
      <printer-head-section .printer=${VIRTUAL({ connectionType: 'USB' })}></printer-head-section>
    `);
    expect(el.shadowRoot.querySelector('head-card').ejectable).to.equal(true);
    expect(el.shadowRoot.querySelector('library-picker-modal')).to.equal(null);
  });
});

describe('printer-materials-section — virtual printer', () => {
  afterEach(() => { delete window.javaCall; });

  const replies = (over) => ({
    getMaterials: MATERIALS, getPrintHeads: HEADS,
    getPrintingPreferences: { enforceHardenedHeadForFilled: true }, setVirtualReel: {}, ...over,
  });
  const swap = (el) => el.shadowRoot.querySelector('reel-card').shadowRoot
    .querySelector('swap-button').shadowRoot.querySelector('button');

  it('shows a swap button on a filled reel (no eject, no remaining bar) and a clickable empty bay', async () => {
    const el = await fixture(html`
      <printer-materials-section .printer=${VIRTUAL({ model: 'RoboxPRO' })}></printer-materials-section>
    `);
    const reel = el.shadowRoot.querySelector('reel-card');

    expect(reel.swappable).to.equal(true);
    expect(reel.ejectable).to.equal(false);
    expect(reel.remainingPct).to.equal(undefined);
    expect(reel.material).to.equal('PLA · Reel 1');
    expect(el.shadowRoot.querySelector('slot-empty-card').clickable).to.equal(true);
  });

  it('opens the picker for the reel, disabling filled materials on a soft head, and sets the pick', async () => {
    const calls = installMock(replies());
    const el = await fixture(html`<printer-materials-section .printer=${VIRTUAL()}></printer-materials-section>`);

    swap(el).click();
    await flush();
    await el.updateComplete;

    const picker = el.shadowRoot.querySelector('library-picker-modal');
    expect(picker.open).to.equal(true);
    expect(picker.heading).to.equal('Change material · Reel 1');
    expect(picker.current).to.equal('RBX-PLA-NT001');
    expect(picker.filters).to.deep.equal(['PLA', 'PETG']);
    expect(picker.options.find((o) => o.value === 'RBX-PTG-CFBK1').disabledReason).to.contain('hardened head');

    picker.dispatchEvent(new CustomEvent('pick', { detail: { value: 'RBX-PTG-BK001' } }));
    await flush();
    await el.updateComplete;

    const write = calls.find((c) => c.command === 'setVirtualReel');
    expect(write.reel).to.equal(0);
    expect(write.material).to.equal('RBX-PTG-BK001');
    expect(picker.open).to.equal(false);
  });

  it('does not block a filled material when the preference is off', async () => {
    installMock(replies({ getPrintingPreferences: { enforceHardenedHeadForFilled: false } }));
    const el = await fixture(html`<printer-materials-section .printer=${VIRTUAL()}></printer-materials-section>`);
    swap(el).click();
    await flush();
    await el.updateComplete;

    const picker = el.shadowRoot.querySelector('library-picker-modal');
    expect(picker.options.every((o) => !o.disabledReason)).to.equal(true);
  });

  it('picks for the empty reel 2 slot', async () => {
    const calls = installMock(replies());
    const el = await fixture(html`
      <printer-materials-section .printer=${VIRTUAL({ model: 'RoboxPRO' })}></printer-materials-section>
    `);
    el.shadowRoot.querySelector('slot-empty-card').click();
    await flush();
    await el.updateComplete;

    const picker = el.shadowRoot.querySelector('library-picker-modal');
    expect(picker.heading).to.equal('Change material · Reel 2');
    picker.dispatchEvent(new CustomEvent('pick', { detail: { value: 'RBX-PLA-NT001' } }));
    await flush();

    expect(calls.find((c) => c.command === 'setVirtualReel')).to.include({ reel: 1, material: 'RBX-PLA-NT001' });
  });

  it('the empty reel bay carries its own swap button, which opens the same picker once', async () => {
    installMock(replies());
    const el = await fixture(html`
      <printer-materials-section .printer=${VIRTUAL({ model: 'RoboxPRO' })}></printer-materials-section>
    `);
    const empty = el.shadowRoot.querySelector('slot-empty-card');
    expect(empty.swappable).to.equal(true);

    empty.shadowRoot.querySelector('swap-button').shadowRoot.querySelector('button').click();
    await flush();
    await el.updateComplete;

    const picker = el.shadowRoot.querySelector('library-picker-modal');
    expect(picker.open).to.equal(true);
    expect(picker.heading).to.equal('Change material · Reel 2');
  });

  it('shows the refusal in the picker and keeps it open', async () => {
    installMock(replies({ setVirtualReel: new Error('Needs a hardened head — RBX01-SM is not') }));
    const el = await fixture(html`<printer-materials-section .printer=${VIRTUAL()}></printer-materials-section>`);
    swap(el).click();
    await flush();
    const picker = el.shadowRoot.querySelector('library-picker-modal');
    picker.dispatchEvent(new CustomEvent('pick', { detail: { value: 'RBX-PTG-BK001' } }));
    await flush();
    await el.updateComplete;

    expect(picker.open).to.equal(true);
    expect(picker.errorMessage).to.contain('hardened head');
  });
});
