/**
 * preview-view behavioural tests (Rule TE-1): the Preview screen asks for the sliced preview when
 * the project has a slice, shows its estimate / legend / reels in the side panel, warns when the
 * slice is out of date, and offers to slice when there is none. The bridge is mocked via
 * window.javaCall (Rule TE-2); the toolpath buffers `<toolpath-viewport>` fetches are stubbed.
 *
 * Run: cd ui && npm test
 */

import { html, fixture, expect, waitUntil } from '@open-wc/testing';
import '../src/components/preview-view.js';

/** Every `getSlicePreview` call, so a test can see how often the screen asked. */
let previewCalls = 0;
/** What `getSlicePreview` answers: a SlicePreview, or `{fail: message}` to reject. */
let previewAnswer;
let realFetch;

function preview(overrides = {}) {
  return {
    slicedAt: 'one',
    extrusionsUrl: 'app://slice-preview/extrusions?rev=one',
    travelsUrl: 'app://slice-preview/travels?rev=one',
    timelineUrl: 'app://slice-preview/timeline?rev=one',
    predictedDuration: 2 * 3600 + 47 * 60,
    duration: 147,
    waits: [{ start: 0, end: 10, kind: 'homing' }, { start: 40, end: 41, kind: 'toolChange' }],
    toolChanges: 214,
    speed: { min: 20, max: 60 },
    layers: [
      { z: 0.3, height: 0.3, extrusionEnd: 1, travelEnd: 1, seconds: 30, timeStart: 0, timeEnd: 30 },
      { z: 0.5, height: 0.2, extrusionEnd: 2, travelEnd: 2, seconds: 72, timeStart: 30, timeEnd: 102 },
      { z: 0.7, height: 0.2, extrusionEnd: 3, travelEnd: 3, seconds: 45, timeStart: 102, timeEnd: 147 },
    ],
    // outer wall, inner wall, infill used; no top/bottom, skirt or support
    typeVolumes: [100, 50, 25, 0, 0, 0],
    // a dual-material head's tool 0 prints through extruder D, tool 1 through E
    nozzles: [{ index: 0, volume: 25, extruder: 1 }, { index: 1, volume: 150, extruder: 0 }],
    reels: [
      { extruder: 0, name: 'PLA Red', colourHex: 'FF0000', volumeMm3: 150, lengthM: 5, grams: 12 },
      { extruder: 1, name: 'PLA Blue', colourHex: '0000FF', volumeMm3: 25, lengthM: 2.14, grams: 9.5 },
    ],
    ...overrides,
  };
}

async function mounted(props = {}) {
  const el = await fixture(html`<preview-view style="display:block;width:700px;height:400px"
    .printer=${null} .sliceStatus=${props.sliceStatus ?? null}
    .sliceBlockedReason=${props.sliceBlockedReason ?? ''}></preview-view>`);
  return el;
}

const clean = (n) => n.textContent.replace(/\s+/g, ' ').trim();
/** Text of `selector` in the view's own shadow tree. */
const text = (el, selector) => [...el.shadowRoot.querySelectorAll(selector)].map(clean);
/** Text of `selector` among a `<side-panel-section>`'s slotted children (they live in the view's tree, not the section's). */
const inSection = (section, selector) => [...section.querySelectorAll(selector)].map(clean);

