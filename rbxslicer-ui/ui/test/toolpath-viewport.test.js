/**
 * toolpath-viewport behavioural tests (Rule TE-1): what the Preview stage draws for a given layer,
 * travel toggle and slice — in a real WebGL context. Bed assets and the two toolpath buffers are
 * stubbed; everything else is the real component and three.js.
 *
 * Run: cd ui && npm test
 */

import { html, fixture, expect, waitUntil } from '@open-wc/testing';
import * as THREE from 'three';
import { OBJLoader } from 'three/addons/loaders/OBJLoader.js';
import '../src/components/toolpath-viewport.js';
import { EXTRUSION_STRIDE } from '../src/components/toolpath-colours.js';

const PRINTER = { identity: '0001', model: 'Robox', printVolume: { x: 210, y: 150, z: 100 }, buildVolume: { x: 210, y: 150, z: 100 } };

/** Three 10 s layers: 2, 2 and 1 extrusions; 1, 2 and 1 travels. */
const PREVIEW = {
  slicedAt: 'one',
  extrusionsUrl: 'app://slice-preview/extrusions?rev=one',
  travelsUrl: 'app://slice-preview/travels?rev=one',
  timelineUrl: 'app://slice-preview/timeline?rev=one',
  speed: { min: 20, max: 60 },
  reels: [{ extruder: 0, colourHex: 'FF0000' }],
  layers: [
    { z: 0.3, height: 0.3, extrusionEnd: 2, travelEnd: 1, timeStart: 0, timeEnd: 10 },
    { z: 0.5, height: 0.2, extrusionEnd: 4, travelEnd: 3, timeStart: 10, timeEnd: 20 },
    { z: 0.7, height: 0.2, extrusionEnd: 5, travelEnd: 4, timeStart: 20, timeEnd: 30 },
  ],
};

/**
 * When each segment runs, local to its layer, extrusions then travels: the extrusions take 1-3 s
 * and (for the first layer's second, and the second layer's) 3-5 s into their layer; the travels
 * are 0-1 s, 0-1 s, 5-6 s and 0-1 s.
 */
const TIMELINE = new Float32Array([1, 3, 3, 5, 1, 3, 3, 5, 1, 3, 0, 1, 0, 1, 5, 6, 0, 1]);

/** `count` extrusions walking along +X, each 20 mm long — and a fat 4 x 3 mm, so a few pixels at the test's zoom, not a hair. */
function extrusionBuffer(count) {
  const data = new Float32Array(count * EXTRUSION_STRIDE);
  for (let i = 0; i < count; i++) {
    data.set([i * 20 + 20, 70, 3, i * 20 + 40, 70, 3, 4, 3, 40, i % 3, 0], i * EXTRUSION_STRIDE);
  }
  return data.buffer;
}

