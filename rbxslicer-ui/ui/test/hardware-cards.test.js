/**
 * Hardware card primitive tests (Rule TE-1): head-card, reel-card, temp-card as ported from the
 * design's `components/hardware/*`. Section-level behaviour lives in printer-sections.test.js.
 *
 * Run: cd ui && npm test
 */

import { html, fixture, expect, oneEvent, aTimeout } from '@open-wc/testing';
import '../src/design-system/head-card.js';
import '../src/design-system/reel-card.js';
import '../src/design-system/temp-card.js';
import '../src/design-system/slot-empty-card.js';

const text = (el) => el.shadowRoot.textContent.replace(/\s+/g, ' ').trim();

describe('head-card', () => {

  it('uses the name as the title and drops the model to a subtitle', async () => {
    const el = await fixture(html`<head-card name="Dual Material Head" model="RBX01-DM"></head-card>`);
    expect(el.shadowRoot.querySelector('.title').textContent).to.equal('Dual Material Head');
    expect(el.shadowRoot.querySelector('.model').textContent).to.equal('RBX01-DM');
  });

  it('falls back to the model as the title when there is no name', async () => {
    const el = await fixture(html`<head-card model="RBX01-DM"></head-card>`);
    expect(el.shadowRoot.querySelector('.title').textContent).to.equal('RBX01-DM');
    expect(el.shadowRoot.querySelector('.model')).to.equal(null);
  });

  it('has no eject button unless asked, and the eject it renders is enabled', async () => {
    const plain = await fixture(html`<head-card model="X"></head-card>`);
    expect(plain.shadowRoot.querySelector('eject-button')).to.equal(null);

    const withEject = await fixture(html`<head-card model="X" ejectable></head-card>`);
    const btn = withEject.shadowRoot.querySelector('eject-button').shadowRoot.querySelector('button');
    expect(btn.disabled).to.equal(false);
    expect(btn.title).to.equal('Eject head');
  });

  it('disables its eject with the given reason as the title', async () => {
    const el = await fixture(html`<head-card model="X" ejectable ejectDisabledReason="Printer is busy"></head-card>`);
    const btn = el.shadowRoot.querySelector('eject-button').shadowRoot.querySelector('button');
    expect(btn.disabled).to.equal(true);
    expect(btn.title).to.equal('Printer is busy');
  });

  it('fires a bubbling eject event from its eject button', async () => {
    const el = await fixture(html`<head-card model="X" ejectable></head-card>`);
    setTimeout(() => el.shadowRoot.querySelector('eject-button').shadowRoot.querySelector('button').click());
    await oneEvent(el, 'eject');
  });

  it('fires no eject while disabled', async () => {
    const el = await fixture(html`<head-card model="X" ejectable ejectDisabledReason="Printer is busy"></head-card>`);
    let fired = false;
    el.addEventListener('eject', () => { fired = true; });
    el.shadowRoot.querySelector('eject-button').shadowRoot.querySelector('button').click();
    await aTimeout(0);
    expect(fired).to.equal(false);
  });

});

describe('reel-card', () => {

  it('joins material and status with a dot', async () => {
    const el = await fixture(html`<reel-card name="Atomic Grey" material="PLA" status="Not used"></reel-card>`);
    expect(text(el)).to.include('PLA · Not used');
  });

  it('defaults the status to "Reel low" under 10% and tints the bar warn', async () => {
    const el = await fixture(html`<reel-card name="x" material="PLA" .remainingPct=${6}></reel-card>`);
    await el.updateComplete;
    expect(text(el)).to.include('Reel low');
    expect(el.shadowRoot.querySelector('progress-bar').tone).to.equal('warn');
  });

  it('draws no bar without a remainingPct', async () => {
    const el = await fixture(html`<reel-card name="x" material="PLA"></reel-card>`);
    expect(el.shadowRoot.querySelector('progress-bar')).to.equal(null);
  });

  it('accepts the deprecated meta as the material line', async () => {
    const el = await fixture(html`<reel-card name="x" meta="PETG"></reel-card>`);
    expect(text(el)).to.include('PETG');
  });

});

describe('temp-card', () => {

  it('labels a toggleable heater ON or OFF', async () => {
    const on = await fixture(html`<temp-card name="Bed" .value=${60}></temp-card>`);
    expect(on.shadowRoot.querySelector('text').textContent).to.equal('ON');

    const off = await fixture(html`<temp-card name="Bed" .value=${23} .heaterOn=${false}></temp-card>`);
    expect(off.shadowRoot.querySelector('text').textContent).to.equal('OFF');
  });

  it('labels a non-toggleable channel AUTO', async () => {
    const el = await fixture(html`<temp-card name="Chamber" .value=${30} .toggleable=${false}></temp-card>`);
    expect(el.shadowRoot.querySelector('text').textContent).to.equal('AUTO');
  });

  it('shows the target while it is still being approached', async () => {
    const el = await fixture(html`<temp-card name="Nozzle 1" .value=${180} .targetTemp=${215}></temp-card>`);
    expect(el.shadowRoot.querySelector('.target').textContent).to.equal('215°');
  });

  it('hides the target once the reading is within 2° of it, and while the heater is off', async () => {
    const met = await fixture(html`<temp-card name="x" .value=${214} .targetTemp=${215}></temp-card>`);
    expect(met.shadowRoot.querySelector('.target').textContent.trim()).to.equal('');

    const off = await fixture(html`<temp-card name="x" .value=${23} .targetTemp=${215} .heaterOn=${false}></temp-card>`);
    expect(off.shadowRoot.querySelector('.target').textContent.trim()).to.equal('');
  });

  it('falls back to the pre-formatted target text when there is no numeric target', async () => {
    const el = await fixture(html`<temp-card name="x" .value=${23} target="standby"></temp-card>`);
    expect(el.shadowRoot.querySelector('.target').textContent).to.equal('standby');
  });

  it('renders the dial disabled — dashed, no needle — unless adjustable', async () => {
    const off = await fixture(html`<temp-card name="x" .value=${1}></temp-card>`);
    expect(off.shadowRoot.querySelector('.ring').getAttribute('stroke-dasharray')).to.equal('2 2');
    expect(off.shadowRoot.querySelector('.needle')).to.equal(null);

    const live = await fixture(html`<temp-card name="x" .value=${1} adjustable></temp-card>`);
    expect(live.shadowRoot.querySelector('.needle')).to.not.equal(null);
  });

});

