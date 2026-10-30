/**
 * What `<bed-viewport>` tells its host about Copy, and the selection a paste asks it to make
 * (Rule TE-1): `selection-change` carries the one top-level model or group a Copy would take — and
 * `null` for nothing, several picks, or a node inside a group — and `selectModel(index)` selects a
 * top-level model once it is in `.models`, whether the paste answers before or after its push. Bed
 * assets and meshes are stubbed; the component is otherwise real.
 *
 * Run: cd ui && npm test
 */

import { html, fixture, expect } from '@open-wc/testing';
import * as THREE from 'three';
import { OBJLoader } from 'three/addons/loaders/OBJLoader.js';
import '../src/components/bed-viewport.js';

const PRINTER = { identity: '0001', model: 'Robox', printVolume: { x: 210, y: 150, z: 100 }, buildVolume: { x: 210, y: 150, z: 100 } };
const IDENTITY = { x: 0, y: 0, z: 0, xScale: 1, yScale: 1, zScale: 1, rotationTurn: 0, rotationLean: 0, rotationTwist: 0 };

const leaf = (index, url) => ({ index, name: `Model ${index}`, extruder: 0, meshUrl: url, transform: IDENTITY });
const group = (index) => ({
  index, name: 'Pair', transform: IDENTITY,
  parts: [
    { part: 0, name: 'Pair 1', extruder: 0, meshUrl: `app://project-mesh/g${index}a`, transform: IDENTITY },
    { part: 1, name: 'Pair 2', extruder: 0, meshUrl: `app://project-mesh/g${index}b`, transform: IDENTITY },
  ],
});
const LEAF0 = leaf(0, 'app://project-mesh/l0');
const LEAF1 = leaf(1, 'app://project-mesh/l1');
const GROUP2 = group(2);

describe('bed-viewport copy selection', () => {
  let realFetch;
  let realObj;
  let realTexture;

  before(() => {
    realFetch = window.fetch;
    realObj = OBJLoader.prototype.loadAsync;
    realTexture = THREE.TextureLoader.prototype.loadAsync;
    window.fetch = async (url) => (String(url).startsWith('app://project-mesh/') ? new Response(new ArrayBuffer(0)) : realFetch(url));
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
    const announced = [];
    el.addEventListener('selection-change', (e) => announced.push(e.detail.copyIndex));
    return { el, announced };
  }

  it('announces the one top-level model or group selected, and null once nothing is', async () => {
    const { el, announced } = await mounted([LEAF0, LEAF1, GROUP2]);

    el._selected = { index: 1, meshUrl: LEAF1.meshUrl };
    await el.updateComplete;
    el._selected = { index: 2, key: 'group' };
    await el.updateComplete;
    el._selected = null;
    await el.updateComplete;

    expect(announced).to.deep.equal([1, 2, null]);
  });

  it('announces null for a node inside a group, for several picks, and says nothing when nothing changed', async () => {
    const { el, announced } = await mounted([LEAF0, LEAF1, GROUP2]);

    el._selected = { index: 0, meshUrl: LEAF0.meshUrl };
    await el.updateComplete;
    el._selected = { index: 2, path: [0], meshUrl: 'app://project-mesh/g2a' };
    await el.updateComplete;
    el._selected = { index: 2, path: [1], meshUrl: 'app://project-mesh/g2b' }; // still a part: no news
    await el.updateComplete;
    el._selected = { index: 0, meshUrl: LEAF0.meshUrl };
    await el.updateComplete;
    el._picked = [{ index: 0, meshUrl: LEAF0.meshUrl }, { index: 1, meshUrl: LEAF1.meshUrl }];
    el._selected = null;
    await el.updateComplete;

    expect(announced).to.deep.equal([0, null, 0, null]);
  });

  it('selects a model by index at once when it is already on the bed', async () => {
    const { el, announced } = await mounted([LEAF0, LEAF1, GROUP2]);

    el.selectModel(2);
    await el.updateComplete;

    expect(el._selected.index).to.equal(2);
    expect(el._selected.key, 'a group is selected whole').to.be.a('string');
    expect(announced).to.deep.equal([2]);
  });

  it('waits for a model that has not arrived yet, then selects it and drops any picks', async () => {
    const { el, announced } = await mounted([LEAF0, LEAF1]);
    el._picked = [{ index: 0, meshUrl: LEAF0.meshUrl }, { index: 1, meshUrl: LEAF1.meshUrl }];
    el._selected = null;
    await el.updateComplete;

    el.selectModel(2);
    await el.updateComplete;
    expect(el._selected, 'nothing at index 2 yet').to.equal(null);

    el.models = [LEAF0, LEAF1, leaf(2, 'app://project-mesh/l2')];
    await el.updateComplete;

    expect(el._selected).to.deep.equal({ index: 2, meshUrl: 'app://project-mesh/l2' });
    expect(el._picked).to.deep.equal([]);
    expect(announced.at(-1)).to.equal(2);
  });
});
