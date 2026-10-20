/**
 * monitor-idle-mode behavioral tests (Rule TE-1).
 *
 * Focused on the printer-detail push lifecycle (start on mount, stop on unmount, no restart on a
 * printer-prop change — it always follows the panel's own active-printer selection server-side —
 * the bridge is mocked via window.javaCall, Rule TE-2), the centre stage (machine scene, jog dial,
 * lights, status chip; the dial's wedges jog/home and its centre home button homes all), and the right-hand status panel's use of the shared
 * head/temperature/materials sections, including the stale-identity guard against a push that
 * doesn't (yet) name the printer being displayed. The sections' own rendering is covered in
 * printer-sections.test.js.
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
      case 'getPrintJobPreview':
        onSuccess(JSON.stringify({
          slicedAt: 'one', extrusionsUrl: 'app://print-job-preview/0001/extrusions', travelsUrl: 'app://print-job-preview/0001/travels',
          timelineUrl: 'app://print-job-preview/0001/timeline', predictedDuration: 600, duration: 600, toolChanges: 0,
          speed: { min: 20, max: 60 }, layers: [{ z: 0.3, height: 0.3, extrusionEnd: 1, travelEnd: 1, timeStart: 0, timeEnd: 600, seconds: 600 }],
          waits: [], typeVolumes: [10, 0, 0, 0, 0, 0], nozzles: [], reels: [],
        }));
        return;
      case 'stopPrinterDetail':
      case 'setChamberLight':
      case 'setHeadLight':
      case 'homeAll':
      case 'homeAxis':
      case 'jogAxis':
      case 'setHeaterTarget':
      case 'setHeaterOn':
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
  position: { x: 0, y: 0, z: 0 },
};

const PRINTER_1 = {
  identity: '0001', name: 'RBX01', model: 'Robox', status: 'idle', reels: [], head: EMPTY_STATE.head,
  printVolume: { x: 210, y: 150, z: 100 },
};
const PRINTER_2 = { identity: '0002', name: 'RBX02', model: 'Robox', status: 'idle', reels: [], head: EMPTY_STATE.head };

/** Resets the shared AppStateController state before every test — see workspace-mode.test.js's
 *  own copy of this helper for why (module-scoped state persists across tests otherwise). */
function resetAppState() {
  const probe = { addController() {}, requestUpdate() {} };
  new AppStateController(probe).update({
    status: 'idle', version: 0, printers: [], activePrinterId: null, projects: [],
    discovery: { scanning: false, roots: [], discoveredPrinters: [] }, printerState: undefined,
  });
}

