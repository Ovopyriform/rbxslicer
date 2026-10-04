/**
 * Shared head / materials / temperatures section tests (Rule TE-1).
 *
 * These sections are the "standardised across all views" contract: the Monitor idle page and
 * Prepare render the very same elements from the same `PrinterSummary`, so the behaviour that
 * matters — empty bays, the single-heater "not used" reel, the fixed AUTO chamber — is pinned here
 * once instead of per view.
 *
 * Run: cd ui && npm test
 */

import { html, fixture, expect } from '@open-wc/testing';
import '../src/components/printer-head-section.js';
import '../src/components/printer-materials-section.js';
import '../src/components/printer-temperatures-section.js';

const DM_HEAD = { present: true, typeCode: 'RBX01-DM', name: 'Dual Material 0.3mm 0.8mm', heaterCount: 2, compatible: true };
const SM_HEAD = { present: true, typeCode: 'RBX01-SM', name: 'Single Material 0.3mm', heaterCount: 1, compatible: true };
const NO_HEAD = { present: false, typeCode: '', name: null, heaterCount: null, compatible: false };
const REEL = (reel, name = 'Atomic Grey') => ({ reel, present: true, name, materialName: 'PLA', colourHex: '888780' });
const GONE = (reel) => ({ reel, present: false, name: '', materialName: null, colourHex: '' });

const printer = (over) => ({ identity: '0001', model: 'Robox', status: 'idle', reels: [REEL(0), GONE(1)], head: DM_HEAD, ...over });

describe('printer-head-section', () => {

  it('shows a head card with the head name, mono model and a disabled eject', async () => {
    const el = await fixture(html`<printer-head-section .printer=${printer()}></printer-head-section>`);
    const card = el.shadowRoot.querySelector('head-card');

    expect(card.name).to.equal('Dual Material 0.3mm 0.8mm');
    expect(card.model).to.equal('RBX01-DM');
    expect(card.ejectable).to.equal(true);
    expect(card.shadowRoot.querySelector('eject-button').shadowRoot.querySelector('button').disabled).to.equal(true);
  });

  it('shows the dashed empty bay when no head is attached', async () => {
    const el = await fixture(html`<printer-head-section .printer=${printer({ head: NO_HEAD })}></printer-head-section>`);

    expect(el.shadowRoot.querySelector('head-card')).to.equal(null);
    expect(el.shadowRoot.querySelector('slot-empty-card').heading).to.equal('No head loaded');
  });

  it('flags a head that is not compatible with the printer', async () => {
    const el = await fixture(html`<printer-head-section .printer=${printer({ head: { ...DM_HEAD, compatible: false } })}></printer-head-section>`);
    expect(el.shadowRoot.querySelector('head-card').detail).to.equal('Not compatible with this printer');
  });

  it('shows the fan line only when the caller knows the fan state', async () => {
    const el = await fixture(html`<printer-head-section .printer=${printer()}></printer-head-section>`);
    expect(el.shadowRoot.querySelector('[slot="detail"]')).to.equal(null);

    el.fanOn = false;
    await el.updateComplete;
    expect(el.shadowRoot.querySelector('[slot="detail"]').textContent).to.include('Fan Off');
  });

  it('renders nothing without a printer', async () => {
    const el = await fixture(html`<printer-head-section></printer-head-section>`);
    expect(el.shadowRoot.querySelector('side-panel-section')).to.equal(null);
  });

});

