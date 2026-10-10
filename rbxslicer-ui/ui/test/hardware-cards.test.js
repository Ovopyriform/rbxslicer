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

describe('slot-empty-card', () => {

  it('renders its heading and hint', async () => {
    const el = await fixture(html`<slot-empty-card heading="No head loaded" hint="Fit a print head"></slot-empty-card>`);
    expect(text(el)).to.include('No head loaded');
    expect(text(el)).to.include('Fit a print head');
  });

});
