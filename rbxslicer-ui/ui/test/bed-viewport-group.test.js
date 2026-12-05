/**
 * A model made of several parts (Rule TE-1) — what `<bed-viewport>` does with a `ProjectModel` that
 * has `parts`, in a real WebGL context: a first click selects the whole group, a click on a part of
 * the selected group selects that part (reduced toolbar, no handles or panel), and a drag, the
 * placement panel and every placement event act on the whole group, so the parts never move
 * relative to one another. Bed assets and the part meshes are stubbed; everything else is the real
 * component, three.js and raycasting.
 *
 * Run: cd ui && npm test
 */

import { html, fixture, expect, waitUntil } from '@open-wc/testing';
import * as THREE from 'three';
import { OBJLoader } from 'three/addons/loaders/OBJLoader.js';
import '../src/components/bed-viewport.js';
import { applyFittedPlacement, placementOf, worldBounds } from '../src/components/transform-handles.js';

const PRINTER = { identity: '0001', model: 'Robox', printVolume: { x: 210, y: 150, z: 100 }, buildVolume: { x: 210, y: 150, z: 100 } };

const PART_A = 'app://project-mesh/a';
const PART_B = 'app://project-mesh/b';
const IDENTITY = { x: 0, y: 0, z: 0, xScale: 1, yScale: 1, zScale: 1, rotationTurn: 0, rotationLean: 0, rotationTwist: 0 };
// Two 40 mm cubes 60 mm apart along X (A centred on the group's origin, B at x = 60), the group
// standing on the bed: world x 55..95 and 115..155, so together they are centred on the 210 mm bed
// (x = 105) with a 20 mm gap between them. A scan of the canvas finds each part.
const LEAF = 'app://project-mesh/c';
const GROUP = {
  index: 0,
  name: 'Pair',
  transform: { ...IDENTITY, x: 75, y: 75, z: 20 },
  parts: [
    { part: 0, name: 'Pair 1', extruder: 0, meshUrl: PART_A, transform: IDENTITY },
    { part: 1, name: 'Pair 2', extruder: 0, meshUrl: PART_B, transform: IDENTITY },
  ],
};

const STEP = 8; // px between probes when scanning the canvas for a part
const GROUP_SEL = { index: 0, key: `${PART_A}|${PART_B}` };
const partSel = (part) => ({ index: 0, path: [part], meshUrl: part === 0 ? PART_A : PART_B });

/** The 12 triangles of a cube of side 40 centred on `(cx, 0, 0)`, as packed float32 triples. */
function cubeBytes(cx) {
  const c = [[-20, -20, -20], [20, -20, -20], [20, 20, -20], [-20, 20, -20], [-20, -20, 20], [20, -20, 20], [20, 20, 20], [-20, 20, 20]]
    .map(([x, y, z]) => [x + cx, y, z]);
  const quads = [[0, 3, 2, 1], [4, 5, 6, 7], [0, 1, 5, 4], [2, 3, 7, 6], [1, 2, 6, 5], [3, 0, 4, 7]];
  const out = [];
  for (const [a, b, d, e] of quads) out.push(...c[a], ...c[b], ...c[d], ...c[a], ...c[d], ...c[e]);
  return new Float32Array(out).buffer;
}

