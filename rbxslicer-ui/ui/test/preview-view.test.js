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
    predictedDuration: 2 * 3600 + 47 * 60,
    toolChanges: 214,
    speed: { min: 20, max: 60 },
    layers: [
      { z: 0.3, height: 0.3, extrusionEnd: 1, travelEnd: 1, seconds: 30 },
      { z: 0.5, height: 0.2, extrusionEnd: 2, travelEnd: 2, seconds: 72 },
      { z: 0.7, height: 0.2, extrusionEnd: 3, travelEnd: 3, seconds: 45 },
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
