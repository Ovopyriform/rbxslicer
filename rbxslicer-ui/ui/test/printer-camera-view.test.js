/**
 * printer-camera-view behavioral tests (Rule TE-1).
 *
 * The component owns the camera feed's lifetime (start on mount, stop on unmount) and renders
 * whatever `cameraFrame` notice the shared state holds *for its printer*: the snapshot is an
 * `app://printer-camera/...` image, never data in the notice. The bridge is mocked via
 * window.javaCall (Rule TE-2).
 *
 * Run: cd ui && npm test
 */

import { html, fixture, expect } from '@open-wc/testing';
import { AppStateController } from '../src/state/app-state.js';

let calls = [];
let startFailure = null;

function installMock() {
  window.javaCall = ({ request, onSuccess, onFailure }) => {
    const { command, ...payload } = JSON.parse(request);
    calls.push({ command, payload });
    if (command === 'startCameraFeed' && startFailure) { onFailure(404, startFailure); return; }
    if (command === 'startCameraFeed' || command === 'stopCameraFeed') { onSuccess('{}'); return; }
    onFailure(500, `unmocked command: ${command}`);
  };
}
installMock();

import '../src/components/printer-camera-view.js';

const PRINTER = { identity: 'usb:0001', name: 'RBX01', hasCamera: true };

/** The shared state is module-scoped, so a bare host is enough to read/write it. */
function pushFrame(el, cameraFrame) {
  el.appState.update({ cameraFrame });
  return el.updateComplete;
}

describe('printer-camera-view', () => {
  beforeEach(() => {
    calls = [];
    startFailure = null;
    installMock();
    new AppStateController({ addController() {}, requestUpdate() {} }).update({ cameraFrame: null });
  });

  it('starts the feed when it appears and stops it when it is removed', async () => {
    const el = await fixture(html`<printer-camera-view .printer=${PRINTER}></printer-camera-view>`);

    expect(calls.map((c) => c.command)).to.deep.equal(['startCameraFeed']);

    el.remove();

    expect(calls.map((c) => c.command)).to.deep.equal(['startCameraFeed', 'stopCameraFeed']);
  });

  it('says it is waiting until the first snapshot arrives', async () => {
    const el = await fixture(html`<printer-camera-view .printer=${PRINTER}></printer-camera-view>`);

    expect(el.shadowRoot.querySelector('img')).to.equal(null);
    expect(el.shadowRoot.querySelector('.note').textContent).to.contain('Waiting for the first snapshot');
  });

  it('shows the snapshot from app://printer-camera, keyed by rev, with the identity encoded', async () => {
    const el = await fixture(html`<printer-camera-view .printer=${PRINTER}></printer-camera-view>`);

    await pushFrame(el, { identity: 'usb:0001', rev: 3, capturedAt: Date.UTC(2026, 10, 1, 12, 0, 0) });

    const img = el.shadowRoot.querySelector('img');
    expect(img.getAttribute('src')).to.equal('app://printer-camera/usb%3A0001?rev=3');
    expect(el.shadowRoot.querySelector('.note')).to.equal(null);
    expect(el.shadowRoot.querySelector('.chip.time')).to.not.equal(null);

    await pushFrame(el, { identity: 'usb:0001', rev: 4, capturedAt: Date.UTC(2026, 10, 1, 12, 0, 5) });

    // A new rev is a new URL, so the next snapshot is fetched rather than the cached last one.
    expect(el.shadowRoot.querySelector('img').getAttribute('src')).to.equal('app://printer-camera/usb%3A0001?rev=4');
  });

  it('ignores a snapshot notice for another printer', async () => {
    const el = await fixture(html`<printer-camera-view .printer=${PRINTER}></printer-camera-view>`);

    await pushFrame(el, { identity: '0002', rev: 9, capturedAt: 1 });

    expect(el.shadowRoot.querySelector('img')).to.equal(null);
    expect(el.shadowRoot.querySelector('.note').textContent).to.contain('Waiting');
  });

  it('shows nothing once the feed has been told to clear (cameraFrame: null)', async () => {
    const el = await fixture(html`<printer-camera-view .printer=${PRINTER}></printer-camera-view>`);
    await pushFrame(el, { identity: 'usb:0001', rev: 1, capturedAt: 1 });

    await pushFrame(el, null);

    expect(el.shadowRoot.querySelector('img')).to.equal(null);
  });

  it('keeps the last good snapshot on screen when a later one fails, and says so', async () => {
    const el = await fixture(html`<printer-camera-view .printer=${PRINTER}></printer-camera-view>`);
    await pushFrame(el, { identity: 'usb:0001', rev: 2, capturedAt: 1 });

    await pushFrame(el, { identity: 'usb:0001', rev: 2, capturedAt: 1, error: 'Root refused' });

    expect(el.shadowRoot.querySelector('img').getAttribute('src')).to.contain('rev=2');
    const chip = el.shadowRoot.querySelector('.chip.error');
    expect(chip.textContent).to.contain('Snapshot failed');
    expect(chip.getAttribute('title')).to.equal('Root refused');
  });

  it('shows the error in place of the picture when no snapshot has ever succeeded', async () => {
    const el = await fixture(html`<printer-camera-view .printer=${PRINTER}></printer-camera-view>`);

    await pushFrame(el, { identity: 'usb:0001', error: 'camera gone' });

    expect(el.shadowRoot.querySelector('img')).to.equal(null);
    const note = el.shadowRoot.querySelector('.note');
    expect(note.textContent).to.contain('camera gone');
    expect(note.getAttribute('role')).to.equal('alert');
  });

  it('shows why when the feed could not be started', async () => {
    startFailure = 'No printer selected';

    const el = await fixture(html`<printer-camera-view .printer=${PRINTER}></printer-camera-view>`);
    await new Promise((r) => setTimeout(r, 0));
    await el.updateComplete;

    expect(el.shadowRoot.querySelector('.note').textContent).to.contain('No printer selected');
  });

  it('names the printer in the corner chip', async () => {
    const el = await fixture(html`<printer-camera-view .printer=${PRINTER}></printer-camera-view>`);

    expect(el.shadowRoot.querySelector('.chip.name').textContent).to.contain('RBX01 camera');
  });
});