describe('bed-viewport groups', function () {
  this.timeout(60000); // finding the parts on screen scans the canvas, once
  let located; // where the parts are on screen — the same for every test's identical view
  let realFetch;
  let realObj;
  let realTexture;

  before(() => {
    realFetch = window.fetch;
    realObj = OBJLoader.prototype.loadAsync;
    realTexture = THREE.TextureLoader.prototype.loadAsync;
    window.fetch = async (url) => {
      if (url === PART_A) return new Response(cubeBytes(0));
      if (url === PART_B) return new Response(cubeBytes(60));
      if (url === LEAF) return new Response(cubeBytes(0));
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

  async function mounted(models = [GROUP], printer = PRINTER) {
    const el = await fixture(html`<bed-viewport style="display:block;width:400px;height:300px"
      .printer=${printer} .models=${models}></bed-viewport>`);
    await waitUntil(() => el._state === 'ready', 'the bed never became ready');
    const canvas = el.shadowRoot.querySelector('canvas');
    // Measured at each use: the page shifts the canvas a little as it settles.
    const at = (dx = 0, dy = 0) => {
      const rect = canvas.getBoundingClientRect();
      return {
        clientX: rect.left + rect.width / 2 + dx, clientY: rect.top + rect.height / 2 + dy,
        button: 0, pointerId: 1, bubbles: true, composed: true,
      };
    };
    /** A press and release on the canvas at `p` with no movement. */
    const click = (p) => {
      canvas.dispatchEvent(new PointerEvent('pointerdown', at(p.dx, p.dy)));
      canvas.dispatchEvent(new PointerEvent('pointerup', at(p.dx, p.dy)));
    };
    /** Moves the pointer to `p`; true when it is over a model (a part selection shows no handles to confuse that). */
    const overModel = (p) => {
      canvas.dispatchEvent(new PointerEvent('pointermove', { ...at(p.dx, p.dy), buttons: 0 }));
      return canvas.style.cursor === 'move';
    };
    /** The grid points over the group, split into the left and right part (a gap of bare bed lies between). */
    const clusters = () => {
      el._selected = partSel(0);
      const hits = [];
      for (let dy = -30; dy <= 30; dy += STEP)
        for (let dx = -60; dx <= 60; dx += STEP) if (overModel({ dx, dy })) hits.push({ dx, dy });
      // Seen from the front the cubes touch in the near rows, but in some row there is bare bed between them.
      let split = null;
      let widest = STEP;
      for (const row of new Set(hits.map((p) => p.dy))) {
        const xs = hits.filter((p) => p.dy === row).map((p) => p.dx).sort((m, n) => m - n);
        xs.forEach((x, k) => {
          if (k > 0 && x - xs[k - 1] > widest) {
            widest = x - xs[k - 1];
            split = (x + xs[k - 1]) / 2;
          }
        });
      }
      if (split === null) return null;
      return [hits.filter((p) => p.dx < split), hits.filter((p) => p.dx >= split)];
    };
    // The meshes arrive asynchronously after the bed: wait until both parts can be hit.
    await waitUntil(() => clusters(), 'the parts never became pickable');
    /** Which part a click at `p` strikes, from a part selection (so no handle can take the press). */
    const partAt = (p) => {
      el._selected = partSel(0);
      click(p);
      // Clicking the selected part itself climbs to the group: that can only be part 0.
      return el._selected?.key != null ? 0 : el._selected?.path?.[0];
    };
    /**
     * The points well inside a cluster (an edge point is not stable), nearest its middle first. Those
     * the group's grab handles cover are left out: a press there grabs a handle, not the part.
     */
    const pointsIn = async (cluster) => {
      const has = (dx, dy) => cluster.some((p) => p.dx === dx && p.dy === dy);
      const inside = cluster.filter((p) => has(p.dx - STEP, p.dy) && has(p.dx + STEP, p.dy) && has(p.dx, p.dy - STEP) && has(p.dx, p.dy + STEP));
      el._selected = GROUP_SEL;
      await el.updateComplete;
      const bare = inside.filter(overModel);
      const mx = cluster.reduce((sum, p) => sum + p.dx, 0) / cluster.length;
      const my = cluster.reduce((sum, p) => sum + p.dy, 0) / cluster.length;
      return bare.sort((p, q) => Math.hypot(p.dx - mx, p.dy - my) - Math.hypot(q.dx - mx, q.dy - my));
    };
    if (!located) {
      const [left, right] = clusters();
      const leftPart = partAt(left[0]);
      const [first, second] = [await pointsIn(left), await pointsIn(right)];
      located = leftPart === 0 ? { a: first[0], b: second[0] } : { a: second[0], b: first[0] };
    }
    expect(located.b, 'no part B point is clear of the handles').to.not.equal(undefined);
    el._selected = null;
    await el.updateComplete;
    return { el, canvas, at, click, ...located };
  }

  const toolbarOf = async (el) => {
    await el.updateComplete;
    const toolbar = el.shadowRoot.querySelector('model-toolbar');
    await toolbar?.updateComplete;
    return toolbar;
  };

  it('selects the group first, then a part of it, and climbs back out with Escape', async () => {
    const { el, canvas, at, click, a, b } = await mounted();
    const escape = () => canvas.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true, composed: true }));
    /** Whether the pointer ever shows the grab cursor, which only a grab handle gives. */
    const handlesShown = () => {
      for (let dy = -30; dy <= 30; dy += 4)
        for (let dx = -60; dx <= 60; dx += 4) {
          canvas.dispatchEvent(new PointerEvent('pointermove', { ...at(dx, dy), buttons: 0 }));
          if (canvas.style.cursor === 'grab') return true;
        }
      return false;
    };

    click(b); // the first click on any part takes the whole group
    let toolbar = await toolbarOf(el);
    expect(el._selected).to.deep.equal(GROUP_SEL);
    expect(toolbar.model.name).to.equal('Pair');
    expect(toolbar.scalable).to.equal(true);
    expect(toolbar.shadowRoot.querySelector('input[aria-label="Scale percentage"]')).to.not.equal(null);
    // Part B alone is centred at x = 135; the group's bottom-centre, which the panel reports, is x = 105.
    const { placement } = el.shadowRoot.querySelector('transform-panel');
    expect(placement.x).to.be.closeTo(105, 0.11);
    expect(placement.y).to.be.closeTo(75, 0.11);
    expect(placement.z).to.equal(0);
    expect(handlesShown(), 'a selected group has handles to grab').to.equal(true);

    click(b); // a second click, with the group selected, takes the part
    expect(el._selected).to.deep.equal(partSel(1));
    click(b); // a click on the selected part goes back up to its group
    expect(el._selected).to.deep.equal(GROUP_SEL);
    click(b);
    toolbar = await toolbarOf(el);
    expect(el._selected).to.deep.equal(partSel(1));
    expect(toolbar.model).to.deep.include({ index: 0, path: [1], name: 'Pair 2', extruder: 0 });
    expect(toolbar.model.transform).to.equal(GROUP.transform);
    expect(toolbar.scalable).to.equal(false);
    expect(toolbar.shadowRoot.querySelector('input[aria-label="Scale percentage"]')).to.equal(null);
    expect(toolbar.shadowRoot.querySelector('.picker')).to.not.equal(null);
    expect(toolbar.shadowRoot.querySelector('.delete')).to.not.equal(null);
    expect(el.shadowRoot.querySelector('transform-panel')).to.equal(null);
    expect(handlesShown(), 'a selected part has none').to.equal(false);

    click(a); // with a part selected, its sibling is taken directly
    expect(el._selected).to.deep.equal(partSel(0));

    escape(); // a part goes up to its group...
    expect(el._selected).to.deep.equal(GROUP_SEL);
    // ...where a press released within a few pixels is still a click on a part, and moves nothing
    const placed = [];
    el.addEventListener('model-placement-change', (e) => placed.push(e.detail));
    canvas.dispatchEvent(new PointerEvent('pointerdown', at(b.dx, b.dy)));
    window.dispatchEvent(new PointerEvent('pointermove', at(b.dx + 2, b.dy + 1)));
    canvas.dispatchEvent(new PointerEvent('pointerup', at(b.dx + 2, b.dy + 1)));
    await el.updateComplete;
    expect(el._selected).to.deep.equal(partSel(1));
    expect(placed).to.deep.equal([]);

    escape();
    escape(); // ...and the group clears
    expect(el._selected).to.equal(null);
  });

  it('drags the whole group when a part is pressed, wherever the selection was, and the group stays selected', async () => {
    const { el, canvas, at, b } = await mounted();
    el._selected = partSel(0); // a part is selected, so the press must also re-take the group
    await el.updateComplete;
    const placed = [];
    el.addEventListener('model-placement-change', (e) => placed.push(e.detail));

    canvas.dispatchEvent(new PointerEvent('pointerdown', at(b.dx, b.dy)));
    expect(el._selected, 'the group waits for the press to move').to.deep.equal(partSel(0));
    window.dispatchEvent(new PointerEvent('pointermove', at(b.dx - 15, b.dy + 10)));
    await el.updateComplete;
    expect(el._selected).to.deep.equal(GROUP_SEL);
    expect(el._dragging, 'selecting the group must not cancel the drag it started').to.not.equal(null);
    canvas.dispatchEvent(new PointerEvent('pointerup', at(b.dx - 15, b.dy + 10)));
    await el.updateComplete;

    expect(el._selected, 'a drag never selects the part it began on').to.deep.equal(GROUP_SEL);
    expect(placed).to.have.length(1);
    const [p] = placed;
    expect(p.index).to.equal(0);
    expect(p).to.not.have.property('part');
    // Both cubes together span x 55..155 (centre 105) and rest on the bed; the drag slid that along the bed only.
    expect(p.z).to.equal(0);
    expect(Math.hypot(p.x - 105, p.y - 75)).to.be.greaterThan(1); // it moved from where it stood
    expect([p.turn, p.lean, p.twist]).to.deep.equal([0, 0, 0]);
  });

  it('takes the group on release when the selected part is pressed and not moved, and on the first move otherwise', async () => {
    const { el, canvas, at, b } = await mounted();
    const placed = [];
    el.addEventListener('model-placement-change', (e) => placed.push(e.detail));

    el._selected = partSel(1);
    await el.updateComplete;
    canvas.dispatchEvent(new PointerEvent('pointerdown', at(b.dx, b.dy)));
    expect(el._selected, 'a press alone selects nothing').to.deep.equal(partSel(1));
    window.dispatchEvent(new PointerEvent('pointermove', at(b.dx + 2, b.dy + 1)));
    expect(el._selected, 'a move within 4px is still a click').to.deep.equal(partSel(1));
    canvas.dispatchEvent(new PointerEvent('pointerup', at(b.dx + 2, b.dy + 1)));
    await el.updateComplete;
    expect(el._selected).to.deep.equal(GROUP_SEL);
    expect(placed).to.deep.equal([]);

    el._selected = partSel(1);
    await el.updateComplete;
    canvas.dispatchEvent(new PointerEvent('pointerdown', at(b.dx, b.dy)));
    window.dispatchEvent(new PointerEvent('pointermove', at(b.dx - 15, b.dy + 10)));
    await el.updateComplete;
    expect(el._selected, 'moving takes the group').to.deep.equal(GROUP_SEL);
    canvas.dispatchEvent(new PointerEvent('pointerup', at(b.dx - 15, b.dy + 10)));
    await el.updateComplete;
    expect(el._selected).to.deep.equal(GROUP_SEL);
    expect(placed).to.have.length(1);
  });

  it('shows "Mixed" for a group whose parts differ, and sends extruder and delete for the group or the part', async () => {
    const mixed = { ...GROUP, parts: [GROUP.parts[0], { ...GROUP.parts[1], extruder: 1 }] };
    const { el, canvas, click, b } = await mounted([mixed]);
    const extruders = [];
    const deletes = [];
    el.addEventListener('model-extruder-change', (e) => extruders.push(e.detail));
    el.addEventListener('model-delete', (e) => deletes.push(e.detail));
    const pick = async (extruder) => (await toolbarOf(el))
      .dispatchEvent(new CustomEvent('extruder-change', { detail: { extruder }, bubbles: true, composed: true }));
    const del = () => canvas.dispatchEvent(new KeyboardEvent('keydown', { key: 'Delete', bubbles: true, composed: true }));

    click(b);
    expect((await toolbarOf(el)).model.extruder, 'the parts disagree').to.equal(null);
    await pick(1);
    del();
    click(b);
    expect((await toolbarOf(el)).model.extruder, 'a part shows its own').to.equal(1);
    await pick(0);
    del();

    expect(extruders).to.deep.equal([{ index: 0, path: [], extruder: 1 }, { index: 0, path: [1], extruder: 0 }]);
    expect(deletes).to.deep.equal([{ index: 0, path: [] }, { index: 0, path: [1] }]);
  });

  it('offers a padlock on a top-level user group, asking for the lock with the group\'s index', async () => {
    const { el, click, b } = await mounted([{ ...GROUP, origin: 'USER' }]);
    const asked = [];
    el.addEventListener('model-lock-change', (e) => asked.push(e.detail));

    click(b);
    const toolbar = await toolbarOf(el);
    expect(toolbar.lockable).to.equal(true);
    expect(toolbar.model.locked, 'unlocked by default').to.not.equal(true);
    toolbar.dispatchEvent(new CustomEvent('lock-change', { detail: { locked: true }, bubbles: true, composed: true }));

    expect(asked).to.deep.equal([{ index: 0, path: [], locked: true }]);
  });

  it('shows a locked user group as locked', async () => {
    const { el, click, b } = await mounted([{ ...GROUP, origin: 'USER', locked: true }]);
    click(b);
    expect((await toolbarOf(el)).model.locked).to.equal(true);
  });

  it('offers no padlock on an imported multi-part model', async () => {
    const { el, click, b } = await mounted([{ ...GROUP, origin: 'SPLIT' }]);
    click(b);
    expect((await toolbarOf(el)).lockable).to.equal(false);
  });

  it('offers Ungroup for a group the user made, never for an imported one, and asks for it with the group\'s index and path', async () => {
    const user = { ...GROUP, origin: 'USER' };
    {
      const { el, click, b } = await mounted([user]);
      const asked = [];
      el.addEventListener('model-ungroup', (e) => asked.push(e.detail));

      click(b);
      const toolbar = await toolbarOf(el);
      expect(toolbar.ungroupable).to.equal(true);
      toolbar.dispatchEvent(new CustomEvent('ungroup', { detail: {}, bubbles: true, composed: true }));

      expect(asked).to.deep.equal([{ index: 0, path: [] }]);
    }
    {
      const { el, click, b } = await mounted([{ ...GROUP, origin: 'SPLIT' }]);
      click(b);
      expect((await toolbarOf(el)).ungroupable, 'an imported multi-part model').to.equal(false);
    }
  });

  it('steps the arrow keys through top-level models, and through the parts once one is selected', async () => {
    const leaf = { index: 1, name: 'box', meshUrl: LEAF, extruder: 0, transform: { ...IDENTITY, x: 180, y: 75, z: 20 } };
    const { el, canvas, click, b } = await mounted([GROUP, leaf]);
    const press = (key) => canvas.dispatchEvent(new KeyboardEvent('keydown', { key, bubbles: true, composed: true }));

    press('ArrowRight');
    expect(el._selected).to.deep.equal(GROUP_SEL);
    press('ArrowRight');
    expect(el._selected).to.deep.equal({ index: 1, meshUrl: LEAF });
    press('ArrowRight');
    expect(el._selected).to.deep.equal(GROUP_SEL);

    click(b); // the group is selected: a click on a part takes it
    expect(el._selected).to.deep.equal(partSel(1));
    press('ArrowRight');
    expect(el._selected).to.deep.equal(partSel(0));
    press('ArrowLeft');
    expect(el._selected).to.deep.equal(partSel(1));
  });

  // Edit > Delete and Model > Group/Ungroup act through these, and must match the floating toolbars.
  describe('menu commands on the selection', () => {
    const heard = (el, name) => {
      const details = [];
      el.addEventListener(name, (e) => details.push(e.detail));
      return details;
    };

    it('deletes the selection, and nothing while a write is in flight', async () => {
      const { el } = await mounted();
      const deletes = heard(el, 'model-delete');
      el.deleteSelected();
      el._selected = GROUP_SEL;
      await el.updateComplete;
      el.busy = true;
      el.deleteSelected();
      expect(deletes).to.have.length(0);
      el.busy = false;
      el.deleteSelected();
      expect(deletes).to.deep.equal([{ index: 0, path: [] }]);
    });

    it('ungroups only a group the user made, and says when it can', async () => {
      const { el } = await mounted();
      const ungroups = heard(el, 'model-ungroup');
      const selections = heard(el, 'selection-change');
      el._selected = GROUP_SEL;
      await el.updateComplete;
      el.ungroupSelected();
      expect(ungroups).to.have.length(0);
      expect(selections.at(-1).canUngroup).to.equal(false);

      el.models = [{ ...GROUP, origin: 'USER' }];
      await el.updateComplete;
      expect(selections.at(-1).canUngroup).to.equal(true);
      el.ungroupSelected();
      expect(ungroups).to.deep.equal([{ index: 0, path: [] }]);
    });

    it('groups the picked models under the name in the group toolbar', async () => {
      const second = { index: 1, name: 'Cube', meshUrl: LEAF, extruder: 0, transform: { ...IDENTITY, x: 30, y: 30, z: 20 } };
      const { el } = await mounted([GROUP, second]);
      const groups = heard(el, 'model-group');
      const selections = heard(el, 'selection-change');
      el._picked = [GROUP_SEL, { index: 1, meshUrl: LEAF }];
      await el.updateComplete;
      expect(selections.at(-1).canGroup).to.equal(true);

      const toolbar = el.shadowRoot.querySelector('group-toolbar');
      await toolbar.updateComplete;
      const input = toolbar.shadowRoot.querySelector('input');
      input.value = 'Brackets';
      input.dispatchEvent(new Event('input'));
      el.groupPicked();
      expect(groups).to.deep.equal([{ indices: [0, 1], name: 'Brackets' }]);
    });
  });

});

