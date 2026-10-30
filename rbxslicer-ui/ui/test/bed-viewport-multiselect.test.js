/**
 * Multi-select and user groups in `<bed-viewport>` (Rule TE-1), in a real WebGL context: Command
 * (Mac) / Control-click adds a model to the selection, the toolbar, handles and panel stand down
 * while the key is held, two or more picks get the group toolbar, and a group made from several
 * models — one holding a split group of its own — is drilled into one level per click. Bed assets
 * and meshes are stubbed; everything else is the real component, three.js and raycasting.
 *
 * Run: cd ui && npm test
 */

import { html, fixture, expect, waitUntil } from '@open-wc/testing';
import * as THREE from 'three';
import { OBJLoader } from 'three/addons/loaders/OBJLoader.js';
import '../src/components/bed-viewport.js';
import { isMacPlatform } from '../src/components/bed-scene.js';

const PRINTER = { identity: '0001', model: 'Robox', printVolume: { x: 210, y: 150, z: 100 }, buildVolume: { x: 210, y: 150, z: 100 } };
const IDENTITY = { x: 0, y: 0, z: 0, xScale: 1, yScale: 1, zScale: 1, rotationTurn: 0, rotationLean: 0, rotationTwist: 0 };

// Three 40 mm cubes on the 210 mm bed, 35 mm apart: world x 10..50, 85..125 and 160..200.
const URL_A = 'app://project-mesh/a';
const URL_B = 'app://project-mesh/b';
const URL_C = 'app://project-mesh/c';
const at = (x) => ({ ...IDENTITY, x, y: 75, z: 20 });
const leaf = (index, name, meshUrl, x) => ({ index, name, extruder: 0, meshUrl, transform: at(x) });
const A = leaf(0, 'A', URL_A, 30);
const B = leaf(1, 'B', URL_B, 105);
const C = leaf(2, 'C', URL_C, 180);

// The same three cubes as one user group holding a split group (A, B) and a loose leaf (C).
const NESTED = {
  index: 0,
  name: 'Group 1',
  transform: at(30),
  parts: [
    {
      part: 0, name: 'Bracket', transform: IDENTITY, parts: [
        { part: 0, name: 'Bracket 1', extruder: 0, meshUrl: URL_A, transform: IDENTITY },
        { part: 1, name: 'Bracket 2', extruder: 0, meshUrl: URL_B, transform: { ...IDENTITY, x: 75 } },
      ],
    },
    { part: 1, name: 'C', extruder: 0, meshUrl: URL_C, transform: { ...IDENTITY, x: 150 } },
  ],
};

const STEP = 12; // px between probes when scanning the canvas — a cube is some 60 px across, and 35 mm of bare bed lies between them
const MAC = isMacPlatform(navigator.platform);
const MODIFIER = MAC ? { metaKey: true } : { ctrlKey: true };
const MODIFIER_KEY = MAC ? 'Meta' : 'Control';

/** The 12 triangles of a cube of side 40 centred on `(cx, 0, 0)`, as packed float32 triples. */
function cubeBytes(cx) {
  const c = [[-20, -20, -20], [20, -20, -20], [20, 20, -20], [-20, 20, -20], [-20, -20, 20], [20, -20, 20], [20, 20, 20], [-20, 20, 20]]
    .map(([x, y, z]) => [x + cx, y, z]);
  const quads = [[0, 3, 2, 1], [4, 5, 6, 7], [0, 1, 5, 4], [2, 3, 7, 6], [1, 2, 6, 5], [3, 0, 4, 7]];
  const out = [];
  for (const [a, b, d, e] of quads) out.push(...c[a], ...c[b], ...c[d], ...c[a], ...c[d], ...c[e]);
  return new Float32Array(out).buffer;
}

/**
 * An interior point of each cube on screen, found by probing a grid with `overModel(p)` (true when
 * the pointer at `p` is over a model) and grouping the hits that touch. The cubes sit diagonally in
 * the camera's view, so they are told apart in two dimensions, not by column.
 */
