/**
 * Settings > Print and Prepare > Arrange tests (Rule TE-1): the four arrange preferences load from, and write
 * through, the bridge — nothing flips locally, and a refusal leaves each control where it was. The
 * bridge is mocked via window.javaCall (Rule TE-2).
 *
 * Run: cd ui && npm test
 */

import { html, fixture, expect, aTimeout } from '@open-wc/testing';
import '../src/components/settings-mode.js';

let calls;
let arrange;
let refusal;

beforeEach(() => {
  calls = [];
  refusal = null;
  arrange = { spacingMm: 2.5, rotation: 'quarter', anchor: 'centre', regroupUserGroups: false };
  window.javaCall = ({ request, onSuccess, onFailure }) => {
    const msg = JSON.parse(request);
    calls.push(msg);
    if (msg.command === 'getLibraryPreferences') onSuccess('[]');
    else if (msg.command === 'getArrangePreferences') onSuccess(JSON.stringify(arrange));
    else if (msg.command === 'setArrangePreference') {
      if (refusal) { onFailure(400, refusal); return; }
      const { command, ...changes } = msg;
      Object.assign(arrange, changes);
      onSuccess(JSON.stringify(arrange));
    } else onSuccess(JSON.stringify({ enforceHardenedHeadForFilled: true, safetyFeaturesEnabled: true }));
  };
});
afterEach(() => { delete window.javaCall; });

const writes = () => calls.filter((c) => c.command === 'setArrangePreference');

async function openArrange() {
  const el = await fixture(html`<settings-mode></settings-mode>`);
  el.shadowRoot.querySelectorAll('.sidebar .item')[1].click();
  await aTimeout(20);
  await el.updateComplete;
  return el;
}

const section = (el) => el.shadowRoot.querySelector('settings-section[title="Arrange"]');
const slider = (el) => section(el).querySelector('rbx-slider');
const rotation = (el) => section(el).querySelector('rbx-segmented-control');
const placement = (el) => section(el).querySelector('select');
const regroup = (el) => section(el).querySelector('rbx-toggle');

async function settle(el) {
  await aTimeout(20);
  await el.updateComplete;
}

describe('settings-mode — Print and Prepare page, Arrange section', () => {

  it('shows the stored preferences', async () => {
    arrange = { spacingMm: 7.5, rotation: 'fine', anchor: 'backLeft', regroupUserGroups: true };
    const el = await openArrange();

    expect(slider(el).value).to.equal(7.5);
    expect(slider(el).display).to.equal('7.5 mm');
    expect(rotation(el).value).to.equal('fine');
    expect(placement(el).value).to.equal('backLeft');
    expect(regroup(el).checked).to.equal(true);
  });

  it('offers none, 90° and 15° steps for turning, and five placements', async () => {
    const el = await openArrange();

    expect(rotation(el).options.map((o) => o.label)).to.deep.equal(['None', '90°', '15° steps']);
    expect([...placement(el).options].map((o) => o.textContent.trim()))
      .to.deep.equal(['Centre', 'Front left', 'Front right', 'Back left', 'Back right']);
  });

  it('writes the spacing once, when the slider is released, not on every step of the drag', async () => {
    const el = await openArrange();

    slider(el).dispatchEvent(new CustomEvent('slider-change', { detail: { value: 6 }, bubbles: true, composed: true }));
    slider(el).dispatchEvent(new CustomEvent('slider-change', { detail: { value: 8 }, bubbles: true, composed: true }));
    await el.updateComplete;
    expect(writes()).to.have.length(0);
    expect(slider(el).display).to.equal('8 mm'); // the readout follows the drag

    slider(el).dispatchEvent(new CustomEvent('slider-commit', { detail: { value: 8 }, bubbles: true, composed: true }));
    await settle(el);

    expect(writes()).to.deep.equal([{ command: 'setArrangePreference', spacingMm: 8 }]);
    expect(slider(el).value).to.equal(8);
  });

  it('writes the turning choice on its own', async () => {
    const el = await openArrange();

    rotation(el).dispatchEvent(new CustomEvent('sc-change', { detail: { value: 'none' }, bubbles: true, composed: true }));
    await settle(el);

    expect(writes()).to.deep.equal([{ command: 'setArrangePreference', rotation: 'none' }]);
    expect(rotation(el).value).to.equal('none');
  });

  it('writes the placement on its own', async () => {
    const el = await openArrange();

    placement(el).value = 'frontRight';
    placement(el).dispatchEvent(new Event('change'));
    await settle(el);

    expect(writes()).to.deep.equal([{ command: 'setArrangePreference', anchor: 'frontRight' }]);
  });

  it('writes the regroup toggle on its own', async () => {
    const el = await openArrange();

    regroup(el).dispatchEvent(new CustomEvent('toggle-change', { detail: { checked: true }, bubbles: true, composed: true }));
    await settle(el);

    expect(writes()).to.deep.equal([{ command: 'setArrangePreference', regroupUserGroups: true }]);
    expect(regroup(el).checked).to.equal(true);
  });

  it('on a refusal, leaves every control where it was and says why', async () => {
    const el = await openArrange();
    refusal = 'spacingMm must be between 0 and 20';

    slider(el).dispatchEvent(new CustomEvent('slider-change', { detail: { value: 19 }, bubbles: true, composed: true }));
    slider(el).dispatchEvent(new CustomEvent('slider-commit', { detail: { value: 19 }, bubbles: true, composed: true }));
    await settle(el);

    expect(slider(el).value, 'the drag is undone').to.equal(2.5);
    expect(el.shadowRoot.querySelector('.state.error').textContent).to.contain('spacingMm must be between 0 and 20');
  });
});
