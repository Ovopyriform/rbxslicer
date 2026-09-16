/**
 * monitor-idle-mode behavioral tests (Rule TE-1).
 *
 * Focused on the printer-detail push lifecycle (start on mount, stop on unmount, no restart on a
 * printer-prop change — it always follows the panel's own active-printer selection server-side —
 * the bridge is mocked via window.javaCall, Rule TE-2) and the right-hand status panel's
 * rendering of pushed `PrinterStateDetail` — present/absent head and reels, temperature target
 * labels, chamber pills — plus the stale-identity guard against a push that doesn't (yet) name
 * the printer being displayed.
 *
 * Run: cd ui && npm test
 */

import { html, fixture, expect } from '@open-wc/testing';
import { AppStateController } from '../src/state/app-state.js';

let calls = [];

/** @param {{code: number, message: string}} [failure] set to make every command fail instead
 *  @param {string} [activeIdentity] the identity `startPrinterDetail`'s response names — the real
 *  bridge always names whichever printer is active server-side, not whatever this test happens to
 *  pass as the `printer` prop, so tests that need the two to agree pass this explicitly. */
function installMock(failure, activeIdentity = '0001') {
  window.javaCall = ({ request, onSuccess, onFailure }) => {
    const { command, ...payload } = JSON.parse(request);
    calls.push({ command, payload });
    if (failure) { onFailure(failure.code, failure.message); return; }
    switch (command) {
      case 'startPrinterDetail':
        onSuccess(JSON.stringify({ identity: activeIdentity, ...EMPTY_STATE }));
        return;
      case 'stopPrinterDetail':
        onSuccess('{}');
        return;
      default:
        onFailure(500, `unmocked command: ${command}`);
    }
  };
}
installMock();

import '../src/components/monitor-idle-mode.js';

const EMPTY_STATE = {
  nozzle0: { current: 0, target: 0, mode: 'OFF' },
  nozzle1: { current: 0, target: 0, mode: 'OFF' },
  bed: { current: 0, target: 0, mode: 'OFF' },
  ambient: { current: 0, target: 0, fanOn: false },
  head: { present: false, typeCode: '', name: null, compatible: false },
  reel0: { present: false, name: '', materialName: null, colourHex: '' },
  reel1: { present: false, name: '', materialName: null, colourHex: '' },
  doorOpen: false,
};

const PRINTER_1 = { identity: '0001', name: 'RBX01', status: 'idle' };
const PRINTER_2 = { identity: '0002', name: 'RBX02', status: 'idle' };

/** Resets the shared AppStateController state before every test — see workspace-mode.test.js's
 *  own copy of this helper for why (module-scoped state persists across tests otherwise). */
function resetAppState() {
  const probe = { addController() {}, requestUpdate() {} };
  new AppStateController(probe).update({
    status: 'idle', version: 0, printers: [], activePrinterId: null, projects: [],
    discovery: { scanning: false, roots: [], discoveredPrinters: [] }, printerState: undefined,
  });
}