function findSpots(overModel) {
  const key = (p) => `${p.dx},${p.dy}`;
  const hits = new Map();
  for (let dy = -108; dy <= 108; dy += STEP)
    for (let dx = -192; dx <= 192; dx += STEP) if (overModel({ dx, dy })) hits.set(key({ dx, dy }), { dx, dy });
  const seen = new Set();
  const spots = [];
  for (const [k, start] of hits) {
    if (seen.has(k)) continue;
    seen.add(k);
    const cluster = [];
    const stack = [start];
    while (stack.length) {
      const p = stack.pop();
      cluster.push(p);
      for (const ox of [-1, 0, 1])
        for (const oy of [-1, 0, 1]) {
          const near = hits.get(key({ dx: p.dx + ox * STEP, dy: p.dy + oy * STEP }));
          if (near && !seen.has(key(near))) {
            seen.add(key(near));
            stack.push(near);
          }
        }
    }
    if (cluster.length < 6) continue; // a stray probe, not a cube
    const has = (dx, dy) => hits.has(key({ dx, dy })) && cluster.some((q) => q.dx === dx && q.dy === dy);
    const inside = cluster.filter((p) => has(p.dx - STEP, p.dy) && has(p.dx + STEP, p.dy) && has(p.dx, p.dy - STEP) && has(p.dx, p.dy + STEP));
    const mx = cluster.reduce((sum, p) => sum + p.dx, 0) / cluster.length;
    const my = cluster.reduce((sum, p) => sum + p.dy, 0) / cluster.length;
    spots.push(inside.sort((p, q) => Math.hypot(p.dx - mx, p.dy - my) - Math.hypot(q.dx - mx, q.dy - my))[0]);
  }
  return spots;
}

let flatSpots; // where cubes A, B and C are on screen — see mounted()

