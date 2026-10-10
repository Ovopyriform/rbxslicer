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

import { html, fixture, expect, aTimeout } from '@open-wc/testing';
import '../src/components/printer-head-section.js';
import '../src/components/printer-materials-section.js';
import '../src/components/printer-temperatures-section.js';

const DM_HEAD = { present: true, typeCode: 'RBX01-DM', name: 'Dual Material 0.3mm 0.8mm', heaterCount: 2, maxTemperatures: [280, 280], compatible: true };
const SM_HEAD = { present: true, typeCode: 'RBX01-SM', name: 'Single Material 0.3mm', heaterCount: 1, maxTemperatures: [260], compatible: true };
const NO_HEAD = { present: false, typeCode: '', name: null, heaterCount: null, maxTemperatures: null, compatible: false };
const REEL = (reel, name = 'Atomic Grey') => ({ reel, present: true, loaded: true, name, materialName: 'PLA', colourHex: '888780' });
const GONE = (reel) => ({ reel, present: false, loaded: false, name: '', materialName: null, colourHex: '' });

const ejectBtn = (card) => card.shadowRoot.querySelector('eject-button').shadowRoot.querySelector('button');
const reelEject = (card) => card.shadowRoot.querySelector('eject-button').shadowRoot.querySelector('button');
const dialogOf = (el) => el.shadowRoot.querySelector('eject-confirm');
const dialogText = (el) => dialogOf(el).textContent.replace(/\s+/g, ' ').trim();
const clickIn = (host, sel) => host.shadowRoot.querySelector(sel).shadowRoot.querySelector('button').click();

/** Records every bridge call; `fail` makes each one reject with a 409 message instead of resolving. */
function installMock(fail) {
  const calls = [];
  window.javaCall = ({ request, onSuccess, onFailure }) => {
    const msg = JSON.parse(request);
    calls.push(msg);
    if (fail) onFailure(409, fail);
    else onSuccess('{}');
  };
  return calls;
}

const printer = (over) => ({ identity: '0001', model: 'Robox', status: 'idle', reels: [REEL(0), GONE(1)], head: DM_HEAD, ...over });