describe('printer-materials-section', () => {

  const cards = (el) => [...el.shadowRoot.querySelectorAll('reel-card, slot-empty-card')];

  it('feeds the reel card its remaining percentage, and leaves the bar off without one', async () => {
    const withPct = await fixture(html`<printer-materials-section .printer=${printer({ reels: [{ ...REEL(0), remainingPct: 42 }, GONE(1)] })}></printer-materials-section>`);
    expect(cards(withPct)[0].remainingPct).to.equal(42);

    const without = await fixture(html`<printer-materials-section .printer=${printer({ reels: [{ ...REEL(0), remainingPct: null }, GONE(1)] })}></printer-materials-section>`);
    expect(cards(without)[0].remainingPct).to.equal(undefined);
  });

  it('shows one bay on a single-reel Robox, filled from the reel EEPROM', async () => {
    const el = await fixture(html`<printer-materials-section .printer=${printer()}></printer-materials-section>`);
    const [only, ...rest] = cards(el);

    expect(rest).to.have.length(0);
    expect(only.localName).to.equal('reel-card');
    expect(only.name).to.equal('Atomic Grey');
    expect(only.material).to.equal('PLA');
    expect(only.color).to.equal('#888780');
  });

  it('shows two bays on a RoboxDual, the empty one as a dashed card', async () => {
    const el = await fixture(html`<printer-materials-section .printer=${printer({ model: 'RoboxDual' })}></printer-materials-section>`);
    const [first, second] = cards(el);

    expect(first.localName).to.equal('reel-card');
    expect(second.localName).to.equal('slot-empty-card');
    expect(second.heading).to.equal('Reel 2 · Empty');
  });

  it('shows two bays on a plain Robox when a second reel is present anyway', async () => {
    const el = await fixture(html`<printer-materials-section .printer=${printer({ reels: [REEL(0), REEL(1, 'Cosmic Purple')] })}></printer-materials-section>`);
    expect(cards(el)).to.have.length(2);
  });

  it('dims the second reel as "Not used" on a single-heater head', async () => {
    const el = await fixture(html`<printer-materials-section .printer=${printer({ head: SM_HEAD, reels: [REEL(0), REEL(1, 'Cosmic Purple')] })}></printer-materials-section>`);
    const [first, second] = cards(el);

    expect(first.dimmed).to.equal(false);
    expect(second.dimmed).to.equal(true);
    expect(second.status).to.equal('Not used');
    expect(second.title).to.include('one nozzle heater');
  });

  it('does not dim the second reel on a dual-heater head', async () => {
    const el = await fixture(html`<printer-materials-section .printer=${printer({ reels: [REEL(0), REEL(1)] })}></printer-materials-section>`);
    expect(cards(el)[1].dimmed).to.equal(false);
  });

  it('never invents a remaining-filament bar — the bridge carries no figure', async () => {
    const el = await fixture(html`<printer-materials-section .printer=${printer()}></printer-materials-section>`);
    const card = cards(el)[0];
    await card.updateComplete;
    expect(card.shadowRoot.querySelector('progress-bar')).to.equal(null);
  });

});

describe('printer-temperatures-section', () => {

  const LIVE = {
    identity: '0001',
    nozzle0: { current: 200, target: 215, mode: 'NORMAL' },
    nozzle1: { current: 24, target: 0, mode: 'OFF' },
    bed: { current: 60, target: 60, mode: 'NORMAL' },
    ambient: { current: 32, target: 0, fanOn: false },
  };
  const named = (el, n) => [...el.shadowRoot.querySelectorAll('temp-card')].find((c) => c.name === n);

  it('renders Nozzle 1, Nozzle 2, Bed and Chamber in that order', async () => {
    const el = await fixture(html`<printer-temperatures-section .printer=${printer()} .live=${LIVE}></printer-temperatures-section>`);
    expect([...el.shadowRoot.querySelectorAll('temp-card')].map((c) => c.name))
      .to.deep.equal(['Nozzle 1', 'Nozzle 2', 'Bed', 'Chamber']);
  });

  it('marks an OFF heater as off and a heating one as on', async () => {
    const el = await fixture(html`<printer-temperatures-section .printer=${printer()} .live=${LIVE}></printer-temperatures-section>`);
    expect(named(el, 'Nozzle 1').heaterOn).to.equal(true);
    expect(named(el, 'Nozzle 2').heaterOn).to.equal(false);
  });

  it('makes the chamber automatic, with no target of its own', async () => {
    const el = await fixture(html`<printer-temperatures-section .printer=${printer()} .live=${LIVE}></printer-temperatures-section>`);
    const chamber = named(el, 'Chamber');

    expect(chamber.toggleable).to.equal(false);
    expect(chamber.value).to.equal(32);
    await chamber.updateComplete;
    expect(chamber.shadowRoot.querySelector('text').textContent).to.equal('AUTO');
  });

  it('dims Nozzle 2 as not fitted on a single-heater head', async () => {
    const el = await fixture(html`<printer-temperatures-section .printer=${printer({ head: SM_HEAD })} .live=${LIVE}></printer-temperatures-section>`);
    const n2 = named(el, 'Nozzle 2');

    expect(n2.dimmed).to.equal(true);
    expect(n2.value).to.equal('—');
  });

  it('shows dashes for every reading before detail arrives', async () => {
    const el = await fixture(html`<printer-temperatures-section .printer=${printer()}></printer-temperatures-section>`);
    expect([...el.shadowRoot.querySelectorAll('temp-card')].every((c) => c.value === '—')).to.equal(true);
  });

});