/** @returns {ShadowRoot} the shadow root of a shared section inside the page's side panel */
function section(el, tag) {
  return el.shadowRoot.querySelector(tag).shadowRoot;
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

  it('renders the machine scene, jog dial and lights strip over the stage', async () => {
    const el = await fixture(html`<monitor-idle-mode .printer=${PRINTER_1}></monitor-idle-mode>`);
    const stage = el.shadowRoot.querySelector('.stage');

    expect(stage.querySelector('machine-scene')).to.not.equal(null);
    expect(stage.querySelector('axis-gizmo')).to.not.equal(null);
    expect(stage.querySelector('printer-lights')).to.not.equal(null);
  });

  it('labels the stage with the model and a status that follows the printer', async () => {
    const el = await fixture(html`<monitor-idle-mode .printer=${PRINTER_1}></monitor-idle-mode>`);
    expect(el.shadowRoot.querySelector('.chip').textContent).to.include('Robox · Ready');

    el.printer = { ...PRINTER_1, status: 'offline' };
    await el.updateComplete;
    expect(el.shadowRoot.querySelector('.chip').textContent).to.include('No connection');
    expect(el.hasAttribute('offline')).to.equal(true);
  });

  describe('heaters', () => {

    const settle = () => new Promise((r) => setTimeout(r, 0));
    const LIVE_HEATING = {
      identity: '0001', ...EMPTY_STATE,
      nozzle0: { current: 180, target: 215, firstLayerTarget: 0, mode: 'NORMAL' },
    };

    const RESOLVED_HEAD = { present: true, typeCode: 'RBX01-SM', name: 'Single Material', heaterCount: 1, maxTemperatures: [260], compatible: true };

    async function mounted(printer = { ...PRINTER_1, head: RESOLVED_HEAD }) {
      const el = await fixture(html`<monitor-idle-mode .printer=${printer}></monitor-idle-mode>`);
      await settle();
      el.appState.update({ printerState: LIVE_HEATING });
      await el.updateComplete;
      const temps = el.shadowRoot.querySelector('printer-temperatures-section');
      await temps.updateComplete;
      calls = [];
      return { el, temps };
    }
    const card = (temps, name) => [...temps.shadowRoot.querySelectorAll('temp-card')].find((c) => c.name === name);
    const fire = (c, type, detail) => c.dispatchEvent(new CustomEvent(type, { detail, bubbles: true, composed: true }));

    it('sends setHeaterOn off when a heating nozzle is toggled', async () => {
      const { temps } = await mounted();
      fire(card(temps, 'Nozzle 1'), 'heater-toggle', { on: false });
      await settle();

      expect(calls).to.deep.equal([{ command: 'setHeaterOn', payload: { heater: 'nozzle0', on: false } }]);
    });

    it('sends setHeaterTarget when the dial commits a target', async () => {
      const { temps } = await mounted();
      fire(card(temps, 'Bed'), 'target-change', { target: 70 });
      await settle();

      expect(calls).to.deep.equal([{ command: 'setHeaterTarget', payload: { heater: 'bed', target: 70 } }]);
    });

    it('enables the dials only while the printer is idle', async () => {
      const { temps } = await mounted();
      expect(card(temps, 'Bed').adjustable).to.equal(true);
      expect(card(temps, 'Nozzle 1').adjustable).to.equal(true);
      expect(card(temps, 'Nozzle 1').max).to.equal(260);

      const busy = await mounted({ ...PRINTER_1, status: 'busy' });
      expect(card(busy.temps, 'Bed').adjustable).to.equal(false);
      expect(card(busy.temps, 'Bed').disabledReason).to.equal('Printer is busy');

      const offline = await mounted({ ...PRINTER_1, status: 'offline' });
      expect(card(offline.temps, 'Bed').disabledReason).to.equal('Printer is not connected');
    });

    it('sends nothing while the printer is busy, even if an event slips through', async () => {
      const { temps } = await mounted({ ...PRINTER_1, status: 'busy' });
      fire(card(temps, 'Bed'), 'target-change', { target: 70 });
      await settle();

      expect(calls).to.deep.equal([]);
    });

    it('shows the host\'s refusal under the temperatures and applies nothing locally', async () => {
      const { el, temps } = await mounted();
      installMock({ code: 409, message: 'No target to heat to — set a target first' });
      fire(card(temps, 'Nozzle 1'), 'heater-toggle', { on: false });
      await settle();
      await el.updateComplete;
      await temps.updateComplete;

      expect(temps.shadowRoot.querySelector('.error').textContent).to.include('set a target first');
      expect(card(temps, 'Nozzle 1').heaterOn).to.equal(true); // still heating: the refusal changed nothing
    });

  });

  describe('lights', () => {

    async function mounted(printer = PRINTER_1) {
      const el = await fixture(html`<monitor-idle-mode .printer=${printer}></monitor-idle-mode>`);
      await new Promise((r) => setTimeout(r, 0));
      calls = [];
      return el;
    }
    const lightsOf = (el) => el.shadowRoot.querySelector('printer-lights');
    const settle = () => new Promise((r) => setTimeout(r, 0));

    it('sends setChamberLight with daylight when the Daylight pill is pressed', async () => {
      const el = await mounted();
      lightsOf(el).shadowRoot.querySelector('.daylight').click();
      await settle();

      expect(calls).to.deep.equal([{ command: 'setChamberLight', payload: { on: true, daylight: true } }]);
    });

    it('sends setChamberLight off (never daylight) when the chamber toggle is switched', async () => {
      const el = await mounted();
      el.appState.update({ printerState: { identity: '0001', ...EMPTY_STATE, lights: { chamber: true, daylight: true, head: false } } });
      await el.updateComplete;
      calls = [];

      const toggle = lightsOf(el).shadowRoot.querySelector('rbx-toggle[label="Chamber light"]');
      toggle.shadowRoot.querySelector('.track').click();
      await settle();

      expect(calls).to.deep.equal([{ command: 'setChamberLight', payload: { on: false, daylight: false } }]);
    });

    it('sends setHeadLight when the head toggle is switched', async () => {
      const el = await mounted();
      lightsOf(el).shadowRoot.querySelector('rbx-toggle[label="Print head light"]').shadowRoot.querySelector('.track').click();
      await settle();

      expect(calls).to.deep.equal([{ command: 'setHeadLight', payload: { on: true } }]);
    });

    it('shows the pushed light state, and assumes chamber on / head off while it is unknown', async () => {
      const el = await mounted();
      expect(lightsOf(el).lights).to.equal(null);
      const toggleOf = (label) => lightsOf(el).shadowRoot.querySelector(`rbx-toggle[label="${label}"]`);
      expect(toggleOf('Chamber light').checked).to.equal(true);
      expect(toggleOf('Print head light').checked).to.equal(false);

      el.appState.update({ printerState: { identity: '0001', ...EMPTY_STATE, lights: { chamber: true, daylight: false, head: true } } });
      await el.updateComplete;

      expect(lightsOf(el).lights).to.deep.equal({ chamber: true, daylight: false, head: true });
    });

    it('does not flip a toggle itself — only the pushed state does', async () => {
      const el = await mounted();
      const toggle = lightsOf(el).shadowRoot.querySelector('rbx-toggle[label="Print head light"]');
      toggle.shadowRoot.querySelector('.track').click();
      await settle();
      await lightsOf(el).updateComplete;

      expect(toggle.checked).to.equal(false);
    });

    it('surfaces a failed command under the strip instead of swallowing it', async () => {
      installMock({ code: 409, message: 'Printer is not connected: 0001' });
      const el = await mounted();
      lightsOf(el).shadowRoot.querySelector('rbx-toggle[label="Print head light"]').shadowRoot.querySelector('.track').click();
      await settle();
      await settle();
      await lightsOf(el).updateComplete;

      expect(lightsOf(el).error).to.include('not connected');
      expect(lightsOf(el).shadowRoot.querySelector('.error').textContent).to.include('not connected');
    });

    it('locks every control while the printer is offline', async () => {
      const el = await mounted({ ...PRINTER_1, status: 'offline' });
      const lights = lightsOf(el);
      await lights.updateComplete;

      expect(lights.disabled).to.equal(true);
      expect(lights.shadowRoot.querySelector('.daylight').disabled).to.equal(true);
      expect([...lights.shadowRoot.querySelectorAll('rbx-toggle')].every((t) => t.disabled)).to.equal(true);
    });

  });

  describe('jog dial', () => {

    const gizmoOf = (el) => el.shadowRoot.querySelector('axis-gizmo');
    const homeOf = (el) => gizmoOf(el).shadowRoot.querySelector('.home');
    const settle = () => new Promise((r) => setTimeout(r, 0));

    async function mounted(printer = PRINTER_1) {
      const el = await fixture(html`<monitor-idle-mode .printer=${printer}></monitor-idle-mode>`);
      await settle();
      calls = [];
      return el;
    }

    const armOf = (el, axis) => gizmoOf(el).shadowRoot.querySelector(`.arm[data-axis="${axis}"]`);

    const RAY_DEG = { x: 30, y: 150, z: -90 };

    /** Presses a wedge and drags `dialPx` (dial px, signed) along its own ray, then releases — or
     *  cancels the pointer instead when `cancel` is set. */
    function drag(el, axis, dialPx, { cancel = false } = {}) {
      const svg = gizmoOf(el).shadowRoot.querySelector('svg');
      const sc = svg.getBoundingClientRect().width / 240 || 1;
      const t = (RAY_DEG[axis] * Math.PI) / 180;
      const init = (x, y) => ({ clientX: x, clientY: y, button: 0, bubbles: true, composed: true });
      armOf(el, axis).dispatchEvent(new PointerEvent('pointerdown', init(200, 200)));
      const x = 200 + Math.cos(t) * dialPx * sc;
      const y = 200 + Math.sin(t) * dialPx * sc;
      window.dispatchEvent(new PointerEvent('pointermove', init(x, y)));
      window.dispatchEvent(new PointerEvent(cancel ? 'pointercancel' : 'pointerup', init(x, y)));
    }

    it('homes just that axis when an axis wedge is clicked on an idle printer', async () => {
      const el = await mounted();

      for (const axis of ['x', 'y', 'z']) {
        drag(el, axis, 0);
        await settle();
      }

      expect(calls).to.deep.equal([
        { command: 'homeAxis', payload: { axis: 'x' } },
        { command: 'homeAxis', payload: { axis: 'y' } },
        { command: 'homeAxis', payload: { axis: 'z' } },
      ]);
    });

    it('homes an axis on Enter and Space too — the wedges are keyboard reachable', async () => {
      const el = await mounted();

      for (const key of ['Enter', ' ']) {
        armOf(el, 'z').dispatchEvent(new KeyboardEvent('keydown', { key, bubbles: true }));
        await settle();
      }
      armOf(el, 'z').dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowUp', bubbles: true }));
      await settle();

      // Enter/Space home; ArrowUp is a jog, not a home
      expect(calls.map((c) => c.command)).to.deep.equal(['homeAxis', 'homeAxis', 'jogAxis']);
    });

    it('ignores a second axis click while the first home is still in flight', async () => {
      const el = await mounted();

      drag(el, 'x', 0);
      drag(el, 'z', 30);
      armOf(el, 'y').dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowUp', bubbles: true }));
      await settle();

      expect(calls).to.deep.equal([{ command: 'homeAxis', payload: { axis: 'x' } }]);
    });

    it('does not home an axis while the printer is not idle', async () => {
      for (const status of ['busy', 'printing', 'heating', 'paused', 'offline']) {
        const el = await mounted({ ...PRINTER_1, status });
        await gizmoOf(el).updateComplete;

        expect(armOf(el, 'x').getAttribute('aria-disabled'), status).to.equal('true');
        drag(el, 'x', 0);
        drag(el, 'x', 40);
        armOf(el, 'x').dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowUp', bubbles: true }));
        await settle();
        expect(calls, status).to.deep.equal([]);
      }
    });

    it('surfaces a failed axis home instead of swallowing it', async () => {
      installMock({ code: 409, message: 'Printer is not idle: 0001' });
      const el = await mounted();

      drag(el, 'y', 0);
      await settle();
      await settle();
      await el.updateComplete;

      expect(el.shadowRoot.querySelector('.motion-error').textContent).to.include('not idle');
    });

    describe('jogging', () => {
      it('jogs by the band the drag reaches — 10 mm per band, up to 50', async () => {
        const el = await mounted();

        for (const [px, mm] of [[20, 10], [40, 20], [60, 30], [80, 40], [100, 50], [400, 50]]) {
          drag(el, 'x', px);
          await settle();
          expect(calls.pop(), `${px}px`).to.deep.equal({ command: 'jogAxis', payload: { axis: 'x', distance: mm } });
        }
      });

      it('jogs negative when dragged back through the centre', async () => {
        const el = await mounted();

        drag(el, 'z', -40);
        await settle();

        expect(calls).to.deep.equal([{ command: 'jogAxis', payload: { axis: 'z', distance: -20 } }]);
      });

      it('homes instead of jogging when released inside the grab zone', async () => {
        const el = await mounted();

        drag(el, 'y', 10);
        drag(el, 'y', -10);
        await settle();

        expect(calls).to.deep.equal([{ command: 'homeAxis', payload: { axis: 'y' } }]);
      });

      it('sends nothing when the pointer is cancelled mid-drag', async () => {
        const el = await mounted();

        drag(el, 'x', 60, { cancel: true });
        await settle();

        expect(calls).to.deep.equal([]);
        expect(gizmoOf(el).shadowRoot.querySelector('.guide')).to.equal(null);
      });

      it('shows the guide and the step while dragging, and clears them on release', async () => {
        const el = await mounted();
        const gizmo = gizmoOf(el);
        const svg = gizmo.shadowRoot.querySelector('svg');
        const sc = svg.getBoundingClientRect().width / 240 || 1;
        const init = (x, y) => ({ clientX: x, clientY: y, button: 0, bubbles: true, composed: true });

        armOf(el, 'z').dispatchEvent(new PointerEvent('pointerdown', init(200, 200)));
        window.dispatchEvent(new PointerEvent('pointermove', init(200, 200 - 40 * sc)));
        await gizmo.updateComplete;

        expect(gizmo.shadowRoot.querySelector('.guide')).to.not.equal(null);
        expect(gizmo.shadowRoot.querySelector('.readout').textContent).to.equal('20 mm');

        window.dispatchEvent(new PointerEvent('pointerup', init(200, 200 - 40 * sc)));
        await gizmo.updateComplete;
        expect(gizmo.shadowRoot.querySelector('.guide')).to.equal(null);
        expect(gizmo.shadowRoot.querySelector('.readout')).to.equal(null);
      });

      it('steps 10 mm with the arrow keys, either direction', async () => {
        const el = await mounted();

        for (const key of ['ArrowUp', 'ArrowRight', 'ArrowDown', 'ArrowLeft']) {
          armOf(el, 'x').dispatchEvent(new KeyboardEvent('keydown', { key, bubbles: true }));
          await settle();
        }

        expect(calls.map((c) => c.payload.distance)).to.deep.equal([10, 10, -10, -10]);
      });

      it('ignores a second jog while the first is still in flight', async () => {
        const el = await mounted();

        drag(el, 'x', 20);
        drag(el, 'y', 20);
        await settle();

        expect(calls).to.deep.equal([{ command: 'jogAxis', payload: { axis: 'x', distance: 10 } }]);
      });

      it('surfaces a failed jog under the stage instead of swallowing it', async () => {
        installMock({ code: 409, message: 'Printer is not idle: 0001' });
        const el = await mounted();

        drag(el, 'x', 20);
        await settle();
        await settle();
        await el.updateComplete;

        expect(el.shadowRoot.querySelector('.motion-error').textContent).to.include('not idle');
      });

      it("hands the printer's print volume to the machine scene, which sizes the head's travel", async () => {
        const el = await mounted();

        expect(el.shadowRoot.querySelector('machine-scene').printer.printVolume).to.deep.equal({ x: 210, y: 150, z: 100 });
      });

      it('hands the pushed head position to the machine scene, and follows each new push', async () => {
        const el = await mounted();
        // the detail startPrinterDetail answered with already carries one
        expect(el.shadowRoot.querySelector('machine-scene').position).to.deep.equal({ x: 0, y: 0, z: 0 });

        new AppStateController({ addController() {}, requestUpdate() {} }).update({
          printerState: { identity: '0001', ...EMPTY_STATE, position: { x: 42, y: 7, z: 12 } },
        });
        await el.updateComplete;

        expect(el.shadowRoot.querySelector('machine-scene').position).to.deep.equal({ x: 42, y: 7, z: 12 });
      });

      it('follows each position report while the printer is busy, so a move is drawn as it happens', async () => {
        const el = await mounted();
        const scene = () => el.shadowRoot.querySelector('machine-scene');
        const push = (position) => new AppStateController({ addController() {}, requestUpdate() {} }).update({
          printerState: { identity: '0001', ...EMPTY_STATE, position },
        });

        el.printer = { ...PRINTER_1, status: 'busy' };
        push({ x: 10, y: 0, z: 0 });
        await el.updateComplete;
        expect(scene().position).to.deep.equal({ x: 10, y: 0, z: 0 });

        push({ x: 25, y: 0, z: 0 });
        await el.updateComplete;
        expect(scene().position).to.deep.equal({ x: 25, y: 0, z: 0 });
      });
    });

    it('sends homeAll when the centre home button is clicked on an idle printer', async () => {
      const el = await mounted();

      homeOf(el).dispatchEvent(new Event('click', { bubbles: true }));
      await settle();

      expect(calls).to.deep.equal([{ command: 'homeAll', payload: {} }]);
    });

    it('sends homeAll on Enter and Space too — the home button is keyboard reachable', async () => {
      const el = await mounted();

      for (const key of ['Enter', ' ']) {
        homeOf(el).dispatchEvent(new KeyboardEvent('keydown', { key, bubbles: true }));
        await settle();
      }

      expect(calls.map((c) => c.command)).to.deep.equal(['homeAll', 'homeAll']);
    });

    it('is disabled, and sends nothing, while the printer is not idle', async () => {
      for (const status of ['busy', 'printing', 'heating', 'paused']) {
        const el = await mounted({ ...PRINTER_1, status });
        await gizmoOf(el).updateComplete;

        expect(gizmoOf(el).disabled, status).to.equal(true);
        homeOf(el).dispatchEvent(new Event('click', { bubbles: true }));
        await settle();
        expect(calls, status).to.deep.equal([]);
      }
    });

    it('is disabled with a reason while the printer is offline', async () => {
      const el = await mounted({ ...PRINTER_1, status: 'offline' });
      await gizmoOf(el).updateComplete;

      expect(gizmoOf(el).disabled).to.equal(true);
      expect(homeOf(el).querySelector('title').textContent).to.include('not connected');
    });

    it('surfaces a failed homeAll instead of swallowing it', async () => {
      installMock({ code: 409, message: 'Printer is not idle: 0001' });
      const el = await mounted();

      homeOf(el).dispatchEvent(new Event('click', { bubbles: true }));
      await settle();
      await settle();
      await el.updateComplete;

      expect(el.shadowRoot.querySelector('.motion-error').textContent).to.include('not idle');
    });

  });

  it('uses the shared head, temperatures and materials sections, in the design order', async () => {
    const el = await fixture(html`<monitor-idle-mode .printer=${PRINTER_1}></monitor-idle-mode>`);
    const tags = [...el.shadowRoot.querySelector('.side-panel').children].map((c) => c.localName);
    expect(tags).to.deep.equal(['printer-head-section', 'printer-temperatures-section', 'printer-materials-section']);
  });

  it('passes the chamber fan state through to the head card once detail arrives', async () => {
    const printer = { ...PRINTER_1, head: { present: true, typeCode: 'RBX01-DM', name: 'Dual Material', heaterCount: 2, compatible: true } };
    const el = await fixture(html`<monitor-idle-mode .printer=${printer}></monitor-idle-mode>`);
    el.appState.update({
      printerState: { identity: '0001', ...EMPTY_STATE, ambient: { current: 24, target: 0, fanOn: true } },
    });
    await el.updateComplete;
    const sec = section(el, 'printer-head-section');
    await el.shadowRoot.querySelector('printer-head-section').updateComplete;

    expect(sec.querySelector('head-card [slot="detail"]').textContent).to.include('Fan On');
  });

  it('reads temperatures off the pushed detail', async () => {
    const el = await fixture(html`<monitor-idle-mode .printer=${PRINTER_1}></monitor-idle-mode>`);
    el.appState.update({
      printerState: {
        identity: '0001', ...EMPTY_STATE,
        nozzle0: { current: 180, target: 215, mode: 'NORMAL' },
        bed: { current: 22, target: 0, mode: 'OFF' },
      },
    });
    await el.updateComplete;
    const temps = el.shadowRoot.querySelector('printer-temperatures-section');
    await temps.updateComplete;

    const cards = [...temps.shadowRoot.querySelectorAll('temp-card')];
    expect(cards.find((c) => c.name === 'Nozzle 1').value).to.equal(180);
    expect(cards.find((c) => c.name === 'Nozzle 1').targetTemp).to.equal(215);
    expect(cards.find((c) => c.name === 'Bed').heaterOn).to.equal(false);
  });

  describe('while a print this app started is running', () => {
    const RUNNING = {
      jobId: '1234567890123456', phase: 'PRINTING', progress: 1, totalLines: 200, projectName: 'spaceship_base',
      duration: 600, layerCount: 10, startedAt: Date.now(), line: 41, time: 150, layer: 2, z: 0.9, speed: 30,
      gcode: [{ line: 40, text: 'G1 X1' }, { line: 41, text: 'G1 X2' }, { line: 42, text: 'G1 X3' }],
    };
    const PRINTING = { ...PRINTER_1, status: 'printing' };

    it('swaps the machine for the live stage and the gcode log it follows', async () => {
      const el = await fixture(html`<monitor-idle-mode .printer=${PRINTING} .printJob=${RUNNING}></monitor-idle-mode>`);
      const centre = el.shadowRoot.querySelector('.centre');

      expect(centre.querySelector('live-gcode-stage').printJob).to.equal(RUNNING);
      const log = centre.querySelector('live-gcode-log');
      expect(log.lines).to.equal(RUNNING.gcode);
      expect(log.current).to.equal(41);
      expect(el.shadowRoot.querySelector('machine-scene')).to.equal(null);
      expect(el.shadowRoot.querySelector('axis-gizmo')).to.equal(null);
      expect(el.shadowRoot.querySelector('printer-lights')).to.equal(null);
    });

    it('puts the job card first in the panel, above the shared head / temperature / material sections', async () => {
      const el = await fixture(html`<monitor-idle-mode .printer=${PRINTING} .printJob=${RUNNING}></monitor-idle-mode>`);
      const panel = [...el.shadowRoot.querySelector('.side-panel').children].map((c) => c.localName);

      expect(panel).to.deep.equal(['print-job-card', 'printer-head-section', 'printer-temperatures-section',
        'printer-materials-section']);
      expect(el.shadowRoot.querySelector('print-job-card').printJob).to.equal(RUNNING);
    });

    it('follows each new position pushed to it', async () => {
      const el = await fixture(html`<monitor-idle-mode .printer=${PRINTING} .printJob=${RUNNING}></monitor-idle-mode>`);

      el.printJob = { ...RUNNING, line: 42 };
      await el.updateComplete;

      expect(el.shadowRoot.querySelector('live-gcode-log').current).to.equal(42);
    });

    it('keeps the idle machine for a job still on its way to the printer', async () => {
      const el = await fixture(html`<monitor-idle-mode .printer=${PRINTER_1}
        .printJob=${{ ...RUNNING, phase: 'TRANSFERRING', progress: 0.3 }}></monitor-idle-mode>`);

      expect(el.shadowRoot.querySelector('machine-scene')).to.not.equal(null);
      expect(el.shadowRoot.querySelector('live-gcode-stage')).to.equal(null);
      expect(el.shadowRoot.querySelector('print-job-card')).to.equal(null);
    });

    it('keeps the idle machine for a print this app did not start (no entry)', async () => {
      const el = await fixture(html`<monitor-idle-mode .printer=${PRINTING}></monitor-idle-mode>`);

      expect(el.shadowRoot.querySelector('machine-scene')).to.not.equal(null);
      expect(el.shadowRoot.querySelector('live-gcode-stage')).to.equal(null);
    });

    it('goes back to the machine when the job ends', async () => {
      const el = await fixture(html`<monitor-idle-mode .printer=${PRINTING} .printJob=${RUNNING}></monitor-idle-mode>`);

      el.printJob = null;
      el.printer = PRINTER_1;
      await el.updateComplete;

      expect(el.shadowRoot.querySelector('machine-scene')).to.not.equal(null);
      expect(el.shadowRoot.querySelector('live-gcode-stage')).to.equal(null);
    });
  });

  it('ignores a pushed printerState for a different printer (stale-identity guard)', async () => {
    const el = await fixture(html`<monitor-idle-mode .printer=${PRINTER_1}></monitor-idle-mode>`);
    el.appState.update({
      printerState: {
        identity: '0002', ...EMPTY_STATE,
        nozzle0: { current: 180, target: 215, mode: 'NORMAL' },
      },
    });
    await el.updateComplete;
    const temps = el.shadowRoot.querySelector('printer-temperatures-section');
    await temps.updateComplete;

    expect(temps.live).to.equal(null);
    expect([...temps.shadowRoot.querySelectorAll('temp-card')].find((c) => c.name === 'Nozzle 1').value).to.equal('—');
  });

});
