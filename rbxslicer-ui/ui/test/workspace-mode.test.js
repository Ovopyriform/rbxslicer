/**
 * workspace-mode behavioral tests (Rule TE-1).
 *
 * Focused on the printers panel reading from the shared app state (Rule B-6 — no fetch of its
 * own) and the Add Printer modal's discovery lifecycle: opening it must start network discovery,
 * and every close route must stop it. The bridge is mocked via window.javaCall (Rule TE-2).
 *
 * Run: cd ui && npm test
 */

import { html, fixture, expect } from '@open-wc/testing';
import { AppStateController } from '../src/state/app-state.js';

/** Every command this suite's mock understands, in call order, reset in beforeEach. */
let calls = [];

const DISCOVERY_STATE = { scanning: true, roots: [], discoveredPrinters: [] };

/** @param {{code: number, message: string}} [failure] set to make every command fail instead */
function installMock(failure) {
  window.javaCall = ({ request, onSuccess, onFailure }) => {
    const { command, ...payload } = JSON.parse(request);
    calls.push({ command, payload });
    if (failure) { onFailure(failure.code, failure.message); return; }
    switch (command) {
      case 'startPrinterDiscovery':
        onSuccess(JSON.stringify(DISCOVERY_STATE));
        return;
      case 'stopPrinterDiscovery':
        onSuccess('{}');
        return;
      case 'pairRoot':
      case 'probeRoot':
      case 'addNetworkPrinter':
        onSuccess(JSON.stringify(DISCOVERY_STATE));
        return;
      default:
        onFailure(500, `unmocked command: ${command}`);
    }
  };
}
installMock();

import '../src/components/workspace-mode.js';

/** Resets the shared AppStateController state (module-scoped — see app-state.js) to a known
 *  baseline before every test, since it otherwise persists across tests in this file. */
function resetAppState() {
  const probe = { addController() {}, requestUpdate() {} };
  new AppStateController(probe).update({
    status: 'idle', version: 0, printers: [], activePrinterId: null,
    discovery: { scanning: false, roots: [], discoveredPrinters: [] },
  });
}

describe('workspace-mode', () => {

  beforeEach(() => {
    calls = [];
    resetAppState();
    installMock();
  });

  it('renders no printers when the shared state is empty', async () => {
    const el = await fixture(html`<workspace-mode></workspace-mode>`);
    expect(el.shadowRoot.querySelectorAll('printer-card').length).to.equal(0);
    expect(el.shadowRoot.textContent).to.include('No printers yet');
  });

  it('renders printer-card rows from a state pushed after mount (no fetch of its own)', async () => {
    const el = await fixture(html`<workspace-mode></workspace-mode>`);

    el.appState.update({
      printers: [
        { identity: '0001', name: 'RBX01', connectionType: 'USB', status: 'idle',
          statusLabel: 'Idle', meta: 'USB · /dev/ttyACM0', serverAddress: null, colourHex: 'FF8800' },
      ],
    });
    await el.updateComplete;

    const cards = el.shadowRoot.querySelectorAll('printer-card');
    expect(cards.length).to.equal(1);
    expect(cards[0].name).to.equal('RBX01');

    // No bridge call was made for this — it arrived entirely via the shared state push.
    expect(calls.map((c) => c.command)).to.not.include('getPrinters');
  });

  it('opening Add Printer starts discovery', async () => {
    const el = await fixture(html`<workspace-mode></workspace-mode>`);

    el.shadowRoot.querySelector('.sidebar-footer rbx-button').click();
    await el.updateComplete;

    expect(calls.map((c) => c.command)).to.deep.equal(['startPrinterDiscovery']);
    expect(el.shadowRoot.querySelector('add-printer-modal').open).to.equal(true);
  });

  it('closing the modal stops discovery', async () => {
    const el = await fixture(html`<workspace-mode></workspace-mode>`);
    el.shadowRoot.querySelector('.sidebar-footer rbx-button').click();
    await el.updateComplete;
    calls = []; // only interested in what happens on close from here

    const modal = el.shadowRoot.querySelector('add-printer-modal');
    modal.dispatchEvent(new CustomEvent('close', { bubbles: true, composed: true }));
    await el.updateComplete;

    expect(calls.map((c) => c.command)).to.deep.equal(['stopPrinterDiscovery']);
    expect(modal.open).to.equal(false);
  });

  it('start then stop then start again works — the whole point of the restart fix', async () => {
    const el = await fixture(html`<workspace-mode></workspace-mode>`);
    const openButton = () => el.shadowRoot.querySelector('.sidebar-footer rbx-button');
    const modal = () => el.shadowRoot.querySelector('add-printer-modal');

    openButton().click();
    await el.updateComplete;
    modal().dispatchEvent(new CustomEvent('close', { bubbles: true, composed: true }));
    await el.updateComplete;

    openButton().click();
    await el.updateComplete;

    expect(calls.map((c) => c.command)).to.deep.equal([
      'startPrinterDiscovery', 'stopPrinterDiscovery', 'startPrinterDiscovery',
    ]);
  });

  it('pairing a Root from the modal calls bridge.pairRoot with the address and PIN', async () => {
    const el = await fixture(html`<workspace-mode></workspace-mode>`);
    el.shadowRoot.querySelector('.sidebar-footer rbx-button').click();
    await el.updateComplete;
    calls = [];

    const modal = el.shadowRoot.querySelector('add-printer-modal');
    modal.dispatchEvent(new CustomEvent('pair-root', {
      detail: { serverAddress: '192.168.1.42', pin: '1234' },
      bubbles: true, composed: true,
    }));
    await el.updateComplete;

    expect(calls).to.deep.equal([
      { command: 'pairRoot', payload: { serverAddress: '192.168.1.42', pin: '1234' } },
    ]);
  });

  it('a failed write surfaces its error in the modal without closing it', async () => {
    installMock({ code: 404, message: 'Unknown Root: 10.0.0.9' });
    const el = await fixture(html`<workspace-mode></workspace-mode>`);
    el._addPrinterOpen = true;
    await el.updateComplete;

    const modal = el.shadowRoot.querySelector('add-printer-modal');
    modal.dispatchEvent(new CustomEvent('pair-root', {
      detail: { serverAddress: '10.0.0.9', pin: '0000' },
      bubbles: true, composed: true,
    }));
    // #onPairRoot is async — dispatchEvent() returning doesn't mean its catch block has run yet.
    await new Promise((r) => setTimeout(r, 0));
    await el.updateComplete;

    expect(modal.open).to.equal(true);
    expect(modal.errorMessage).to.equal('Unknown Root: 10.0.0.9');
  });

});
