/**
 * `<bed-viewport>` remembers each project's camera view (Rule TE-1), in a real WebGL context:
 * switching `projectKey` puts the camera back where that project left it, and a project never
 * viewed gets the default framing of the bed. Session-only — the view survives the viewport being
 * unmounted (Prepare → Preview → Prepare) but is never sent anywhere. Observed through what is on
 * screen — whether a model sits under the middle of the canvas — not through camera internals.
 * Bed assets and the mesh are stubbed.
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

describe('bed-viewport per-project camera view', function () {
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

  let counter = 0;
  /** A fresh pair of project ids per test — the remembered views are module-level and outlive an element. */
  const ids = () => { counter += 1; return [`a${counter}`, `b${counter}`]; };

  async function mounted(projectKey) {
    const el = await fixture(html`<bed-viewport style="display:block;width:400px;height:300px"
      .printer=${PRINTER} .models=${[NEAR_CORNER]} .projectKey=${projectKey}></bed-viewport>`);
    await waitUntil(() => el._state === 'ready', 'the bed never became ready');
    const canvas = el.shadowRoot.querySelector('canvas');
    const modelAtCentre = () => {
      const r = canvas.getBoundingClientRect();
      canvas.dispatchEvent(new PointerEvent('pointermove', {
        clientX: r.left + r.width / 2, clientY: r.top + r.height / 2, buttons: 0, pointerId: 1, bubbles: true, composed: true,
      }));
      return canvas.style.cursor === 'move';
    };
    const centre = async () => {
      el.shadowRoot.querySelector('icon-button.centre').click();
      await el.updateComplete;
    };
    const switchTo = async (key) => {
      el.projectKey = key;
      await el.updateComplete;
    };
    return { el, modelAtCentre, centre, switchTo };
  }

  it('puts the camera back where each project left it', async () => {
    const [a, b] = ids();
    const { modelAtCentre, centre, switchTo } = await mounted(a);
    await centre();
    await waitUntil(() => modelAtCentre(), 'project A never centred on its model');

    await switchTo(b);
    expect(modelAtCentre(), 'project B has no view of its own, so it gets the bed framing').to.equal(false);

    await switchTo(a);
    await waitUntil(() => modelAtCentre(), 'project A did not get its centred view back');
  });

  it('keeps one project\'s view out of another\'s', async () => {
    const [a, b] = ids();
    const { el, modelAtCentre, centre, switchTo } = await mounted(a);
    await switchTo(b);
    await centre();
    await waitUntil(() => modelAtCentre(), 'project B never centred');

    await switchTo(a);
    expect(modelAtCentre(), 'project A was never moved off the bed framing').to.equal(false);
    expect(el.shadowRoot.querySelector('icon-button.centre').active ?? false).to.equal(false);
  });

  it('survives the viewport being unmounted and mounted again', async () => {
    const [a] = ids();
    const first = await mounted(a);
    await first.centre();
    await waitUntil(() => first.modelAtCentre(), 'never centred');
    first.el.remove();

    const second = await mounted(a);
    await waitUntil(() => second.modelAtCentre(), 'the remounted viewport did not restore the view');
    expect(second.el.shadowRoot.querySelector('icon-button.centre').active).to.equal(true);
  });
});
