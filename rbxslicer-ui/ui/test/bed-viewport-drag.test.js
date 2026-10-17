/**
 * Press-and-drag on a model's body (Rule TE-1): the pointer flow `<bed-viewport>` runs end to end in
 * a real WebGL context — pressing a model selects it and sliding the pointer moves it across the
 * bed (never lifting it), one `model-placement-change` fires on release, and a press that doesn't
 * move changes nothing. Bed assets and the model mesh are stubbed; everything else is the real
 * component, three.js and raycasting.
 *
 * Run: cd ui && npm test
 */

import { html, fixture, expect, waitUntil } from '@open-wc/testing';
import * as THREE from 'three';
import { OBJLoader } from 'three/addons/loaders/OBJLoader.js';
import '../src/components/bed-viewport.js';

const PRINTER = { identity: '0001', model: 'Robox', printVolume: { x: 210, y: 150, z: 100 }, buildVolume: { x: 210, y: 150, z: 100 } };
// A 40 mm cube standing on the bed, centred under the orbit target.
const MODEL = { index: 0, name: 'cube', meshUrl: 'app://project-mesh/cube', extruder: 0, transform: { x: 105, y: 75, z: 20 } };

/** The 12 triangles of a cube of side 40 centred on the origin, as packed float32 triples. */
function cubeBytes() {
  const c = [[-20, -20, -20], [20, -20, -20], [20, 20, -20], [-20, 20, -20], [-20, -20, 20], [20, -20, 20], [20, 20, 20], [-20, 20, 20]];
  const quads = [[0, 3, 2, 1], [4, 5, 6, 7], [0, 1, 5, 4], [2, 3, 7, 6], [1, 2, 6, 5], [3, 0, 4, 7]];
  const out = [];
  for (const [a, b, d, e] of quads) out.push(...c[a], ...c[b], ...c[d], ...c[a], ...c[d], ...c[e]);
  return new Float32Array(out).buffer;
}

