/**
 * The centre button on `<bed-viewport>` (Rule TE-1), in a real WebGL context: one click centres the
 * camera on the models (the selected one, else all of them), the next centres it back on the build
 * volume. Observed through what is on screen — whether a model sits under the middle of the
 * canvas — not through camera internals. Bed assets and the mesh are stubbed.
 *
 * Run: cd ui && npm test
 */

import { html, fixture, expect, waitUntil } from '@open-wc/testing';
import * as THREE from 'three';
import { OBJLoader } from 'three/addons/loaders/OBJLoader.js';
import '../src/components/bed-viewport.js';

const PRINTER = { identity: '0001', model: 'Robox', printVolume: { x: 210, y: 150, z: 100 }, buildVolume: { x: 210, y: 150, z: 100 } };
const MESH = 'app://project-mesh/cube';
// A 40 mm cube standing on the bed near its front-left corner — well away from the bed's middle.
const NEAR_CORNER = { index: 0, name: 'cube', meshUrl: MESH, extruder: 0, transform: { x: 30, y: 25, z: 20 } };
const FAR_CORNER = { index: 1, name: 'cube 2', meshUrl: MESH, extruder: 0, transform: { x: 180, y: 125, z: 20 } };

function cubeBytes() {
  const c = [[-20, -20, -20], [20, -20, -20], [20, 20, -20], [-20, 20, -20], [-20, -20, 20], [20, -20, 20], [20, 20, 20], [-20, 20, 20]];
  const quads = [[0, 3, 2, 1], [4, 5, 6, 7], [0, 1, 5, 4], [2, 3, 7, 6], [1, 2, 6, 5], [3, 0, 4, 7]];
  const out = [];
  for (const [a, b, d, e] of quads) out.push(...c[a], ...c[b], ...c[d], ...c[a], ...c[d], ...c[e]);
  return new Float32Array(out).buffer;
}

describe('bed-viewport centre button', function () {
  this.timeout(30000);
  let realFetch;
  let realObj;
  let realTexture;

  before(() => {
    realFetch = window.fetch;
    realObj = OBJLoader.prototype.loadAsync;
    realTexture = THREE.TextureLoader.prototype.loadAsync;
    window.fetch = async (url) => (url === MESH ? new Response(cubeBytes()) : realFetch(url));
    OBJLoader.prototype.loadAsync = async () => new THREE.Group();
    THREE.TextureLoader.prototype.loadAsync = async () => new THREE.CanvasTexture(document.createElement('canvas'));
  });

  after(() => {
    window.fetch = realFetch;
    OBJLoader.prototype.loadAsync = realObj;
    THREE.TextureLoader.prototype.loadAsync = realTexture;
  });

  async function mounted(models) {
    const el = await fixture(html`<bed-viewport style="display:block;width:400px;height:300px"
      .printer=${PRINTER} .models=${models}></bed-viewport>`);
    await waitUntil(() => el._state === 'ready', 'the bed never became ready');
    const canvas = el.shadowRoot.querySelector('canvas');
    /** Whether a model is under the middle of the canvas. */
    const modelAtCentre = () => {
      const r = canvas.getBoundingClientRect();
      canvas.dispatchEvent(new PointerEvent('pointermove', {
        clientX: r.left + r.width / 2, clientY: r.top + r.height / 2, buttons: 0, pointerId: 1, bubbles: true, composed: true,
      }));
      return canvas.style.cursor === 'move';
    };
    const button = () => el.shadowRoot.querySelector('icon-button.centre');
    const press = async () => {
      button().click();
      await el.updateComplete;
    };
    return { el, modelAtCentre, button, press };
  }

  it('is disabled with nothing on the bed to centre on', async () => {
    const { button } = await mounted([]);
    expect(button().disabled).to.equal(true);
    expect(button().active ?? false).to.equal(false);
  });

  it('centres on the model, then back on the build volume, on alternate clicks', async () => {
    const { modelAtCentre, button, press } = await mounted([NEAR_CORNER]);
    expect(button().disabled).to.equal(false);
    expect(modelAtCentre(), 'the bed view has the corner model off-centre').to.equal(false);

    await press();
    expect(button().active, 'the toggle shows it is on the model').to.equal(true);
    expect(button().label).to.equal('Centre on build volume');
    await waitUntil(() => modelAtCentre(), 'the model never reached the middle of the view');

    await press();
    expect(button().active).to.equal(false);
    expect(button().label).to.equal('Centre on model');
    expect(modelAtCentre(), 'back on the volume, the corner model is off-centre again').to.equal(false);
  });

  it('centres on the selected model rather than the whole set', async () => {
    const { el, modelAtCentre, press } = await mounted([NEAR_CORNER, FAR_CORNER]);
    expect(modelAtCentre(), 'the middle of the bed is bare').to.equal(false);
    el._selected = { index: 1, meshUrl: MESH };
    await el.updateComplete;
    await press();
    await waitUntil(() => modelAtCentre(), 'the selected model never reached the middle of the view');
  });
});
