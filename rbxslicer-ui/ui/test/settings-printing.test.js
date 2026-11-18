/**
 * Settings > Print and Prepare page tests (Rule TE-1): the "require a hardened head for filled materials" and
 * "safety features enabled" preferences load from, and write through, the bridge. The bridge is mocked via window.javaCall
 * (Rule TE-2).
 *
 * Run: cd ui && npm test
 */

import { html, fixture, expect, aTimeout } from '@open-wc/testing';
import '../src/components/settings-mode.js';

let calls;
let prefs;

beforeEach(() => {
  calls = [];
  prefs = { enforceHardenedHeadForFilled: true, safetyFeaturesEnabled: true };
  window.javaCall = ({ request, onSuccess }) => {
    const msg = JSON.parse(request);
    calls.push(msg);
    if (msg.command === 'setPrintingPreference') {
      const { command, ...changes } = msg;
      Object.assign(prefs, changes);
    }
    if (msg.command === 'getLibraryPreferences') onSuccess('[]');
    else if (msg.command === 'getArrangePreferences') onSuccess(JSON.stringify({ spacingMm: 2.5, rotation: 'quarter', anchor: 'centre', regroupUserGroups: false }));
    else onSuccess(JSON.stringify(prefs));
  };
});
afterEach(() => { delete window.javaCall; });

const toggles = (el) => el.shadowRoot.querySelectorAll('rbx-toggle');
const toggle = (el) => toggles(el)[0];
const safetyToggle = (el) => toggles(el)[1];

async function openPrinting(el) {
  el.shadowRoot.querySelectorAll('.sidebar .item')[1].click();
  await aTimeout(20);
  await el.updateComplete;
}

describe('settings-mode — Print and Prepare page', () => {

  it('lists Print and Prepare after Model Libraries', async () => {
    const el = await fixture(html`<settings-mode></settings-mode>`);
    const labels = [...el.shadowRoot.querySelectorAll('.sidebar .item')].map((i) => i.textContent.trim());
    expect(labels).to.deep.equal(['Model Libraries', 'Print and Prepare', 'Notifications', 'Appearance', 'Information']);
  });

  it('shows the stored preference', async () => {
    prefs.enforceHardenedHeadForFilled = false;
    const el = await fixture(html`<settings-mode></settings-mode>`);
    el.shadowRoot.querySelectorAll('.sidebar .item')[1].click();
    await aTimeout(20);
    await el.updateComplete;

    expect(toggle(el).checked).to.equal(false);
  });

  it('writes the toggled value through the bridge', async () => {
    const el = await fixture(html`<settings-mode></settings-mode>`);
    el.shadowRoot.querySelectorAll('.sidebar .item')[1].click();
    await aTimeout(20);
    await el.updateComplete;
    expect(toggle(el).checked).to.equal(true);

    toggle(el).dispatchEvent(new CustomEvent('toggle-change', { detail: { checked: false }, bubbles: true, composed: true }));
    await aTimeout(20);
    await el.updateComplete;

    const write = calls.find((c) => c.command === 'setPrintingPreference');
    expect(write.enforceHardenedHeadForFilled).to.equal(false);
    expect(toggle(el).checked).to.equal(false);
  });

  it('shows the stored safety-features preference, on by default', async () => {
    const on = await fixture(html`<settings-mode></settings-mode>`);
    await openPrinting(on);
    expect(safetyToggle(on).checked).to.equal(true);

    prefs.safetyFeaturesEnabled = false;
    const off = await fixture(html`<settings-mode></settings-mode>`);
    await openPrinting(off);
    expect(safetyToggle(off).checked).to.equal(false);
  });

  it('writes the safety-features toggle through the bridge without touching the hardened-head preference', async () => {
    const el = await fixture(html`<settings-mode></settings-mode>`);
    await openPrinting(el);

    safetyToggle(el).dispatchEvent(new CustomEvent('toggle-change', { detail: { checked: false }, bubbles: true, composed: true }));
    await aTimeout(20);
    await el.updateComplete;

    const write = calls.find((c) => c.command === 'setPrintingPreference');
    expect(write.safetyFeaturesEnabled).to.equal(false);
    expect(write).to.not.have.property('enforceHardenedHeadForFilled');
    expect(safetyToggle(el).checked).to.equal(false);
    expect(toggle(el).checked).to.equal(true);
  });

  it('explains that safety features affect maintenance commands, not slicing', async () => {
    const el = await fixture(html`<settings-mode></settings-mode>`);
    await openPrinting(el);

    const note = safetyToggle(el).parentElement.querySelector('.note').textContent;
    expect(note).to.match(/maintenance/i);
    expect(note).to.match(/slic/i);
  });
});