describe('temp-card dial', () => {

  const dialOf = (el) => el.shadowRoot.querySelector('.dial');
  const key = (el, k, init = {}) => dialOf(el).dispatchEvent(new KeyboardEvent('keydown', { key: k, bubbles: true, ...init }));
  /** Collects every event of one type fired by the card. */
  const collect = (el, type) => {
    const got = [];
    el.addEventListener(type, (e) => got.push(e.detail));
    return got;
  };

  it('toggles the heater off on a click that never leaves the dead zone', async () => {
    const el = await fixture(html`<temp-card name="Bed" .value=${60} .targetTemp=${60} adjustable></temp-card>`);
    const toggles = collect(el, 'heater-toggle');

    dialOf(el).dispatchEvent(new PointerEvent('pointerdown', { clientX: 10, clientY: 10, pointerId: 1, bubbles: true }));
    dialOf(el).dispatchEvent(new PointerEvent('pointerup', { clientX: 10, clientY: 10, pointerId: 1, bubbles: true }));

    expect(toggles).to.deep.equal([{ on: false }]);
  });

  it('toggles an off heater on with Enter or Space, and changes nothing locally', async () => {
    const el = await fixture(html`<temp-card name="Bed" .value=${23} .heaterOn=${false} adjustable></temp-card>`);
    const toggles = collect(el, 'heater-toggle');

    key(el, 'Enter');
    key(el, ' ');

    expect(toggles).to.deep.equal([{ on: true }, { on: true }]);
    expect(el.heaterOn).to.equal(false); // the owner round-trips it; the card never flips itself
  });

  it('steps the target from the current one with the arrow keys and commits once, after a pause', async () => {
    const el = await fixture(html`<temp-card name="Nozzle 1" .value=${200} .targetTemp=${215} adjustable></temp-card>`);
    const targets = collect(el, 'target-change');

    key(el, 'ArrowUp');
    key(el, 'ArrowUp');
    await el.updateComplete;

    expect(el.shadowRoot.querySelector('.value').textContent).to.include('217');
    expect(el.shadowRoot.querySelector('.target').textContent).to.equal('target');
    expect(targets).to.deep.equal([]); // still pending

    await aTimeout(1000);

    expect(targets).to.deep.equal([{ target: 217 }]);
    expect(el.shadowRoot.querySelector('.value').textContent).to.include('200'); // back to the reading
  });

  it('steps by 10 with Shift, and stays inside min and max', async function () {
    this.timeout(5000);
    const el = await fixture(html`<temp-card name="Bed" .value=${60} .targetTemp=${145} .max=${150} adjustable></temp-card>`);
    const targets = collect(el, 'target-change');

    key(el, 'ArrowUp', { shiftKey: true });
    await aTimeout(1000);
    key(el, 'ArrowDown', { shiftKey: true });
    key(el, 'ArrowDown', { shiftKey: true });
    await aTimeout(1000);

    // the card never applies a commit itself, so the second burst steps from the unchanged 145
    expect(targets).to.deep.equal([{ target: 150 }, { target: 125 }]);
  });

  it('still sets a target on an automatic channel but never toggles it', async () => {
    const el = await fixture(html`<temp-card name="Chamber" .value=${30} .toggleable=${false} adjustable></temp-card>`);
    const toggles = collect(el, 'heater-toggle');
    const targets = collect(el, 'target-change');

    key(el, 'Enter');
    key(el, 'ArrowUp'); // no target yet: steps from the reading
    await aTimeout(1000);

    expect(toggles).to.deep.equal([]);
    expect(targets).to.deep.equal([{ target: 31 }]);
  });

  it('ignores every gesture while not adjustable, and explains why in its title', async () => {
    const el = await fixture(html`<temp-card name="Bed" .value=${60} disabledReason="Printer is busy"></temp-card>`);
    const events = [];
    el.addEventListener('heater-toggle', () => events.push('toggle'));
    el.addEventListener('target-change', () => events.push('target'));

    key(el, 'Enter');
    key(el, 'ArrowUp');
    dialOf(el).dispatchEvent(new PointerEvent('pointerdown', { pointerId: 1, bubbles: true }));
    dialOf(el).dispatchEvent(new PointerEvent('pointerup', { pointerId: 1, bubbles: true }));
    await aTimeout(1000);

    expect(events).to.deep.equal([]);
    expect(dialOf(el).title).to.equal('Printer is busy');
    expect(dialOf(el).getAttribute('aria-disabled')).to.equal('true');
  });

});

describe('slot-empty-card', () => {

  it('renders its heading and hint', async () => {
    const el = await fixture(html`<slot-empty-card heading="No head loaded" hint="Fit a print head"></slot-empty-card>`);
    expect(text(el)).to.include('No head loaded');
    expect(text(el)).to.include('Fit a print head');
  });

});