describe('bed-viewport multi-select', function () {
  this.timeout(60000);
  let realFetch;
  let realObj;
  let realTexture;

  before(() => {
    realFetch = window.fetch;
    realObj = OBJLoader.prototype.loadAsync;
    realTexture = THREE.TextureLoader.prototype.loadAsync;
    window.fetch = async (url) => {
      if (url === URL_A || url === URL_B || url === URL_C) return new Response(cubeBytes(0));
      return realFetch(url);
    };
    OBJLoader.prototype.loadAsync = async () => new THREE.Group();
    THREE.TextureLoader.prototype.loadAsync = async () => new THREE.CanvasTexture(document.createElement('canvas'));
  });

  after(() => {
    window.fetch = realFetch;
    OBJLoader.prototype.loadAsync = realObj;
    THREE.TextureLoader.prototype.loadAsync = realTexture;
  });

  /** Mounts the viewport on `models` and finds where each of the three cubes is on screen, left to right. */
  async function mounted(models) {
    const el = await fixture(html`<bed-viewport style="display:block;width:600px;height:400px"
      .printer=${PRINTER} .models=${models}></bed-viewport>`);
    await waitUntil(() => el._state === 'ready', 'the bed never became ready');
    const canvas = el.shadowRoot.querySelector('canvas');
    const event = (p, extra = {}) => {
      const rect = canvas.getBoundingClientRect();
      return {
        clientX: rect.left + rect.width / 2 + p.dx, clientY: rect.top + rect.height / 2 + p.dy,
        button: 0, pointerId: 1, bubbles: true, composed: true, ...extra,
      };
    };
    const overModel = (p) => {
      canvas.dispatchEvent(new PointerEvent('pointermove', { ...event(p), buttons: 0 }));
      return canvas.style.cursor === 'move';
    };
    // The view is the same for every test with these models, so the cubes are found once.
    if (!flatSpots) {
      let found = [];
      await waitUntil(() => {
        el._selected = null;
        found = findSpots(overModel);
        return found.length === 3 && found.every(Boolean);
      }, 'the three cubes never became pickable', { timeout: 20000 });
      // Which cube each spot is: a plain click on it says so. Kept as [A, B, C].
      flatSpots = [];
      for (const p of found) {
        el._selected = null;
        canvas.dispatchEvent(new PointerEvent('pointerdown', event(p)));
        canvas.dispatchEvent(new PointerEvent('pointerup', event(p)));
        flatSpots[el._selected.index] = p;
      }
    } else {
      await waitUntil(() => flatSpots.every(overModel), 'the cubes never became pickable', { timeout: 20000 });
    }
    const spots = flatSpots;
    el._selected = null;
    el._picked = [];
    await el.updateComplete;

    /** A press and release at `p` with no movement; `held` is the multi-select key. */
    const click = async (p, held = false) => {
      const extra = held ? MODIFIER : {};
      canvas.dispatchEvent(new PointerEvent('pointerdown', event(p, extra)));
      canvas.dispatchEvent(new PointerEvent('pointerup', event(p, extra)));
      await el.updateComplete;
    };
    const hold = async () => {
      window.dispatchEvent(new KeyboardEvent('keydown', { key: MODIFIER_KEY, ...MODIFIER }));
      await el.updateComplete;
    };
    const release = async () => {
      window.dispatchEvent(new KeyboardEvent('keyup', { key: MODIFIER_KEY }));
      await el.updateComplete;
    };
    const key = async (name) => {
      canvas.dispatchEvent(new KeyboardEvent('keydown', { key: name, bubbles: true, composed: true }));
      await el.updateComplete;
    };
    const $ = (selector) => el.shadowRoot.querySelector(selector);
    return { el, canvas, event, click, hold, release, key, $, spots };
  }

  const indicesOf = (el) => el._picked.map((p) => p.index);

  it('adds a model to the selection with the multi-select key, and takes it out again', async () => {
    const { el, click, spots } = await mounted([A, B, C]);
    const [a, b, c] = spots;

    await click(a); // plain click: one model, as ever
    expect(el._selected).to.deep.equal({ index: 0, meshUrl: URL_A });
    expect(el._picked).to.deep.equal([]);

    await click(b, true);
    expect(el._selected, 'two picks are no longer "the" selection').to.equal(null);
    expect(indicesOf(el)).to.deep.equal([0, 1]);

    await click(c, true);
    expect(indicesOf(el)).to.deep.equal([0, 1, 2]);

    await click(b, true); // a second press takes it out
    expect(indicesOf(el)).to.deep.equal([0, 2]);

    await click(a, true);
    expect(el._picked, 'one left is a plain selection again').to.deep.equal([]);
    expect(el._selected).to.deep.equal({ index: 2, meshUrl: URL_C });
  });

  it('starts a multi-selection from nothing, and ignores the key on bare bed', async () => {
    const { el, click, spots } = await mounted([A, B, C]);

    await click(spots[0], true);
    expect(el._selected).to.deep.equal({ index: 0, meshUrl: URL_A });

    await click({ dx: 0, dy: -120 }, true); // bare bed: nothing to add
    expect(el._selected).to.deep.equal({ index: 0, meshUrl: URL_A });

    await click({ dx: 0, dy: -120 }); // without the key it clears, as it always did
    expect(el._selected).to.equal(null);
  });

  it('hides the toolbar and the placement panel while the key is held, and brings them back on release', async () => {
    const { el, click, hold, release, $, spots } = await mounted([A, B, C]);
    await click(spots[1]);
    await el.updateComplete;
    expect($('model-toolbar'), 'a single selection has its toolbar').to.not.equal(null);
    expect($('transform-panel')).to.not.equal(null);

    await hold();
    expect(el._selected, 'holding the key leaves the selection alone').to.deep.equal({ index: 1, meshUrl: URL_B });
    expect($('model-toolbar')).to.equal(null);
    expect($('transform-panel')).to.equal(null);

    await release();
    expect($('model-toolbar')).to.not.equal(null);
    expect($('transform-panel')).to.not.equal(null);
  });

  it('leaves a single model alone — no drag — while the key is held', async () => {
    const { el, canvas, event, click, hold, release, spots } = await mounted([A, B, C]);
    await click(spots[1]);
    const placements = [];
    el.addEventListener('model-placement-change', (e) => placements.push(e.detail));

    await hold();
    canvas.dispatchEvent(new PointerEvent('pointerdown', event(spots[1], MODIFIER)));
    window.dispatchEvent(new PointerEvent('pointermove', { ...event({ dx: spots[1].dx + 40, dy: spots[1].dy }, MODIFIER), buttons: 1 }));
    await el.updateComplete;
    expect(el._dragging, 'no grab').to.equal(null);
    window.dispatchEvent(new PointerEvent('pointerup', event({ dx: spots[1].dx + 40, dy: spots[1].dy }, MODIFIER)));
    await release();

    expect(placements).to.deep.equal([]);
    expect(el._selected).to.deep.equal({ index: 1, meshUrl: URL_B });
  });

  it('shows the group toolbar over two or more picks — key held or not — in place of the model toolbar', async () => {
    const { el, click, hold, release, $, spots } = await mounted([A, B, C]);
    await click(spots[0]);
    await click(spots[2], true);
    await el.updateComplete;

    const toolbar = $('group-toolbar');
    expect(toolbar, 'two picks').to.not.equal(null);
    expect($('model-toolbar')).to.equal(null);
    expect($('transform-panel')).to.equal(null);
    expect(toolbar.defaultName).to.equal('Group 1');

    await hold();
    expect($('group-toolbar'), 'the key stays down while the name is typed').to.not.equal(null);
    await release();
    expect($('group-toolbar')).to.not.equal(null);
  });

  it('asks for a group of the picks, in index order, under the typed name — and selects it when it arrives', async () => {
    const { el, click, release, $, spots } = await mounted([A, B, C]);
    const requests = [];
    el.addEventListener('model-group', (e) => requests.push(e.detail));
    await click(spots[2]); // picked in the opposite order to their indices
    await click(spots[0], true);
    await release(); // the key comes up before the toolbar's button is reached
    const toolbar = $('group-toolbar');
    await toolbar.updateComplete;

    const field = toolbar.shadowRoot.querySelector('input');
    field.value = 'Wings';
    field.dispatchEvent(new Event('input'));
    await toolbar.updateComplete;
    toolbar.shadowRoot.querySelector('button').click();

    expect(requests).to.deep.equal([{ indices: [0, 2], name: 'Wings' }]);

    // The write's push: A and C are one group at the lowest index, B moved down.
    const group = {
      index: 0, name: 'Wings', transform: at(40),
      parts: [{ part: 0, name: 'A', extruder: 0, meshUrl: URL_A, transform: IDENTITY }, { part: 1, name: 'C', extruder: 0, meshUrl: URL_C, transform: { ...IDENTITY, x: 130 } }],
    };
    el.models = [group, { ...B, index: 1 }];
    await el.updateComplete;

    expect(el._picked).to.deep.equal([]);
    expect(el._selected, 'the new group is what is selected now').to.deep.equal({ index: 0, key: `${URL_A}|${URL_C}` });
    await el.updateComplete;
    expect($('group-toolbar')).to.equal(null);
    expect($('model-toolbar').model.name).to.equal('Wings');
  });

  it('does not select a group it never asked for', async () => {
    const { el, click, spots } = await mounted([A, B, C]);
    await click(spots[0]);
    await click(spots[1], true);

    // Something else changes the models; nothing was asked of the host.
    el.models = [A, B];
    await el.updateComplete;

    expect(el._selected).to.equal(null);
    expect(indicesOf(el).length, 'C was never picked; A and B still are').to.equal(2);
  });

  it('clears the picks with Escape, and collapses them to one model with a plain click', async () => {
    const { el, click, key, spots } = await mounted([A, B, C]);
    await click(spots[0]);
    await click(spots[1], true);

    await key('Escape');
    expect(el._picked).to.deep.equal([]);
    expect(el._selected).to.equal(null);

    await click(spots[0]);
    await click(spots[1], true);
    await click(spots[2]);
    expect(el._picked).to.deep.equal([]);
    expect(el._selected).to.deep.equal({ index: 2, meshUrl: URL_C });
  });

  it('drops a pick that leaves the project, and a lone survivor becomes the selection', async () => {
    const { el, click, spots } = await mounted([A, B, C]);
    await click(spots[0]);
    await click(spots[1], true);

    el.models = [B, C].map((m, i) => ({ ...m, index: i })); // A was deleted; B is now index 0

    await el.updateComplete;
    expect(el._picked).to.deep.equal([]);
    expect(el._selected, 'index 0 is B now, not A').to.equal(null);
  });

  it('does not let Delete or the arrow keys act on several models', async () => {
    const { el, click, key, spots } = await mounted([A, B, C]);
    const deletes = [];
    el.addEventListener('model-delete', (e) => deletes.push(e.detail));
    await click(spots[0]);
    await click(spots[1], true);

    await key('Delete');
    await key('ArrowRight');

    expect(deletes).to.deep.equal([]);
    expect(indicesOf(el)).to.deep.equal([0, 1]);
  });
});