describe('placing a group', () => {
  /** Two 40 mm boxes 60 mm apart in a group — union x -50..50 about the group's origin. */
  function pair() {
    const group = new THREE.Group();
    for (const x of [-30, 30]) {
      const box = new THREE.Mesh(new THREE.BoxGeometry(40, 40, 40));
      box.position.set(x, 0, 20);
      group.add(box);
    }
    group.position.set(105, 75, 0);
    return group;
  }

  it('measures the bottom-centre of the whole group, not of one part', () => {
    const group = pair();
    const p = placementOf(THREE, group);
    expect(p.x).to.equal(105); // the union's centre, though no part is centred there
    expect(p.y).to.equal(75);
    expect(p.z).to.equal(0);
  });

  it('keeps the whole group inside the print volume by its overall extent, leaving every part where it is', () => {
    const group = pair();
    const before = group.children.map((c) => c.position.toArray());

    const placed = applyFittedPlacement(THREE, group, { x: 0, y: 75, z: 0, turn: 0, lean: 0, twist: 0 }, { x: 210, y: 150, z: 100 });

    expect(placed.x).to.equal(50); // 100 mm wide: its centre can come no nearer the wall than 50
    expect(worldBounds(THREE, group).box.min.x).to.be.closeTo(0, 1e-6);
    expect(group.children.map((c) => c.position.toArray())).to.deep.equal(before);
  });

  it('turns the group about its own pivot, parts riding along rigidly', () => {
    const group = pair();

    applyFittedPlacement(THREE, group, { x: 105, y: 75, z: 0, turn: 90, lean: 0, twist: 0 }, { x: 210, y: 150, z: 100 });

    const { box } = worldBounds(THREE, group);
    expect(box.max.x - box.min.x).to.be.closeTo(40, 1e-4); // the 100 mm run now lies along Y
    expect(box.max.y - box.min.y).to.be.closeTo(100, 1e-4);
  });
});
