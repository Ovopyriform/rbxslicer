/**
 * bed-scene tests (Rule TE-1) — which bed assets a printer gets, and the print-volume outline.
 * Pure helpers, no WebGL. Run: cd ui && npm test
 */

import { expect } from '@open-wc/testing';
import * as THREE from 'three';
import {
  bedVariant, groupSelection, modelKey, modelPlacement, partSelectables, printVolumeBox, sameSelection, selectables,
} from '../src/components/bed-scene.js';

describe('bedVariant', () => {
  it('gives RoboxPRO its own frame and glass, with no clips and the Pro logo', () => {
    const v = bedVariant({ model: 'RoboxPRO' });
    expect(v.parts.map((p) => p.tone)).to.deep.equal(['frame', 'sheet']);
    expect(v.parts.every((p) => p.url.includes('210x300'))).to.equal(true);
    expect(v.graphicUrl).to.contain('robox_pro');
  });

  it('gives Robox and RoboxDual the classic base, PEI sheet and clips', () => {
    for (const model of ['Robox', 'RoboxDual']) {
      const v = bedVariant({ model });
      expect(v.parts.map((p) => p.tone)).to.deep.equal(['frame', 'sheet', 'clips']);
      expect(v.graphicUrl).to.not.contain('pro');
    }
  });

  it('is null with no printer, rather than faking a bed', () => {
    expect(bedVariant(null)).to.equal(null);
  });

  it('keys Pro and classic differently so a switch rebuilds the scene', () => {
    expect(bedVariant({ model: 'RoboxPRO' }).key).to.not.equal(bedVariant({ model: 'Robox' }).key);
  });
});

describe('printVolumeBox', () => {
  it('is 12 edges (24 vertices) spanning exactly the origin to the volume corner', () => {
    const box = printVolumeBox({ x: 210, y: 150, z: 100 });
    expect(box.length).to.equal(24 * 3);
    const axis = (o) => Array.from({ length: 24 }, (_, i) => box[i * 3 + o]);
    expect(Math.min(...axis(0))).to.equal(0);
    expect(Math.max(...axis(0))).to.equal(210);
    expect(Math.max(...axis(1))).to.equal(150);
    expect(Math.max(...axis(2))).to.equal(100);
  });

  it('only ever joins corners along one axis (a box, not diagonals)', () => {
    const box = printVolumeBox({ x: 300, y: 210, z: 400 });
    for (let i = 0; i < 24; i += 2) {
      const diff = [0, 1, 2].filter((o) => box[i * 3 + o] !== box[(i + 1) * 3 + o]);
      expect(diff.length).to.equal(1);
    }
  });

  it('is null without a usable volume', () => {
    expect(printVolumeBox(null)).to.equal(null);
    expect(printVolumeBox({ x: 0, y: 150, z: 100 })).to.equal(null);
  });
});

describe('modelPlacement', () => {
  /** Where three.js puts a local-space point, using exactly the fields modelPlacement returns. */
  function place(transform, point) {
    const p = modelPlacement(transform);
    const object = new THREE.Object3D();
    object.rotation.order = p.order;
    object.position.set(...p.position);
    object.rotation.set(...p.rotation);
    object.scale.set(...p.scale);
    object.updateMatrix();
    return new THREE.Vector3(...point).applyMatrix4(object.matrix);
  }

  function expectPoint(actual, [x, y, z]) {
    expect(actual.x).to.be.closeTo(x, 1e-9);
    expect(actual.y).to.be.closeTo(y, 1e-9);
    expect(actual.z).to.be.closeTo(z, 1e-9);
  }

  it('is the identity for a missing transform', () => {
    expectPoint(place(null, [1, 2, 3]), [1, 2, 3]);
    expectPoint(place({}, [1, 2, 3]), [1, 2, 3]);
  });

  it('scales, then translates', () => {
    expectPoint(place({ xScale: 2, yScale: 3, zScale: 4, x: 10, y: 20, z: 30 }, [1, 1, 1]), [12, 23, 34]);
  });

  it('turns right-handed about Z — +X toward +Y', () => {
    expectPoint(place({ rotationTurn: 90 }, [1, 0, 0]), [0, 1, 0]);
  });

  it('leans right-handed about X — +Y toward +Z', () => {
    expectPoint(place({ rotationLean: 90 }, [0, 1, 0]), [0, 0, 1]);
  });

  it('twists right-handed about Y — +Z toward +X', () => {
    expectPoint(place({ rotationTwist: 90 }, [0, 0, 1]), [1, 0, 0]);
  });

  it('applies lean first and turn last, as rbxslicer-mesh MeshTransform does', () => {
    // Lean 90 sends +Y to +Z; the later turn about Z leaves it there. Turn applied first would
    // have sent +Y to -X before the lean, ending at -X instead.
    expectPoint(place({ rotationLean: 90, rotationTurn: 90 }, [0, 1, 0]), [0, 0, 1]);
    // And +X is untouched by lean, then turned onto +Y.
    expectPoint(place({ rotationLean: 90, rotationTurn: 90 }, [1, 0, 0]), [0, 1, 0]);
  });
});

describe('group selection helpers', () => {
  const leaf = { index: 0, name: 'a', meshUrl: 'app://project-mesh/a' };
  const group = {
    index: 1, name: 'g', transform: {},
    parts: [{ part: 0, name: 'g 1', meshUrl: 'app://project-mesh/g1' }, { part: 1, name: 'g 2', meshUrl: 'app://project-mesh/g2' }],
  };

  it('lists a leaf and a group as one top-level entry each, in order', () => {
    expect(selectables([leaf, group])).to.deep.equal([
      { index: 0, meshUrl: 'app://project-mesh/a' },
      { index: 1, key: 'app://project-mesh/g1|app://project-mesh/g2' },
    ]);
    expect(selectables(undefined)).to.deep.equal([]);
  });

  it('names a group by its index and geometry key, and lists its parts in order', () => {
    expect(groupSelection(group)).to.deep.equal({ index: 1, key: modelKey(group) });
    expect(partSelectables(group)).to.deep.equal([
      { index: 1, part: 0, meshUrl: 'app://project-mesh/g1' },
      { index: 1, part: 1, meshUrl: 'app://project-mesh/g2' },
    ]);
    expect(partSelectables(leaf)).to.deep.equal([]);
  });

  it('tells a group from its parts, two parts apart, and a leaf from a part', () => {
    const [p0, p1] = partSelectables(group);
    const g = groupSelection(group);
    expect(sameSelection(g, { ...g })).to.equal(true);
    expect(sameSelection(g, p0)).to.equal(false);
    expect(sameSelection(g, { index: 1, key: 'other' })).to.equal(false);
    expect(sameSelection(p0, { ...p0 })).to.equal(true);
    expect(sameSelection(p0, p1)).to.equal(false);
    expect(sameSelection({ index: 0, meshUrl: 'x' }, { index: 0, part: null, meshUrl: 'x' })).to.equal(true);
    expect(sameSelection({ index: 0, meshUrl: 'x' }, { index: 0, part: 0, meshUrl: 'x' })).to.equal(false);
    expect(sameSelection(null, p0)).to.equal(false);
  });

  it('keys a model by its geometry, so a different model at the same index is not mistaken for it', () => {
    expect(modelKey(leaf)).to.equal('app://project-mesh/a');
    expect(modelKey(group)).to.equal('app://project-mesh/g1|app://project-mesh/g2');
    expect(modelKey({ ...group, parts: group.parts.slice(1) })).to.not.equal(modelKey(group));
  });
});
