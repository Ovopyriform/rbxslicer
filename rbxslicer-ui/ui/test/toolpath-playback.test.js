/**
 * toolpath-playback behavioural tests (Rule TE-1): where the print head is at a moment in the
 * print, and how the clock steps over stops. Pure functions — no DOM, no GL.
 *
 * Run: cd ui && npm test
 */

import { expect } from '@open-wc/testing';
import { advance, formatClock, layerAt, locate, skippableWaits } from '../src/components/toolpath-playback.js';

/**
 * Two 10 s layers. Layer 0 (0-10 s): a travel at 0-2 s to (0,0), an extrusion east at 2-4 s, one
 * north at 4-6 s, then nothing until 10 s. Layer 1 (10-20 s): a hop up at local 0-1 s, then an
 * extrusion west at local 1-3 s. Segment times are relative to their own layer.
 */
const BUFFERS = {
  layers: [
    { timeStart: 0, timeEnd: 10, extrusionEnd: 2, travelEnd: 1 },
    { timeStart: 10, timeEnd: 20, extrusionEnd: 3, travelEnd: 2 },
  ],
  //                 x0 y0 z0  x1 y1 z1  w  h  speed type extruder
  extrusions: new Float32Array([
    0, 0, 1, 10, 0, 1, 0.4, 0.2, 40, 0, 0,
    10, 0, 1, 10, 10, 1, 0.4, 0.2, 40, 0, 0,
    10, 10, 2, 0, 10, 2, 0.4, 0.2, 40, 0, 0,
  ]),
  travels: new Float32Array([
    5, 5, 1, 0, 0, 1,
    10, 10, 1, 10, 10, 2,
  ]),
  // extrusions' (start, end) pairs, then the travels'
  timeline: new Float32Array([2, 4, 4, 6, 1, 3, 0, 2, 0, 1]),
};

describe('toolpath-playback', () => {
  describe('layerAt', () => {
    it('is the layer that has started, so a boundary belongs to the layer it begins', () => {
      expect(layerAt(BUFFERS.layers, 0)).to.equal(0);
      expect(layerAt(BUFFERS.layers, 9.99)).to.equal(0);
      expect(layerAt(BUFFERS.layers, 10)).to.equal(1);
    });

    it('clamps outside the print instead of running off either end', () => {
      expect(layerAt(BUFFERS.layers, -5)).to.equal(0);
      expect(layerAt(BUFFERS.layers, 999)).to.equal(1);
      expect(layerAt([], 3)).to.equal(0);
    });
  });

  describe('locate', () => {
    it('puts the head part-way along the move in progress', () => {
      const at = locate(BUFFERS, 1);
      expect(at.travel.fraction).to.be.closeTo(0.5, 1e-6);
      expect(at.extrusion).to.equal(null);
      expect(at.head).to.deep.equal([2.5, 2.5, 1]);
    });

    it('lays an extrusion down progressively: it is under way, not yet finished', () => {
      const at = locate(BUFFERS, 3);
      expect(at.extrusions).to.equal(0);
      expect(at.extrusion).to.deep.equal({ index: 0, fraction: 0.5 });
      expect(at.head).to.deep.equal([5, 0, 1]);
      expect(at.travels).to.equal(1); // the travel before it is done
    });

    it('counts a segment as finished the moment its end is reached, and starts the next', () => {
      const at = locate(BUFFERS, 4);
      expect(at.extrusions).to.equal(1);
      expect(at.extrusion).to.deep.equal({ index: 1, fraction: 0 });
      expect(at.head).to.deep.equal([10, 0, 1]);
    });

    it('rests the head where the last move ended, through any time with nothing moving', () => {
      const at = locate(BUFFERS, 8);
      expect(at.extrusions).to.equal(2);
      expect(at.extrusion).to.equal(null);
      expect(at.travel).to.equal(null);
      expect(at.head).to.deep.equal([10, 10, 1]);
    });

    it('counts finished segments across layers but finds the moving one in the current layer', () => {
      const at = locate(BUFFERS, 10.5);
      expect(at.layer).to.equal(1);
      expect(at.extrusions).to.equal(2); // layer 0's two are done
      expect(at.travel).to.deep.equal({ index: 1, fraction: 0.5 });
      expect(at.head).to.deep.equal([10, 10, 1.5]);
    });

    it('finishes on the last segment: everything drawn, the head at its end', () => {
      const at = locate(BUFFERS, 20);
      expect(at.extrusions).to.equal(3);
      expect(at.travels).to.equal(2);
      expect(at.head).to.deep.equal([0, 10, 2]);
    });

    it('has no head for a layer with no moves', () => {
      const at = locate({ ...BUFFERS, layers: [{ timeStart: 0, timeEnd: 5, extrusionEnd: 0, travelEnd: 0 }] }, 2);
      expect(at.head).to.equal(null);
    });
  });

  describe('advance', () => {
    const stops = skippableWaits([
      { start: 5, end: 8, kind: 'toolChange' },
      { start: 9, end: 9, kind: 'heat' },
      { start: 12, end: 13, kind: 'dwell' },
    ]);

    it('multiplies real seconds by the speed', () => {
      expect(advance(0, 2, 10, [], 100)).to.equal(20);
    });

    it('stops at the end of the print', () => {
      expect(advance(19, 5, 1, [], 20)).to.equal(20);
    });

    it('plays a stop out in full when none are to be skipped', () => {
      expect(advance(4, 3, 1, [], 20)).to.equal(7);
    });

    it('jumps over a stop it reaches, spending the rest of the step beyond it', () => {
      expect(advance(4, 3, 1, stops, 20)).to.equal(10); // 1 s to the stop, jump to 8, 2 s on
    });

    it('jumps out of a stop it is already in without it costing time', () => {
      expect(advance(5, 1, 1, stops, 20)).to.equal(9);
      expect(advance(6, 1, 1, stops, 20)).to.equal(9);
    });

    it('jumps several stops in one big step', () => {
      expect(advance(4, 10, 1, stops, 100)).to.equal(4 + 10 + 3 + 1); // two stops of 3 s and 1 s skipped
    });

    it('does not treat a zero-length heat marker as something to jump', () => {
      expect(skippableWaits([{ start: 9, end: 9, kind: 'heat' }])).to.deep.equal([]);
    });
  });

  describe('formatClock', () => {
    it('reads m:ss, and h:mm:ss from an hour', () => {
      expect(formatClock(0)).to.equal('0:00');
      expect(formatClock(75.9)).to.equal('1:15');
      expect(formatClock(3725)).to.equal('1:02:05');
    });
  });
});