describe('preview-view', () => {
  before(() => {
    realFetch = window.fetch;
  });

  beforeEach(() => {
    previewCalls = 0;
    previewAnswer = preview();
    window.fetch = async (url) => (String(url).startsWith('app://slice-preview/')
      ? new Response(new Float32Array(0).buffer)
      : realFetch(url));
    window.javaCall = ({ request, onSuccess, onFailure }) => {
      const { command } = JSON.parse(request);
      if (command !== 'getSlicePreview') { onSuccess('{}'); return; }
      previewCalls++;
      if (previewAnswer.fail) onFailure(404, previewAnswer.fail);
      else onSuccess(JSON.stringify(previewAnswer));
    };
  });

  after(() => {
    window.fetch = realFetch;
  });

  describe('with no slice', () => {
    it('says so and offers to slice, without asking the host for a preview', async () => {
      const el = await mounted();
      expect(text(el, '.empty-title')).to.deep.equal(['Not sliced yet']);
      expect(previewCalls).to.equal(0);
      expect(el.shadowRoot.querySelector('layer-scrubber')).to.equal(null);
      expect(el.shadowRoot.querySelector('.side').hasAttribute('inert')).to.equal(true);

      let requested = 0;
      el.addEventListener('slice-request', () => requested++);
      el.shadowRoot.querySelector('.empty rbx-button').click();
      expect(requested).to.equal(1);
    });

    it('disables Slice with the reason when the project cannot be sliced', async () => {
      const el = await mounted({ sliceBlockedReason: 'Add a model first' });
      const button = el.shadowRoot.querySelector('.empty rbx-button');
      expect(button.hasAttribute('disabled')).to.equal(true);
      expect(button.title).to.equal('Add a model first');
    });
  });

  describe('with a slice', () => {
    const FRESH = { slicedAt: 'one', stale: false };

    it('fetches the preview once and opens on the top layer', async () => {
      const el = await mounted({ sliceStatus: FRESH });
      await waitUntil(() => el.shadowRoot.querySelector('layer-scrubber'), 'the preview never loaded');
      expect(previewCalls).to.equal(1);
      const scrubber = el.shadowRoot.querySelector('layer-scrubber');
      expect(scrubber.count).to.equal(3);
      expect(scrubber.value).to.equal(2);
      expect(text(el, '.info')[0]).to.contain('Layer 3 / 3').and.to.contain('Z: 0.70 mm');
      expect(el.shadowRoot.querySelector('.banner')).to.equal(null);
    });

    it('shows the estimate from the slice', async () => {
      const el = await mounted({ sliceStatus: FRESH });
      await waitUntil(() => el.shadowRoot.querySelector('estimate-list'), 'the preview never loaded');
      const rows = el.shadowRoot.querySelector('estimate-list').rows;
      expect(rows).to.deep.equal([
        { label: 'Print time', value: '2h 47m' },
        { label: 'Filament', value: '21.5 g · 7.1 m' },
        { label: 'Total layers', value: '3' },
        { label: 'Time on this layer', value: '45s', total: true },
      ]);
    });

    it('follows the scrubber: the info card and "time on this layer" move to the chosen layer', async () => {
      const el = await mounted({ sliceStatus: FRESH });
      await waitUntil(() => el.shadowRoot.querySelector('layer-scrubber'), 'the preview never loaded');
      el.shadowRoot.querySelector('layer-scrubber').dispatchEvent(
        new CustomEvent('layer-change', { detail: { layer: 1 }, bubbles: true, composed: true }));
      await el.updateComplete;
      expect(text(el, '.info')[0]).to.contain('Layer 2 / 3').and.to.contain('Time at layer: 1m 12s');
      expect(el.shadowRoot.querySelector('estimate-list').rows[3].value).to.equal('1m 12s');
      expect(el.shadowRoot.querySelector('toolpath-viewport').layer).to.equal(1);
    });

    it('is inert while its project is being sliced — the parent shows the progress dialog over it', async () => {
      const el = await mounted({ sliceStatus: FRESH });
      await waitUntil(() => el.shadowRoot.querySelector('layer-scrubber'), 'the preview never loaded');
      expect(el.shadowRoot.querySelector('.canvas').hasAttribute('inert')).to.equal(false);
      expect(el.shadowRoot.querySelector('.side').hasAttribute('inert')).to.equal(false);

      el.slicing = true;
      await el.updateComplete;

      expect(el.shadowRoot.querySelector('.canvas').hasAttribute('inert')).to.equal(true);
      expect(el.shadowRoot.querySelector('.side').hasAttribute('inert')).to.equal(true);
    });

    describe('playback', () => {
      const viewport = (el) => el.shadowRoot.querySelector('toolpath-viewport');
      const timeline = (el) => el.shadowRoot.querySelector('toolpath-timeline');
      const scrubber = (el) => el.shadowRoot.querySelector('layer-scrubber');
      const chooseLayer = (el, layer) => scrubber(el).dispatchEvent(
        new CustomEvent('layer-change', { detail: { layer }, bubbles: true, composed: true }));
      const button = (el, label) => [...el.shadowRoot.querySelectorAll('.tools icon-button')].find((b) => b.label === label);
      /** The timeline bar's own buttons: restart, then play/pause. */
      const bar = (el) => [...timeline(el).shadowRoot.querySelectorAll('icon-button')];
      const fire = (el, name, detail = {}) => timeline(el).dispatchEvent(new CustomEvent(name, { detail, bubbles: true, composed: true }));

      async function loaded() {
        const el = await mounted({ sliceStatus: { slicedAt: 'one', stale: false } });
        await waitUntil(() => scrubber(el), 'the preview never loaded');
        return el;
      }

      async function playbackOn(el) {
        button(el, 'Toolpath playback').click();
        await el.updateComplete;
      }

      it('is off until asked for: no bar, and the viewport shows the layer view', async () => {
        const el = await loaded();
        expect(timeline(el)).to.equal(null);
        expect(viewport(el).time).to.equal(null);
        expect(button(el, 'Toolpath playback').hasAttribute('active')).to.equal(false);
      });

      it('switches on paused at the start of the print when the screen is on its top layer', async () => {
        const el = await loaded();
        await playbackOn(el);

        expect(timeline(el)).to.not.equal(null);
        expect(timeline(el).playing).to.equal(false);
        expect(viewport(el).time).to.equal(0);
        expect(scrubber(el).value, 'the scrubber follows the clock to the first layer').to.equal(0);
        expect(text(el, '.info')[0]).to.contain('Print time: 0:00 / 2:27');
        expect([timeline(el).start, timeline(el).end]).to.deep.equal([0, 30]);
      });

      it('switches on at the start of the layer being looked at, when one was chosen', async () => {
        const el = await loaded();
        chooseLayer(el, 1);
        await el.updateComplete;
        await playbackOn(el);

        expect(viewport(el).time).to.equal(30);
        expect([timeline(el).start, timeline(el).end]).to.deep.equal([30, 102]);
      });

      it('plays: the clock runs, jumping the homing stop, and the layer follows it to the end of the print', async () => {
        const el = await loaded();
        await playbackOn(el);
        fire(el, 'speed-change', { speed: 100 });
        bar(el)[1].click(); // play
        await waitUntil(() => viewport(el).time > 10, 'the clock never started');
        expect(timeline(el).playing).to.equal(true);

        await waitUntil(() => !timeline(el).playing, 'it never reached the end', { timeout: 5000 });
        expect(viewport(el).time).to.equal(147);
        expect(scrubber(el).value).to.equal(2);
      });

      it('pauses where it is', async () => {
        const el = await loaded();
        await playbackOn(el);
        fire(el, 'speed-change', { speed: 1 });
        bar(el)[1].click();
        await waitUntil(() => viewport(el).time > 10, 'the clock never started');
        bar(el)[1].click(); // pause
        await el.updateComplete;
        const paused = viewport(el).time;
        await new Promise((resolve) => setTimeout(resolve, 150));
        expect(viewport(el).time).to.equal(paused);
        expect(timeline(el).playing).to.equal(false);
      });

      it('pauses when its project starts being sliced, so the clock does not run behind the dialog', async () => {
        const el = await loaded();
        await playbackOn(el);
        fire(el, 'speed-change', { speed: 1 });
        bar(el)[1].click();
        await waitUntil(() => viewport(el).time > 10, 'the clock never started');

        el.slicing = true;
        await el.updateComplete;
        await el.updateComplete; // `updated` set `_playing`, which renders once more
        const paused = viewport(el).time;
        await new Promise((resolve) => setTimeout(resolve, 150));

        expect(timeline(el).playing).to.equal(false);
        expect(viewport(el).time).to.equal(paused);
      });

      it('plays the stops out in full when waits are included', async () => {
        const el = await loaded();
        await playbackOn(el);
        fire(el, 'include-waits-change', { value: true });
        fire(el, 'speed-change', { speed: 1 });
        bar(el)[1].click();
        await new Promise((resolve) => setTimeout(resolve, 150));
        expect(viewport(el).time, 'still inside the homing stop, which is not skipped').to.be.lessThan(10);
      });

      it('seeks within the layer when the timeline is dragged', async () => {
        const el = await loaded();
        await playbackOn(el);
        fire(el, 'time-change', { time: 12.5 });
        await el.updateComplete;
        expect(viewport(el).time).to.equal(12.5);
        expect(timeline(el).time).to.equal(12.5);
      });

      it('jumps the clock to the start of the layer picked on the scrubber', async () => {
        const el = await loaded();
        await playbackOn(el);
        chooseLayer(el, 2);
        await el.updateComplete;
        expect(viewport(el).time).to.equal(102);
        expect([timeline(el).start, timeline(el).end]).to.deep.equal([102, 147]);
      });

      it('restarts from the beginning of the print, playing', async () => {
        const el = await loaded();
        await playbackOn(el);
        fire(el, 'time-change', { time: 20 });
        chooseLayer(el, 2);
        await el.updateComplete;
        fire(el, 'speed-change', { speed: 1 });

        bar(el)[0].click();
        await el.updateComplete;
        expect(timeline(el).playing).to.equal(true);
        expect(scrubber(el).value).to.equal(0);
        expect(viewport(el).time).to.be.lessThan(30);
      });

      it('remembers the speed and the include-waits choice for the next time it is switched on', async () => {
        const el = await loaded();
        await playbackOn(el);
        fire(el, 'speed-change', { speed: 25 });
        fire(el, 'include-waits-change', { value: true });
        await playbackOn(el); // off
        await playbackOn(el); // on again
        expect(timeline(el).speed).to.equal(25);
        expect(timeline(el).includeWaits).to.equal(true);
        fire(el, 'speed-change', { speed: 10 }); // put the session defaults back for the other tests
        fire(el, 'include-waits-change', { value: false });
      });

      it('goes back to the layer view when switched off', async () => {
        const el = await loaded();
        await playbackOn(el);
        await playbackOn(el);
        expect(timeline(el)).to.equal(null);
        expect(viewport(el).time).to.equal(null);
      });

      it('ends when the project is re-sliced, since its clock belonged to the old slice', async () => {
        const el = await loaded();
        await playbackOn(el);
        previewAnswer = preview({ slicedAt: 'two' });
        el.sliceStatus = { slicedAt: 'two', stale: false };
        await waitUntil(() => timeline(el) === null, 'playback carried on into the new slice');
        expect(viewport(el).time).to.equal(null);
      });
    });

    it('lists only the feature types the print used in the Type legend, plus travel', async () => {
      const el = await mounted({ sliceStatus: FRESH });
      await waitUntil(() => el.shadowRoot.querySelector('.legend-row'), 'the preview never loaded');
      expect(text(el, '.legend-row')).to.deep.equal(['Outer wall', 'Inner wall', 'Infill', 'Travel move']);
    });

    it('changes the legend with Color by: reels by name, speed by range', async () => {
      const el = await mounted({ sliceStatus: FRESH });
      await waitUntil(() => el.shadowRoot.querySelector('rbx-segmented-control'), 'the preview never loaded');
      const colorBy = (value) => el.shadowRoot.querySelector('rbx-segmented-control')
        .dispatchEvent(new CustomEvent('sc-change', { detail: { value }, bubbles: true, composed: true }));

      colorBy('reel');
      await el.updateComplete;
      expect(text(el, '.legend-row')).to.deep.equal(['PLA Red', 'PLA Blue']);
      expect(el.shadowRoot.querySelector('toolpath-viewport').colorBy).to.equal('reel');

      colorBy('speed');
      await el.updateComplete;
      expect(text(el, '.ramp-labels span')).to.deep.equal(['20 mm/s', '60 mm/s']);

      colorBy('type');
      await el.updateComplete;
    });

    it('splits the print between nozzles only when more than one printed', async () => {
      const el = await mounted({ sliceStatus: FRESH });
      await waitUntil(() => el.shadowRoot.querySelector('estimate-list'), 'the preview never loaded');
      const section = [...el.shadowRoot.querySelectorAll('side-panel-section')].find((s) => s.title === 'Nozzles');
      expect(section, 'two nozzles printed').to.not.equal(undefined);
      expect(inSection(section, '.item')).to.deep.equal(['Nozzle 1 Reel 2 · PLA Blue 14%', 'Nozzle 2 Reel 1 · PLA Red 86%']);
      expect(inSection(section, '.foot')[0]).to.contain('214 across print');

      previewAnswer = preview({ slicedAt: 'two', nozzles: [{ index: 0, volume: 175, extruder: 0 }, { index: 1, volume: 0, extruder: 0 }] });
      el.sliceStatus = { slicedAt: 'two', stale: false };
      await waitUntil(() => ![...el.shadowRoot.querySelectorAll('side-panel-section')].some((s) => s.title === 'Nozzles'),
        'the Nozzles section stayed');
    });

    it('shows the reels the slice used, by name with weight and length', async () => {
      const el = await mounted({ sliceStatus: FRESH });
      await waitUntil(() => el.shadowRoot.querySelector('estimate-list'), 'the preview never loaded');
      const section = [...el.shadowRoot.querySelectorAll('side-panel-section')].find((s) => s.title === 'Reel usage');
      expect(inSection(section, '.item')).to.deep.equal([
        'PLA Red Reel 1 12.0 g · 5.0 m',
        'PLA Blue Reel 2 9.5 g · 2.1 m',
      ]);
    });

    it('warns when the slice is out of date, but keeps showing it, and offers to re-slice', async () => {
      const el = await mounted({ sliceStatus: { slicedAt: 'one', stale: true } });
      await waitUntil(() => el.shadowRoot.querySelector('layer-scrubber'), 'the preview never loaded');
      const banner = el.shadowRoot.querySelector('.banner');
      expect(banner.textContent).to.contain('Out of date');

      let requested = 0;
      el.addEventListener('slice-request', () => requested++);
      banner.querySelector('rbx-button').click();
      expect(requested).to.equal(1);
    });

    it('does not refetch when only staleness changes, but does when it is re-sliced, reopening on the top layer', async () => {
      const el = await mounted({ sliceStatus: FRESH });
      await waitUntil(() => el.shadowRoot.querySelector('layer-scrubber'), 'the preview never loaded');
      el.shadowRoot.querySelector('layer-scrubber').dispatchEvent(
        new CustomEvent('layer-change', { detail: { layer: 0 }, bubbles: true, composed: true }));

      el.sliceStatus = { slicedAt: 'one', stale: true };
      await el.updateComplete;
      expect(previewCalls).to.equal(1);
      expect(el.shadowRoot.querySelector('layer-scrubber').value, 'the chosen layer is kept').to.equal(0);

      previewAnswer = preview({ slicedAt: 'two' });
      el.sliceStatus = { slicedAt: 'two', stale: false };
      await waitUntil(() => previewCalls === 2, 'the re-slice was never fetched');
      await waitUntil(() => el.shadowRoot.querySelector('layer-scrubber').value === 2, 'did not reopen on the top layer');
    });

    it('returns to the empty state when the slice goes away', async () => {
      const el = await mounted({ sliceStatus: FRESH });
      await waitUntil(() => el.shadowRoot.querySelector('layer-scrubber'), 'the preview never loaded');
      el.sliceStatus = null;
      await el.updateComplete;
      expect(el.shadowRoot.querySelector('layer-scrubber')).to.equal(null);
      expect(text(el, '.empty-title')).to.deep.equal(['Not sliced yet']);
    });

    it('shows why the preview could not be loaded, and still offers to slice', async () => {
      previewAnswer = { fail: 'This project has not been sliced' };
      const el = await mounted({ sliceStatus: FRESH });
      await waitUntil(() => el.shadowRoot.querySelector('.error'), 'no error was shown');
      expect(text(el, '.error')).to.deep.equal(['This project has not been sliced']);
      expect(el.shadowRoot.querySelector('.empty rbx-button')).to.not.equal(null);
    });
  });
});