describe('toolpath-viewport', () => {
  let realFetch;
  let realObj;
  let realTexture;
  let fetched;

  before(() => {
    realFetch = window.fetch;
    realObj = OBJLoader.prototype.loadAsync;
    realTexture = THREE.TextureLoader.prototype.loadAsync;
    OBJLoader.prototype.loadAsync = async () => new THREE.Group();
    THREE.TextureLoader.prototype.loadAsync = async () => new THREE.CanvasTexture(document.createElement('canvas'));
  });

  beforeEach(() => {
    fetched = [];
    window.fetch = async (url) => {
      if (!String(url).startsWith('app://slice-preview/')) return realFetch(url);
      fetched.push(String(url));
      if (String(url).includes('/timeline')) return new Response(TIMELINE.buffer.slice(0));
      return String(url).includes('/extrusions') ? new Response(extrusionBuffer(5)) : new Response(new Float32Array(4 * 6).buffer);
    };
  });

  after(() => {
    window.fetch = realFetch;
    OBJLoader.prototype.loadAsync = realObj;
    THREE.TextureLoader.prototype.loadAsync = realTexture;
  });

  async function mounted(props = {}) {
    const el = await fixture(html`<toolpath-viewport style="display:block;width:300px;height:200px"
      .printer=${PRINTER} .preview=${PREVIEW} .layer=${props.layer} .showTravel=${props.showTravel ?? false}
      .colorBy=${props.colorBy ?? 'type'}></toolpath-viewport>`);
    await waitUntil(() => el.drawn.extrusions > 0, 'the toolpath never loaded');
    return el;
  }

  it('draws every extrusion when no layer is asked for', async () => {
    const el = await mounted();
    expect(el.drawn.extrusions).to.equal(5);
  });

  it('draws every layer up to and including the chosen one', async () => {
    const el = await mounted({ layer: 1 });
    expect(el.drawn.extrusions).to.equal(4);

    el.layer = 0;
    await el.updateComplete;
    expect(el.drawn.extrusions).to.equal(2);

    el.layer = 99; // out of range reads as the last layer
    await el.updateComplete;
    expect(el.drawn.extrusions).to.equal(5);
  });

  it('draws only the current layer\'s travel moves, and only while travel is switched on', async () => {
    const el = await mounted({ layer: 1 });
    expect(el.drawn.travels).to.equal(0);

    el.showTravel = true;
    await el.updateComplete;
    expect(el.drawn.travels, 'layer 1 owns travels 1 and 2 (layer 0 ended at 1, layer 1 ends at 3)').to.equal(2);

    el.layer = 0;
    await el.updateComplete;
    expect(el.drawn.travels).to.equal(1);

    el.layer = 2;
    await el.updateComplete;
    expect(el.drawn.travels).to.equal(1);
  });

  /**
   * The canvas's pixels. The component renders on demand and the drawing buffer is cleared once the
   * browser composites, so this must run in the same task as the `await el.updateComplete` that
   * follows the change being checked — never after a `waitUntil` poll.
   */
  function pixels(el) {
    const canvas = el.shadowRoot.querySelector('canvas');
    const copy = document.createElement('canvas');
    copy.width = canvas.width;
    copy.height = canvas.height;
    const context = copy.getContext('2d');
    context.drawImage(canvas, 0, 0);
    return context.getImageData(0, 0, copy.width, copy.height).data;
  }

  /** Pixels that are strongly red: the toolpath in the test's one red reel (the bed outline is not red). */
  function redPixels(el) {
    const data = pixels(el);
    let red = 0;
    for (let i = 0; i < data.length; i += 4) if (data[i] > 150 && data[i + 1] < 60 && data[i + 2] < 60 && data[i + 3] > 200) red++;
    return red;
  }

  it('actually paints the extrusions: the shader compiles, and each added layer covers more pixels', async () => {
    const el = await mounted({ colorBy: 'reel' }); // red, which nothing else in the scene is
    el.layer = 0;
    await el.updateComplete;
    const first = redPixels(el);
    expect(first, 'nothing was painted').to.be.greaterThan(0);

    el.layer = 2;
    await el.updateComplete;
    expect(redPixels(el)).to.be.greaterThan(first);
  });

  it('colours each segment by the chosen mode: the red reel paints red, and "type" does not', async () => {
    const el = await mounted({ colorBy: 'reel', layer: 2 });
    el.layer = 1;
    await el.updateComplete;
    expect(redPixels(el)).to.be.greaterThan(0);

    el.colorBy = 'type'; // the test page has no design tokens, so every type falls back to the same grey
    await el.updateComplete;
    expect(redPixels(el)).to.equal(0);
  });

  it('fetches the two buffers once per slice: re-colouring or a new object for the same slice does not refetch', async () => {
    const el = await mounted();
    expect(fetched).to.have.length(2);

    el.colorBy = 'speed';
    await el.updateComplete;
    el.preview = { ...PREVIEW }; // same slicedAt
    await el.updateComplete;
    expect(fetched).to.have.length(2);
    expect(el.drawn.extrusions).to.equal(5);
  });

  it('fetches again when the project is re-sliced', async () => {
    const el = await mounted();
    el.preview = { ...PREVIEW, slicedAt: 'two', extrusionsUrl: 'app://slice-preview/extrusions?rev=two',
      travelsUrl: 'app://slice-preview/travels?rev=two' };
    await waitUntil(() => fetched.length === 4, 'the re-slice was never fetched');
    await waitUntil(() => el.drawn.extrusions === 5, 'the new toolpath never drew');
  });

  it('fetches again for a different toolpath URL even when the slice is the same one — two printers can print it', async () => {
    const el = await mounted();
    el.preview = { ...PREVIEW, extrusionsUrl: 'app://slice-preview/extrusions?rev=other-printer',
      travelsUrl: 'app://slice-preview/travels?rev=other-printer' }; // slicedAt unchanged
    await waitUntil(() => fetched.length === 4, 'the other URL was never fetched');
  });

  it('clears the toolpath when the slice goes away', async () => {
    const el = await mounted();
    el.preview = null;
    await el.updateComplete;
    expect(el.drawn).to.deep.equal({ extrusions: 0, travels: 0, head: null, growing: false });
  });

  it('shows what went wrong when the toolpath cannot be fetched, instead of an empty bed', async () => {
    window.fetch = async (url) => (String(url).startsWith('app://slice-preview/') ? new Response('', { status: 404 }) : realFetch(url));
    const el = await fixture(html`<toolpath-viewport style="display:block;width:300px;height:200px"
      .printer=${PRINTER} .preview=${PREVIEW}></toolpath-viewport>`);
    await waitUntil(() => el.shadowRoot.querySelector('.note'), 'no error was shown');
    expect(el.shadowRoot.querySelector('.note').textContent).to.contain('HTTP 404');
  });

  describe('playback (time set)', () => {
    /** Mounts the static view, then switches playback on at `time` and waits for the timeline to arrive. */
    async function playing(time, props = {}) {
      const el = await mounted(props);
      el.time = time;
      await waitUntil(() => el.drawn.head !== null, 'the head never appeared');
      await el.updateComplete;
      return el;
    }

    const near = (actual, expected) => expect(actual).to.have.length(3) && actual.forEach((v, i) => expect(v).to.be.closeTo(expected[i], 1e-3));

    it('does not fetch the timeline until playback is asked for, and then only once', async () => {
      const el = await mounted();
      expect(fetched.some((u) => u.includes('/timeline'))).to.equal(false);
      expect(el.drawn.head, 'no head cone in the static view').to.equal(null);

      el.time = 2;
      await waitUntil(() => el.drawn.head !== null);
      el.time = 4;
      el.time = 7;
      await el.updateComplete;
      expect(fetched.filter((u) => u.includes('/timeline'))).to.have.length(1);
    });

    it('grows the extrusion in progress to the head, with nothing finished yet', async () => {
      const el = await playing(2); // layer 0, 2 s in: the first extrusion (x 20 to 40) is half laid
      expect(el.drawn.extrusions).to.equal(0);
      expect(el.drawn.growing).to.equal(true);
      near(el.drawn.head, [30, 70, 3]);
    });

    it('counts finished extrusions and starts the next from where the last ended', async () => {
      const el = await playing(4);
      expect(el.drawn.extrusions).to.equal(1);
      expect(el.drawn.growing).to.equal(true);
      near(el.drawn.head, [50, 70, 3]);
    });

    it('rests the head at the end of the last move while nothing is moving', async () => {
      const el = await playing(7); // layer 0, 7 s in: both done, nothing until the layer ends
      expect(el.drawn.extrusions).to.equal(2);
      expect(el.drawn.growing).to.equal(false);
      near(el.drawn.head, [60, 70, 3]);
    });

    it('plays across layers: the clock decides which layer is drawn, not the layer property', async () => {
      const el = await playing(12, { layer: 0 });
      expect(el.drawn.extrusions).to.equal(2);
      near(el.drawn.head, [70, 70, 3]); // layer 1, 2 s in: its first extrusion (x 60 to 80) half laid

      el.time = 30;
      await el.updateComplete;
      expect(el.drawn.extrusions).to.equal(5);
      near(el.drawn.head, [120, 70, 3]);
    });

    it('draws the travels of the layer being played, up to the clock, only while travel is on', async () => {
      const el = await playing(22, { showTravel: true });
      expect(el.drawn.travels, 'layer 2 owns travel 3, and it ended at 1 s').to.equal(1);

      el.time = 20.5; // the same travel, still running: not drawn until it is done
      await el.updateComplete;
      expect(el.drawn.travels).to.equal(0);
    });

    it('paints more of the extrusion as time passes, and the cone does not tint the reel colour', async () => {
      const el = await playing(1.5, { colorBy: 'reel' });
      el.time = 1.5;
      await el.updateComplete;
      const early = redPixels(el);
      el.time = 2.9;
      await el.updateComplete;
      expect(redPixels(el)).to.be.greaterThan(early);
    });

    it('goes back to the static layer view when time is cleared', async () => {
      const el = await playing(2, { layer: 1 });
      el.time = null;
      await el.updateComplete;
      expect(el.drawn.head).to.equal(null);
      expect(el.drawn.growing).to.equal(false);
      expect(el.drawn.extrusions).to.equal(4);
    });
  });

  it('says so when there is no printer', async () => {
    const el = await fixture(html`<toolpath-viewport style="display:block;width:300px;height:200px"
      .printer=${null} .preview=${null}></toolpath-viewport>`);
    expect(el.shadowRoot.querySelector('.note').textContent).to.contain('No printer selected');
  });
});