describe('monitor-idle-mode', () => {

  beforeEach(() => {
    calls = [];
    resetAppState();
    installMock();
  });

  it('starts a printer-detail push on mount', async () => {
    await fixture(html`<monitor-idle-mode .printer=${PRINTER_1}></monitor-idle-mode>`);
    await new Promise((r) => setTimeout(r, 0));

    expect(calls).to.deep.equal([{ command: 'startPrinterDetail', payload: {} }]);
  });

  it('stops the push on disconnect', async () => {
    const el = await fixture(html`<monitor-idle-mode .printer=${PRINTER_1}></monitor-idle-mode>`);
    await new Promise((r) => setTimeout(r, 0));
    calls = [];

    el.remove();
    await new Promise((r) => setTimeout(r, 0));

    expect(calls).to.deep.equal([{ command: 'stopPrinterDetail', payload: {} }]);
  });

  it('does not restart the push when the printer prop changes — it already follows whichever ' +
     'printer is active server-side', async () => {
    const el = await fixture(html`<monitor-idle-mode .printer=${PRINTER_1}></monitor-idle-mode>`);
    await new Promise((r) => setTimeout(r, 0));
    calls = [];

    el.printer = PRINTER_2;
    await el.updateComplete;
    await new Promise((r) => setTimeout(r, 0));

    expect(calls).to.deep.equal([]);
  });

  it('renders two centre placeholder panels — no live machine view or controls exist yet', async () => {
    const el = await fixture(html`<monitor-idle-mode .printer=${PRINTER_1}></monitor-idle-mode>`);
    expect(el.shadowRoot.querySelectorAll('.centre empty-mode').length).to.equal(2);
  });

  it('shows "no head"/"no reels" placeholders before anything is attached', async () => {
    const el = await fixture(html`<monitor-idle-mode .printer=${PRINTER_1}></monitor-idle-mode>`);
    await new Promise((r) => setTimeout(r, 0));
    await el.updateComplete;

    expect(el.shadowRoot.textContent).to.include('No head attached');
    expect(el.shadowRoot.textContent).to.include('No reels loaded');
  });

  it('renders a head-card once the pushed state reports a head present', async () => {
    const el = await fixture(html`<monitor-idle-mode .printer=${PRINTER_1}></monitor-idle-mode>`);
    el.appState.update({
      printerState: {
        identity: '0001', ...EMPTY_STATE,
        head: { present: true, typeCode: 'RBX01-DM', name: 'Dual Material 0.3mm 0.8mm', compatible: true },
      },
    });
    await el.updateComplete;

    const head = el.shadowRoot.querySelector('head-card');
    expect(head).to.not.equal(null);
    expect(head.model).to.equal('RBX01-DM');
    expect(head.detail).to.equal('Dual Material 0.3mm 0.8mm');
  });

  it('renders a reel-card per loaded reel, skipping an absent one', async () => {
    const el = await fixture(html`<monitor-idle-mode .printer=${PRINTER_1}></monitor-idle-mode>`);
    el.appState.update({
      printerState: {
        identity: '0001', ...EMPTY_STATE,
        reel0: { present: true, name: 'Atomic Grey', materialName: 'PLA', colourHex: '888780' },
      },
    });
    await el.updateComplete;

    const reels = el.shadowRoot.querySelectorAll('reel-card');
    expect(reels.length).to.equal(1);
    expect(reels[0].name).to.equal('Atomic Grey');
    expect(reels[0].meta).to.equal('PLA');
    expect(reels[0].color).to.equal('#888780');
  });

  it('shows a "target" line while heating and "standby" while the heater is off', async () => {
    const el = await fixture(html`<monitor-idle-mode .printer=${PRINTER_1}></monitor-idle-mode>`);
    el.appState.update({
      printerState: {
        identity: '0001', ...EMPTY_STATE,
        nozzle0: { current: 180, target: 215, mode: 'NORMAL' },
        bed: { current: 22, target: 0, mode: 'OFF' },
      },
    });
    await el.updateComplete;

    const cards = el.shadowRoot.querySelectorAll('temp-card');
    const nozzle1 = [...cards].find((c) => c.name === 'Nozzle 1');
    const bed = [...cards].find((c) => c.name === 'Bed');
    expect(nozzle1.value).to.equal(180);
    expect(nozzle1.target).to.equal('target 215°');
    expect(bed.target).to.equal('standby');
  });

  it('reflects the door and chamber fan as pills', async () => {
    const el = await fixture(html`<monitor-idle-mode .printer=${PRINTER_1}></monitor-idle-mode>`);
    el.appState.update({
      printerState: {
        identity: '0001', ...EMPTY_STATE,
        doorOpen: true,
        ambient: { current: 24, target: 0, fanOn: true },
      },
    });
    await el.updateComplete;

    const pills = el.shadowRoot.querySelectorAll('rbx-pill');
    expect(pills[0].textContent.trim()).to.equal('Open');
    expect(pills[0].tone).to.equal('warn');
    expect(pills[1].textContent.trim()).to.equal('On');
    expect(pills[1].tone).to.equal('info');
  });

  it('ignores a pushed printerState for a different printer (stale-identity guard)', async () => {
    const el = await fixture(html`<monitor-idle-mode .printer=${PRINTER_1}></monitor-idle-mode>`);
    el.appState.update({
      printerState: {
        identity: '0002', ...EMPTY_STATE,
        head: { present: true, typeCode: 'RBX01-DM', name: 'Dual Material', compatible: true },
      },
    });
    await el.updateComplete;

    expect(el.shadowRoot.querySelector('head-card')).to.equal(null);
    expect(el.shadowRoot.textContent).to.include('No head attached');
  });

});