describe('bed-viewport user groups', function () {
  this.timeout(60000);
  let realFetch;
  let realObj;
  let realTexture;

  before(() => {
    realFetch = window.fetch;
    realObj = OBJLoader.prototype.loadAsync;
    realTexture = THREE.TextureLoader.prototype.loadAsync;
    window.fetch = async (url) => {
      if (url === URL_A || url === URL_B || url === URL_C) return new Response(cubeBytes(0));
      return realFetch(url);
    };
    OBJLoader.prototype.loadAsync = async () => new THREE.Group();
    THREE.TextureLoader.prototype.loadAsync = async () => new THREE.CanvasTexture(document.createElement('canvas'));
  });

  after(() => {
    window.fetch = realFetch;
    OBJLoader.prototype.loadAsync = realObj;
    THREE.TextureLoader.prototype.loadAsync = realTexture;
  });

  it('drills into a group of groups one level per click, and back out the same way', async () => {
    const el = await fixture(html`<bed-viewport style="display:block;width:600px;height:400px"
      .printer=${PRINTER} .models=${[NESTED]}></bed-viewport>`);
    await waitUntil(() => el._state === 'ready', 'the bed never became ready');
    const canvas = el.shadowRoot.querySelector('canvas');
    const event = (p) => {
      const rect = canvas.getBoundingClientRect();
      return { clientX: rect.left + rect.width / 2 + p.dx, clientY: rect.top + rect.height / 2 + p.dy, button: 0, pointerId: 1, bubbles: true, composed: true };
    };
    const overModel = (p) => {
      canvas.dispatchEvent(new PointerEvent('pointermove', { ...event(p), buttons: 0 }));
      return canvas.style.cursor === 'move';
    };
    let spots = [];
    await waitUntil(() => {
      el._selected = null;
      spots = findSpots(overModel);
      return spots.length === 3 && spots.every(Boolean);
    }, 'the cubes never became pickable', { timeout: 20000 });
    // Which cube each spot is: a click with A selected lands where drillPath says — up from A, across
    // to B inside its split group, or across to the loose C.
    const whichCube = (p) => {
      el._selected = { index: 0, path: [0, 0], meshUrl: URL_A };
      canvas.dispatchEvent(new PointerEvent('pointerdown', event(p)));
      canvas.dispatchEvent(new PointerEvent('pointerup', event(p)));
      const { path } = el._selected;
      return path.length === 2 ? 'B' : path[0] === 0 ? 'A' : 'C';
    };
    const byName = Object.fromEntries(spots.map((p) => [whichCube(p), p]));
    const [b, c] = [byName.B, byName.C];
    expect(Object.keys(byName).sort()).to.deep.equal(['A', 'B', 'C']);
    el._selected = null;
    await el.updateComplete;
    const click = async (p) => {
      canvas.dispatchEvent(new PointerEvent('pointerdown', event(p)));
      canvas.dispatchEvent(new PointerEvent('pointerup', event(p)));
      await el.updateComplete;
    };
    const toolbar = async () => {
      const t = el.shadowRoot.querySelector('model-toolbar');
      await t?.updateComplete;
      return t;
    };
    const everything = { index: 0, key: `${URL_A}|${URL_B}|${URL_C}` };
    const bracket = { index: 0, path: [0], key: `${URL_A}|${URL_B}` };
    const bracketTwo = { index: 0, path: [0, 1], meshUrl: URL_B };

    await click(b);
    expect(el._selected, 'the whole user group first').to.deep.equal(everything);
    expect((await toolbar()).scalable, 'a whole group scales').to.equal(true);
    expect(el.shadowRoot.querySelector('transform-panel')).to.not.equal(null);

    await click(b);
    expect(el._selected, 'then the split group the struck piece belongs to').to.deep.equal(bracket);
    const reduced = await toolbar();
    expect(reduced.model.name).to.equal('Bracket');
    expect(reduced.model.path).to.deep.equal([0]);
    expect(reduced.scalable, 'a nested group has no scale of its own').to.equal(false);
    expect(el.shadowRoot.querySelector('transform-panel'), 'and no placement panel').to.equal(null);

    await click(b);
    expect(el._selected, 'then the piece').to.deep.equal(bracketTwo);
    expect((await toolbar()).model).to.deep.include({ name: 'Bracket 2', index: 0 });

    await click(b);
    expect(el._selected, 'a click on the selected piece goes back up').to.deep.equal(bracket);

    await click(c);
    expect(el._selected, 'a sibling of the selected node is taken directly').to.deep.equal({ index: 0, path: [1], meshUrl: URL_C });

    canvas.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true, composed: true }));
    await el.updateComplete;
    expect(el._selected, 'Escape goes up one level').to.deep.equal(everything);
  });

  it('sends the path of the selected node with an extruder change and a delete', async () => {
    const el = await fixture(html`<bed-viewport style="display:block;width:600px;height:400px"
      .printer=${PRINTER} .models=${[NESTED]}></bed-viewport>`);
    await waitUntil(() => el._state === 'ready', 'the bed never became ready');
    const extruders = [];
    const deletes = [];
    el.addEventListener('model-extruder-change', (e) => extruders.push(e.detail));
    el.addEventListener('model-delete', (e) => deletes.push(e.detail));
    const canvas = el.shadowRoot.querySelector('canvas');

    el._selected = { index: 0, path: [0, 1], meshUrl: URL_B };
    await el.updateComplete;
    const toolbar = el.shadowRoot.querySelector('model-toolbar');
    await toolbar.updateComplete;
    toolbar.dispatchEvent(new CustomEvent('extruder-change', { detail: { extruder: 1 }, bubbles: true, composed: true }));
    canvas.dispatchEvent(new KeyboardEvent('keydown', { key: 'Delete', bubbles: true, composed: true }));

    expect(extruders).to.deep.equal([{ index: 0, path: [0, 1], extruder: 1 }]);
    expect(deletes).to.deep.equal([{ index: 0, path: [0, 1] }]);
  });

  it('steps the arrow keys through the siblings of the selected node', async () => {
    const el = await fixture(html`<bed-viewport style="display:block;width:600px;height:400px"
      .printer=${PRINTER} .models=${[NESTED]}></bed-viewport>`);
    await waitUntil(() => el._state === 'ready', 'the bed never became ready');
    const canvas = el.shadowRoot.querySelector('canvas');
    const arrow = async (name) => {
      canvas.dispatchEvent(new KeyboardEvent('keydown', { key: name, bubbles: true, composed: true }));
      await el.updateComplete;
    };

    el._selected = { index: 0, path: [0, 0], meshUrl: URL_A };
    await el.updateComplete;
    await arrow('ArrowRight');
    expect(el._selected).to.deep.equal({ index: 0, path: [0, 1], meshUrl: URL_B });
    await arrow('ArrowRight');
    expect(el._selected, 'wraps within the split group').to.deep.equal({ index: 0, path: [0, 0], meshUrl: URL_A });
  });
});
