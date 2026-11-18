/**
 * Settings > Notifications tests (Rule TE-1): the preferences load from, and write through, the
 * bridge — nothing flips locally, a refusal leaves every control where it was, and the event rows
 * go inert while the master switch is off. The bridge is mocked via window.javaCall (Rule TE-2).
 *
 * Run: cd ui && npm test
 */

import { html, fixture, expect, aTimeout } from '@open-wc/testing';
import '../src/components/settings-mode.js';

let calls;
let prefs;
let refusal;

const DEFAULTS = {
  enabled: true, delivery: 'both', printFinished: true, printFailed: true, printerOffline: true,
  reelLow: true, sliceFinished: true, sliceFailed: true, reelLowThresholdM: 20,
};

beforeEach(() => {
  calls = [];
  refusal = null;
  prefs = { ...DEFAULTS };
  window.javaCall = ({ request, onSuccess, onFailure }) => {
    const msg = JSON.parse(request);
    calls.push(msg);
    if (msg.command === 'getLibraryPreferences') onSuccess('[]');
    else if (msg.command === 'getNotificationPreferences') onSuccess(JSON.stringify(prefs));
    else if (msg.command === 'setNotificationPreference') {
      if (refusal) { onFailure(400, refusal); return; }
      const { command, ...changes } = msg;
      Object.assign(prefs, changes);
      onSuccess(JSON.stringify(prefs));
    } else onSuccess('{}');
  };
});
afterEach(() => {
  delete window.javaCall;
});

const writes = () => calls.filter((c) => c.command === 'setNotificationPreference');

async function openNotifications() {
  const el = await fixture(html`<settings-mode initialPage="notifications"></settings-mode>`);
  await aTimeout(20);
  await el.updateComplete;
  return el;
}

const row = (el, label) =>
  [...el.shadowRoot.querySelectorAll('settings-row')].find((r) => r.getAttribute('label') === label);
const toggleOf = (el, label) => row(el, label).querySelector('rbx-toggle');
const delivery = (el) => el.shadowRoot.querySelector('rbx-segmented-control');
const threshold = (el) => row(el, 'Warn when reel below').querySelector('text-input');

const EVENT_LABELS = [
  ['Print finished', 'printFinished'],
  ['Print stopped or failed', 'printFailed'],
  ['Printer lost connection', 'printerOffline'],
  ['Reel running low', 'reelLow'],
  ['Slice finished', 'sliceFinished'],
  ['Slice failed', 'sliceFailed'],
];

describe('Settings > Notifications', () => {
  it('is a page in the sidebar', async () => {
    const el = await openNotifications();
    const labels = [...el.shadowRoot.querySelectorAll('.sidebar .item')].map((i) => i.textContent.trim());
    expect(labels).to.include('Notifications');
    expect(el.shadowRoot.querySelector('h2').textContent).to.equal('Notifications');
  });

  it('shows the stored preferences', async () => {
    prefs = { ...DEFAULTS, enabled: false, delivery: 'native', reelLow: false, sliceFailed: false, reelLowThresholdM: 45 };
    const el = await openNotifications();

    expect(toggleOf(el, 'Notifications').checked).to.be.false;
    expect(delivery(el).value).to.equal('native');
    expect(toggleOf(el, 'Reel running low').checked).to.be.false;
    expect(toggleOf(el, 'Slice failed').checked).to.be.false;
    expect(toggleOf(el, 'Print finished').checked).to.be.true;
    expect(threshold(el).value).to.equal('45');
  });

  it('defaults to every event on, delivered both ways', async () => {
    const el = await openNotifications();

    expect(toggleOf(el, 'Notifications').checked).to.be.true;
    expect(delivery(el).value).to.equal('both');
    for (const [label] of EVENT_LABELS) expect(toggleOf(el, label).checked, label).to.be.true;
  });

  it('offers In app, System and Both', async () => {
    const el = await openNotifications();
    expect(delivery(el).options.map((o) => o.value)).to.deep.equal(['app', 'native', 'both']);
  });

  it('writes each event toggle on its own key', async () => {
    const el = await openNotifications();
    for (const [label, key] of EVENT_LABELS) {
      toggleOf(el, label).dispatchEvent(new CustomEvent('toggle-change', { detail: { checked: false } }));
      await aTimeout(10);
      expect(writes().at(-1), label).to.deep.equal({ command: 'setNotificationPreference', [key]: false });
    }
  });

  it('writes the delivery choice and the master switch', async () => {
    const el = await openNotifications();

    delivery(el).dispatchEvent(new CustomEvent('sc-change', { detail: { value: 'app' } }));
    await aTimeout(20);
    expect(writes().at(-1)).to.deep.equal({ command: 'setNotificationPreference', delivery: 'app' });
    expect(delivery(el).value).to.equal('app');

    toggleOf(el, 'Notifications').dispatchEvent(new CustomEvent('toggle-change', { detail: { checked: false } }));
    await aTimeout(20);
    expect(writes().at(-1)).to.deep.equal({ command: 'setNotificationPreference', enabled: false });
  });

  it('writes the reel threshold as a number', async () => {
    const el = await openNotifications();
    threshold(el).dispatchEvent(new CustomEvent('input-commit', { detail: { value: '35' } }));
    await aTimeout(20);
    expect(writes().at(-1)).to.deep.equal({ command: 'setNotificationPreference', reelLowThresholdM: 35 });
  });

  it('goes inert while the master switch is off, so a silenced event cannot be edited', async () => {
    prefs.enabled = false;
    const el = await openNotifications();

    for (const [label] of EVENT_LABELS) expect(toggleOf(el, label).disabled, label).to.be.true;
    expect(toggleOf(el, 'Notifications').disabled).to.be.false;
    expect(threshold(el).disabled).to.be.true;
    expect(delivery(el).parentElement.classList.contains('off')).to.be.true;
  });

  it('greys the threshold when the reel event itself is off', async () => {
    prefs.reelLow = false;
    const el = await openNotifications();
    expect(threshold(el).disabled).to.be.true;
    expect(toggleOf(el, 'Slice failed').disabled).to.be.false;
  });

  it('a refusal leaves the controls where they were, and says why', async () => {
    refusal = 'reelLowThresholdM must be a whole number between 1 and 200';
    const el = await openNotifications();

    toggleOf(el, 'Slice finished').dispatchEvent(new CustomEvent('toggle-change', { detail: { checked: false } }));
    await aTimeout(20);
    await el.updateComplete;

    expect(toggleOf(el, 'Slice finished').checked).to.be.true;
    expect(el.shadowRoot.querySelector('.state.error').textContent).to.contain('whole number');
  });
});
