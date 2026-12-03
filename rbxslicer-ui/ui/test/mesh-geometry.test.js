/**
 * mesh-geometry.js unit tests — pure functions, no WebGL context needed (Rule TE-1's browser
 * context is still used for the test runner, but nothing here touches a canvas or three.js).
 *
 * Run: cd ui && npm test
 */

import { expect } from '@open-wc/testing';
import { meshUrl, computeBounds, computeVolume } from '../src/components/mesh-geometry.js';

/** A unit cube, 12 triangles (2 per face), centred at (0,0,0), edge length 2 — flat
 *  `TriangleMesh.vertices()`-shaped triangle soup (consistently wound, so volume is exact). */
const UNIT_CUBE = new Float32Array([
  // -Z face
  -1, -1, -1,  -1, 1, -1,  1, 1, -1,
  -1, -1, -1,   1, 1, -1,  1, -1, -1,
  // +Z face
  -1, -1, 1,   1, 1, 1,   -1, 1, 1,
  -1, -1, 1,   1, -1, 1,   1, 1, 1,
  // -X face
  -1, -1, -1,  -1, -1, 1,  -1, 1, 1,
  -1, -1, -1,  -1, 1, 1,   -1, 1, -1,
  // +X face
  1, -1, -1,   1, 1, 1,    1, -1, 1,
  1, -1, -1,   1, 1, -1,   1, 1, 1,
  // -Y face
  -1, -1, -1,  1, -1, 1,   -1, -1, 1,
  -1, -1, -1,  1, -1, -1,  1, -1, 1,
  // +Y face
  -1, 1, -1,   -1, 1, 1,   1, 1, 1,
  -1, 1, -1,   1, 1, 1,    1, 1, -1,
]);

describe('mesh-geometry', () => {

  describe('meshUrl', () => {
    it('builds an app://model-mesh/<libraryId>/<modelId> URL', () => {
      expect(meshUrl('bundled', 'SAMPLE-CUBE')).to.equal('app://model-mesh/bundled/SAMPLE-CUBE');
    });

    it('URL-encodes a libraryId that is a filesystem path (slashes, spaces)', () => {
      const url = meshUrl('/Users/someone/Model Library.rbxmlib', 'M001');
      expect(url).to.equal('app://model-mesh/%2FUsers%2Fsomeone%2FModel%20Library.rbxmlib/M001');
    });
  });

  describe('computeBounds', () => {
    it('finds the exact axis-aligned bounding box of a unit cube', () => {
      const bounds = computeBounds(UNIT_CUBE);
      expect(bounds.minX).to.equal(-1);
      expect(bounds.maxX).to.equal(1);
      expect(bounds.minY).to.equal(-1);
      expect(bounds.maxY).to.equal(1);
      expect(bounds.minZ).to.equal(-1);
      expect(bounds.maxZ).to.equal(1);
      expect(bounds.width).to.equal(2);
      expect(bounds.height).to.equal(2);
      expect(bounds.depth).to.equal(2);
    });

    it('returns an inverted (Infinity-bounded) box for an empty buffer, not a crash', () => {
      const bounds = computeBounds(new Float32Array(0));
      expect(bounds.minX).to.equal(Infinity);
      expect(bounds.maxX).to.equal(-Infinity);
    });
  });

  describe('computeVolume', () => {
    it('computes the exact volume of a unit cube (edge length 2 → volume 8)', () => {
      expect(computeVolume(UNIT_CUBE)).to.be.closeTo(8, 1e-4);
    });

    it('returns 0 for an empty buffer', () => {
      expect(computeVolume(new Float32Array(0))).to.equal(0);
    });
  });
});