describe('printer-head-section', () => {

  it('shows a head card with the head name, mono model and an eject', async () => {
    const el = await fixture(html`<printer-head-section .printer=${printer()}></printer-head-section>`);
    const card = el.shadowRoot.querySelector('head-card');

    expect(card.name).to.equal('Dual Material 0.3mm 0.8mm');
    expect(card.model).to.equal('RBX01-DM');
    expect(card.ejectable).to.equal(true);
    expect(ejectBtn(card).disabled).to.equal(false);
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

  describe('eject', () => {
    let calls;
    beforeEach(() => { calls = installMock(); });
    afterEach(() => { delete window.javaCall; });

    const open = async (over) => {
      const el = await fixture(html`<printer-head-section .printer=${printer(over)}></printer-head-section>`);
      ejectBtn(el.shadowRoot.querySelector('head-card')).click();
      await el.updateComplete;
      return el;
    };

    it('asks before ejecting, naming the head and the printer, and sends nothing yet', async () => {
      const el = await open({ name: 'Bench Robox' });

      expect(dialogOf(el).open).to.equal(true);
      expect(dialogOf(el).heading).to.equal('Eject print head?');
      expect(dialogText(el)).to.contain('Remove Dual Material 0.3mm 0.8mm from Bench Robox.');
      expect(dialogText(el)).to.contain("can't print until a head is fitted");
      expect(calls).to.have.length(0);
    });

    it('Cancel closes the confirm and sends nothing', async () => {
      const el = await open();
      clickIn(dialogOf(el), '.js-cancel');
      await el.updateComplete;

      expect(dialogOf(el).open).to.equal(false);
      expect(calls).to.have.length(0);
    });

    it('Eject sends removeHead, then closes the confirm', async () => {
      const el = await open();
      clickIn(dialogOf(el), '.js-eject');
      await aTimeout(0);
      await el.updateComplete;

      expect(calls.map((c) => c.command)).to.deep.equal(['removeHead']);
      expect(dialogOf(el).open).to.equal(false);
    });

    it('is disabled, with the reason as its title, unless the printer is idle', async () => {
      for (const [status, reason] of [['printing', 'Printer is busy'], ['busy', 'Printer is busy'], ['offline', 'Printer is not connected']]) {
        const el = await fixture(html`<printer-head-section .printer=${printer({ status })}></printer-head-section>`);
        const btn = ejectBtn(el.shadowRoot.querySelector('head-card'));
        expect(btn.disabled, status).to.equal(true);
        expect(btn.title, status).to.equal(reason);

        btn.click();
        await el.updateComplete;
        expect(dialogOf(el).open, status).to.equal(false);
      }
    });

    it('a refused eject closes the confirm and shows why under the card', async () => {
      installMock('Printer is not idle');
      const el = await open();
      clickIn(dialogOf(el), '.js-eject');
      await aTimeout(0);
      await el.updateComplete;

      expect(dialogOf(el).open).to.equal(false);
      expect(el.shadowRoot.querySelector('[role="alert"]').textContent).to.equal('Printer is not idle');
    });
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

  it('dims a reel whose filament is not loaded, marks it "Not loaded", and disables its eject', async () => {
    const el = await fixture(html`<printer-materials-section .printer=${printer({ reels: [{ ...REEL(0), loaded: false }, GONE(1)] })}></printer-materials-section>`);
    const card = cards(el)[0];

    expect(card.dimmed).to.equal(true);
    expect(card.status).to.equal('Not loaded');
    expect(reelEject(card).disabled).to.equal(true);
    expect(reelEject(card).title).to.equal('Filament not loaded');
  });

  describe('eject', () => {
    let calls;
    beforeEach(() => { calls = installMock(); });
    afterEach(() => { delete window.javaCall; });

    const twoReels = (over) => printer({ name: 'Bench Robox', reels: [REEL(0), REEL(1, 'Cosmic Purple')], ...over });
    const open = async (slot, over) => {
      const el = await fixture(html`<printer-materials-section .printer=${twoReels(over)}></printer-materials-section>`);
      reelEject(cards(el)[slot]).click();
      await el.updateComplete;
      return el;
    };

    it('asks before ejecting, naming the reel, its 1-based number and the printer, and sends nothing yet', async () => {
      const el = await open(1);

      expect(dialogOf(el).open).to.equal(true);
      expect(dialogOf(el).heading).to.equal('Eject material?');
      expect(dialogText(el)).to.contain('Unload Cosmic Purple from reel 2 on Bench Robox. Filament will be retracted.');
      expect(calls).to.have.length(0);
    });

    it('does not also open the material dialog (the eject click is not the card click)', async () => {
      // a reel with a library id: clicking its card would fetch the materials list to open the dialog
      const el = await open(0, { reels: [{ ...REEL(0), materialId: 'RBX-PLA-GR001' }, GONE(1)] });

      expect(calls.map((c) => c.command)).to.not.include('getMaterials');
    });

    it('Cancel closes the confirm and sends nothing', async () => {
      const el = await open(0);
      clickIn(dialogOf(el), '.js-cancel');
      await el.updateComplete;

      expect(dialogOf(el).open).to.equal(false);
      expect(calls).to.have.length(0);
    });

    it('Eject sends ejectFilament for the reel that was clicked, not another', async () => {
      const el = await open(1);
      clickIn(dialogOf(el), '.js-eject');
      await aTimeout(0);
      await el.updateComplete;

      expect(calls).to.deep.equal([{ command: 'ejectFilament', reel: 1 }]);
      expect(dialogOf(el).open).to.equal(false);
    });

    it('is disabled, with the reason as its title, unless the printer is idle', async () => {
      for (const [status, reason] of [['printing', 'Printer is busy'], ['offline', 'Printer is not connected']]) {
        const el = await fixture(html`<printer-materials-section .printer=${twoReels({ status })}></printer-materials-section>`);
        const btn = reelEject(cards(el)[0]);
        expect(btn.disabled, status).to.equal(true);
        expect(btn.title, status).to.equal(reason);
      }
    });

    it('only the loaded reel can be ejected when the other has no filament', async () => {
      const el = await fixture(html`<printer-materials-section .printer=${twoReels({ reels: [REEL(0), { ...REEL(1), loaded: false }] })}></printer-materials-section>`);
      const [first, second] = cards(el);

      expect(reelEject(first).disabled).to.equal(false);
      expect(reelEject(second).disabled).to.equal(true);
    });

    it('a refused eject closes the confirm and shows why under the reels', async () => {
      installMock('No filament loaded on extruder 0');
      const el = await open(0);
      clickIn(dialogOf(el), '.js-eject');
      await aTimeout(0);
      await el.updateComplete;

      expect(dialogOf(el).open).to.equal(false);
      expect(el.shadowRoot.querySelector('[role="alert"]').textContent).to.equal('No filament loaded on extruder 0');
    });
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

  it('re-emits a dial gesture keyed by heater id, and stops the card\'s own event', async () => {
    const el = await fixture(html`<printer-temperatures-section .printer=${printer()} .live=${LIVE}></printer-temperatures-section>`);
    const got = [];
    el.addEventListener('heater-target-change', (e) => got.push(['target', e.detail]));
    el.addEventListener('heater-power-change', (e) => got.push(['power', e.detail]));
    el.addEventListener('target-change', () => got.push(['leaked']));
    el.addEventListener('heater-toggle', () => got.push(['leaked']));
    const fire = (card, type, detail) => card.dispatchEvent(new CustomEvent(type, { detail, bubbles: true, composed: true }));

    fire(named(el, 'Nozzle 1'), 'target-change', { target: 230 });
    fire(named(el, 'Nozzle 2'), 'heater-toggle', { on: true });
    fire(named(el, 'Bed'), 'target-change', { target: 70 });
    fire(named(el, 'Chamber'), 'target-change', { target: 35 });

    expect(got).to.deep.equal([
      ['target', { heater: 'nozzle0', target: 230 }],
      ['power', { heater: 'nozzle1', on: true }],
      ['target', { heater: 'bed', target: 70 }],
      ['target', { heater: 'ambient', target: 35 }],
    ]);
  });

  it('makes the dials live only with detail and no disabledReason', async () => {
    const live = await fixture(html`<printer-temperatures-section .printer=${printer()} .live=${LIVE}></printer-temperatures-section>`);
    const adjustable = (el) => [...el.shadowRoot.querySelectorAll('temp-card')].map((c) => c.adjustable);
    expect(adjustable(live)).to.deep.equal([true, true, true, true]);

    live.disabledReason = 'Printer is busy';
    await live.updateComplete;
    expect(adjustable(live)).to.deep.equal([false, false, false, false]);
    expect(named(live, 'Bed').disabledReason).to.equal('Printer is busy');

    const noDetail = await fixture(html`<printer-temperatures-section .printer=${printer()}></printer-temperatures-section>`);
    expect(adjustable(noDetail).every((a) => !a)).to.equal(true);
  });

  it('bounds each nozzle dial by its own heater\'s maximum from the head definition', async () => {
    const head = { ...DM_HEAD, maxTemperatures: [280, 270] };
    const el = await fixture(html`<printer-temperatures-section .printer=${printer({ head })} .live=${LIVE}></printer-temperatures-section>`);

    expect(named(el, 'Nozzle 1').max).to.equal(280);
    expect(named(el, 'Nozzle 2').max).to.equal(270);
    expect(named(el, 'Bed').max).to.equal(150);
    expect(named(el, 'Chamber').max).to.equal(60);

    const single = await fixture(html`<printer-temperatures-section .printer=${printer({ head: SM_HEAD })} .live=${LIVE}></printer-temperatures-section>`);
    expect(named(single, 'Nozzle 1').max).to.equal(260);
  });

  it('disables the nozzle dials, not bed or chamber, when the head does not resolve', async () => {
    const head = { ...DM_HEAD, maxTemperatures: null };
    const el = await fixture(html`<printer-temperatures-section .printer=${printer({ head })} .live=${LIVE}></printer-temperatures-section>`);

    expect(named(el, 'Nozzle 1').adjustable).to.equal(false);
    expect(named(el, 'Nozzle 1').disabledReason).to.equal('No known print head');
    expect(named(el, 'Nozzle 2').adjustable).to.equal(false);
    expect(named(el, 'Bed').adjustable).to.equal(true);
    expect(named(el, 'Chamber').adjustable).to.equal(true);
  });

  it('shows the first-layer target while a heater holds it, and the chamber target once it has one', async () => {
    const live = {
      ...LIVE,
      nozzle0: { current: 200, target: 215, firstLayerTarget: 225, mode: 'FIRST_LAYER' },
      bed: { current: 60, target: 70, firstLayerTarget: 90, mode: 'NORMAL' },
      ambient: { current: 32, target: 40, fanOn: false },
    };
    const el = await fixture(html`<printer-temperatures-section .printer=${printer()} .live=${live}></printer-temperatures-section>`);

    expect(named(el, 'Nozzle 1').targetTemp).to.equal(225);
    expect(named(el, 'Bed').targetTemp).to.equal(70);
    expect(named(el, 'Chamber').targetTemp).to.equal(40);
    expect(named(el, 'Chamber').toggleable).to.equal(false);
  });

  it('shows a failed command under the grid', async () => {
    const el = await fixture(html`<printer-temperatures-section .printer=${printer()} .live=${LIVE} error="Printer is not idle"></printer-temperatures-section>`);
    expect(el.shadowRoot.querySelector('.error').textContent).to.equal('Printer is not idle');
  });

  it('shows dashes for every reading before detail arrives', async () => {
    const el = await fixture(html`<printer-temperatures-section .printer=${printer()}></printer-temperatures-section>`);
    expect([...el.shadowRoot.querySelectorAll('temp-card')].every((c) => c.value === '—')).to.equal(true);
  });

});