describe('bed-viewport body drag', () => {
  let realFetch;
  let realObj;
  let realTexture;

  before(() => {
    realFetch = window.fetch;
    realObj = OBJLoader.prototype.loadAsync;
    realTexture = THREE.TextureLoader.prototype.loadAsync;
    window.fetch = async (url) => (String(url).startsWith('app://project-mesh/')
      ? new Response(cubeBytes())
      : realFetch(url));
    OBJLoader.prototype.loadAsync = async () => new THREE.Group();
    THREE.TextureLoader.prototype.loadAsync = async () => new THREE.CanvasTexture(document.createElement('canvas'));
  });

  after(() => {
    window.fetch = realFetch;
    OBJLoader.prototype.loadAsync = realObj;
    THREE.TextureLoader.prototype.loadAsync = realTexture;
  });

  async function mounted() {
    const el = await fixture(html`<bed-viewport style="display:block;width:800px;height:600px"
      .printer=${PRINTER} .models=${[MODEL]}></bed-viewport>`);
    await waitUntil(() => el._state === 'ready', 'the bed never became ready');
    const canvas = el.shadowRoot.querySelector('canvas');
    const rect = canvas.getBoundingClientRect();
    const at = (dx = 0, dy = 0) => ({
      clientX: rect.left + rect.width / 2 + dx, clientY: rect.top + rect.height / 2 + dy,
      button: 0, pointerId: 1, bubbles: true, composed: true,
    });
    // The cube's mesh arrives asynchronously after the bed: wait until a press at the centre lands on it.
    await waitUntil(() => {
      canvas.dispatchEvent(new PointerEvent('pointerdown', at()));
      const hit = !!el._selected;
      window.dispatchEvent(new PointerEvent('pointerup', at()));
      return hit;
    }, 'the model never became pickable');
    el._selected = null;
    await el.updateComplete;
    return { el, canvas, at };
  }

  it('selects an unselected model on press and slides it along the bed on drag', async () => {
    const { el, canvas, at } = await mounted();
    const placed = [];
    el.addEventListener('model-placement-change', (e) => placed.push(e.detail));

    canvas.dispatchEvent(new PointerEvent('pointerdown', at()));
    expect(el._selected).to.deep.equal({ index: 0, meshUrl: MODEL.meshUrl });
    expect(el._dragging).to.deep.equal({ kind: 'move', axis: 'xy' });

    window.dispatchEvent(new PointerEvent('pointermove', at(50, 30)));
    await el.updateComplete;
    expect(el._dragging, 'selecting the model must not cancel the drag it started').to.not.equal(null);
    canvas.dispatchEvent(new PointerEvent('pointerup', at(50, 30)));
    window.dispatchEvent(new PointerEvent('pointerup', at(50, 30)));

    expect(placed).to.have.length(1);
    const [p] = placed;
    expect(p.index).to.equal(0);
    expect(Math.hypot(p.x - 105, p.y - 75)).to.be.greaterThan(5); // it really moved
    expect(p.z).to.equal(0); // …along the bed only
    expect([p.turn, p.lean, p.twist]).to.deep.equal([0, 0, 0]);
    expect(el._selected).to.not.equal(null);
  });

  it('keeps a model inside the build volume, which a head with a Z reduction makes shorter than the print volume', async () => {
    const { el, canvas, at } = await mounted();
    el.printer = { ...PRINTER, buildVolume: { x: 210, y: 150, z: 96 } }; // a 4 mm Z reduction
    await el.updateComplete;
    canvas.dispatchEvent(new PointerEvent('pointerdown', at()));
    window.dispatchEvent(new PointerEvent('pointerup', at()));
    await el.updateComplete;
    const placed = [];
    el.addEventListener('model-placement-change', (e) => placed.push(e.detail));

    // typed value: raise the 40 mm cube's floor to 90 mm — past the 96 mm limit, inside the 100 mm print volume
    const panel = el.shadowRoot.querySelector('transform-panel');
    panel.dispatchEvent(new CustomEvent('placement-change', { detail: { ...panel.placement, z: 90 }, bubbles: true, composed: true }));

    expect(placed).to.have.length(1);
    expect(placed[0].z).to.equal(56); // 96 - 40, not 100 - 40
  });

  it('only selects when the pointer does not move', async () => {
    const { el, canvas, at } = await mounted();
    const placed = [];
    el.addEventListener('model-placement-change', (e) => placed.push(e.detail));
    canvas.dispatchEvent(new PointerEvent('pointerdown', at()));
    canvas.dispatchEvent(new PointerEvent('pointerup', at()));
    window.dispatchEvent(new PointerEvent('pointerup', at()));
    expect(placed).to.have.length(0);
    expect(el._selected).to.not.equal(null);
    expect(el._dragging).to.equal(null);
  });

  it('abandons the drag on Escape without emitting', async () => {
    const { el, canvas, at } = await mounted();
    const placed = [];
    el.addEventListener('model-placement-change', (e) => placed.push(e.detail));
    canvas.dispatchEvent(new PointerEvent('pointerdown', at()));
    window.dispatchEvent(new PointerEvent('pointermove', at(40, 0)));
    canvas.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true, composed: true }));
    window.dispatchEvent(new PointerEvent('pointerup', at(40, 0)));
    expect(placed).to.have.length(0);
    expect(el._dragging).to.equal(null);
  });

  it('leaves a press on empty bed to orbit and clear the selection', async () => {
    const { el, canvas, at } = await mounted();
    canvas.dispatchEvent(new PointerEvent('pointerdown', at()));
    window.dispatchEvent(new PointerEvent('pointerup', at()));
    expect(el._selected).to.not.equal(null);
    canvas.dispatchEvent(new PointerEvent('pointerdown', at(-350, -250))); // a corner: no model, no handle
    expect(el._dragging).to.equal(null);
    canvas.dispatchEvent(new PointerEvent('pointerup', at(-350, -250)));
    window.dispatchEvent(new PointerEvent('pointerup', at(-350, -250)));
    expect(el._selected).to.equal(null);
  });
});
