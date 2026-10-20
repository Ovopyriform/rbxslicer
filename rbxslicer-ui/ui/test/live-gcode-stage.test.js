/**
 * live-gcode-stage behavioural tests (Rule TE-1): the Monitor's stage while a print this app
 * started runs — the Preview viewport driven by the pushed job, with a read-only layer rail and no
 * controls. The bridge is mocked via window.javaCall (Rule TE-2).
 *
 * Run: cd ui && npm test
 */

import { html, fixture, expect } from '@open-wc/testing';

let calls = [];
let previewFails = null;

const PREVIEW = {
  slicedAt: 'one',
  extrusionsUrl: 'app://print-job-preview/0001/extrusions?rev=1234567890123456',
  travelsUrl: 'app://print-job-preview/0001/travels?rev=1234567890123456',
  timelineUrl: 'app://print-job-preview/0001/timeline?rev=1234567890123456',
  predictedDuration: 600, duration: 600, toolChanges: 0, speed: { min: 20, max: 60 },
  layers: [{ z: 0.3, height: 0.3, extrusionEnd: 1, travelEnd: 1, timeStart: 0, timeEnd: 600, seconds: 600 }],
  waits: [], typeVolumes: [10, 0, 0, 0, 0, 0], nozzles: [], reels: [],
};

window.javaCall = ({ request, onSuccess, onFailure }) => {
  const { command, ...payload } = JSON.parse(request);
  calls.push({ command, payload });
  if (command === 'getPrintJobPreview') {
    if (previewFails) onFailure(404, previewFails);
    else onSuccess(JSON.stringify(PREVIEW));
    return;
  }
  onFailure(500, `unmocked command: ${command}`);
};

import '../src/components/live-gcode-stage.js';

const PRINTER = {
  identity: '0001', name: 'RBX01', model: 'Robox', status: 'printing', reels: [],
  printVolume: { x: 210, y: 150, z: 100 }, buildVolume: { x: 210, y: 150, z: 100 },
};

function job(patch = {}) {
  return {
    jobId: '1234567890123456', phase: 'PRINTING', progress: 1, totalLines: 200, projectName: 'spaceship_base',
    duration: 600, layerCount: 138, startedAt: 0, line: 5, time: 150, layer: 46, z: 9.4, speed: 60.4, gcode: [], ...patch,
  };
}

const settle = () => new Promise((r) => setTimeout(r, 0));

describe('live-gcode-stage', () => {
  beforeEach(() => {
    calls = [];
    previewFails = null;
  });

  it('fetches the job\'s slice once, for its printer, and hands it to the viewport', async () => {
    const el = await fixture(html`<live-gcode-stage .printer=${PRINTER} .printJob=${job()}></live-gcode-stage>`);
    await settle();
    await el.updateComplete;

    expect(calls.filter((c) => c.command === 'getPrintJobPreview')).to.deep.equal([
      { command: 'getPrintJobPreview', payload: { printerId: '0001' } },
    ]);
    expect(el.shadowRoot.querySelector('toolpath-viewport').preview.extrusionsUrl).to.equal(PREVIEW.extrusionsUrl);
  });

  it('does not refetch as the position moves — only a new job fetches again', async () => {
    const el = await fixture(html`<live-gcode-stage .printer=${PRINTER} .printJob=${job()}></live-gcode-stage>`);
    await settle();

    el.printJob = job({ line: 6, time: 160 });
    await el.updateComplete;
    el.printJob = job({ line: 7, time: 170 });
    await el.updateComplete;
    await settle();
    expect(calls.filter((c) => c.command === 'getPrintJobPreview')).to.have.length(1);

    el.printJob = job({ jobId: 'abcdefghijklmnop' });
    await el.updateComplete;
    await settle();
    expect(calls.filter((c) => c.command === 'getPrintJobPreview')).to.have.length(2);
  });

  it('puts the viewport on the print clock the printer\'s line gives, in feature colours, with no travel', async () => {
    const el = await fixture(html`<live-gcode-stage .printer=${PRINTER} .printJob=${job({ time: 321.5, layer: 12 })}></live-gcode-stage>`);
    const viewport = el.shadowRoot.querySelector('toolpath-viewport');

    expect(viewport.time).to.equal(321.5);
    expect(viewport.layer).to.equal(12);
    expect(viewport.colorBy).to.equal('type');
    expect(viewport.showTravel).to.equal(false);
    expect(viewport.printer).to.equal(PRINTER);

    el.printJob = job({ time: 400, layer: 15 });
    await el.updateComplete;
    expect(viewport.time).to.equal(400);
  });

  it('has a read-only layer rail that follows the print, captioned "printing"', async () => {
    const el = await fixture(html`<live-gcode-stage .printer=${PRINTER} .printJob=${job()}></live-gcode-stage>`);
    const rail = el.shadowRoot.querySelector('layer-scrubber');

    expect(rail.readonly).to.equal(true);
    expect(rail.count).to.equal(138);
    expect(rail.value).to.equal(46);
    expect(rail.caption).to.equal('printing');
  });

  it('reads out the layer, height and speed, and says it is following the print', async () => {
    const el = await fixture(html`<live-gcode-stage .printer=${PRINTER} .printJob=${job()}></live-gcode-stage>`);

    expect(el.shadowRoot.querySelector('.chip').textContent).to.contain('Following print');
    const info = el.shadowRoot.querySelector('.info').textContent.replace(/\s+/g, ' ');
    expect(info).to.contain('Layer 47 / 138');
    expect(info).to.contain('Z: 9.40 mm');
    expect(info).to.contain('Speed: 60 mm/s');
  });

  it('has no controls: no buttons, no tool strip, no playback bar', async () => {
    const el = await fixture(html`<live-gcode-stage .printer=${PRINTER} .printJob=${job()}></live-gcode-stage>`);

    expect(el.shadowRoot.querySelectorAll('icon-button, rbx-button, button, toolpath-timeline, input, select')).to.have.length(0);
  });

  it('says so, rather than showing an empty stage, when the slice cannot be fetched', async () => {
    previewFails = 'No print job on 0001';
    const el = await fixture(html`<live-gcode-stage .printer=${PRINTER} .printJob=${job()}></live-gcode-stage>`);
    await settle();
    await el.updateComplete;

    expect(el.shadowRoot.querySelector('.note.error').textContent).to.contain('No print job on 0001');
  });

  it('renders nothing without a job', async () => {
    const el = await fixture(html`<live-gcode-stage .printer=${PRINTER}></live-gcode-stage>`);

    expect(el.shadowRoot.querySelector('toolpath-viewport')).to.equal(null);
    expect(calls).to.deep.equal([]);
  });
});
