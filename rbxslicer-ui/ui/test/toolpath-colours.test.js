/**
 * toolpath-colours behavioural tests (Rule TE-1): how a segment of the toolpath is coloured in each
 * mode — the rules the Preview legend promises. Pure functions, no DOM.
 *
 * Run: cd ui && npm test
 */

import { expect } from '@open-wc/testing';
import { EXTRUSION_STRIDE, colourExtrusions, parseCssColour, speedColour } from '../src/components/toolpath-colours.js';

const PALETTE = {
  types: [[1, 0, 0], [2, 0, 0], [3, 0, 0], [4, 0, 0], [5, 0, 0], [6, 0, 0]],
  reels: [[10, 10, 10], [20, 20, 20]],
  speed: [[0, 0, 0], [100, 100, 100]],
};

/** A buffer of segments, each given as `{speed, type, extruder}`. */
function segments(...rows) {
  const data = new Float32Array(rows.length * EXTRUSION_STRIDE);
  rows.forEach((r, i) => {
    data[i * EXTRUSION_STRIDE + 8] = r.speed ?? 0;
    data[i * EXTRUSION_STRIDE + 9] = r.type ?? 0;
    data[i * EXTRUSION_STRIDE + 10] = r.extruder ?? 0;
  });
  return data;
}

const colours = (bytes) => Array.from({ length: bytes.length / 4 }, (_, i) => Array.from(bytes.slice(i * 4, i * 4 + 4)));

describe('colourExtrusions', () => {
  it('colours by feature type', () => {
    const data = segments({ type: 0 }, { type: 2 }, { type: 5 });
    expect(colours(colourExtrusions(data, 3, 'type', PALETTE, { min: 0, max: 0 })))
      .to.deep.equal([[1, 0, 0, 255], [3, 0, 0, 255], [6, 0, 0, 255]]);
  });

  it('colours by the reel of the extruder that printed it: E is the first reel, D the second', () => {
    const data = segments({ extruder: 0 }, { extruder: 1 });
    expect(colours(colourExtrusions(data, 2, 'reel', PALETTE, { min: 0, max: 0 })))
      .to.deep.equal([[10, 10, 10, 255], [20, 20, 20, 255]]);
  });

  it('colours by speed, slowest to fastest across the print\'s own range', () => {
    const data = segments({ speed: 10 }, { speed: 30 }, { speed: 50 });
    const [slow, mid, fast] = colours(colourExtrusions(data, 3, 'speed', PALETTE, { min: 10, max: 50 }));
    expect(slow.slice(0, 3)).to.deep.equal([0, 0, 0]);
    expect(fast.slice(0, 3)).to.deep.equal([100, 100, 100]);
    expect(mid[0]).to.be.within(48, 52); // halfway, to the ramp's 256-step resolution
  });

  it('shows a print at one constant speed as the slow end rather than dividing by zero', () => {
    const data = segments({ speed: 40 }, { speed: 40 });
    expect(colours(colourExtrusions(data, 2, 'speed', PALETTE, { min: 40, max: 40 })).map((c) => c[0]))
      .to.deep.equal([0, 0]);
  });

  it('colours only the segments asked for, and reuses a given buffer', () => {
    const data = segments({ type: 1 }, { type: 1 }, { type: 1 });
    const out = new Uint8Array(12);
    const result = colourExtrusions(data, 2, 'type', PALETTE, { min: 0, max: 0 }, out);
    expect(result).to.equal(out);
    expect(colours(out).map((c) => c[3])).to.deep.equal([255, 255, 0]); // the third was left alone
  });

  it('falls back to a neutral colour for a type or extruder it does not know', () => {
    const data = segments({ type: 9, extruder: 7 });
    expect(colours(colourExtrusions(data, 1, 'type', PALETTE, { min: 0, max: 0 }))[0].slice(0, 3)).to.deep.equal([5, 0, 0]);
    expect(colours(colourExtrusions(data, 1, 'reel', PALETTE, { min: 0, max: 0 }))[0].slice(0, 3)).to.deep.equal([10, 10, 10]);
  });
});

describe('speedColour', () => {
  it('interpolates evenly between stops and clamps outside 0…1', () => {
    const stops = [[0, 0, 0], [100, 0, 0], [100, 100, 0]];
    expect(speedColour(0.25, stops)).to.deep.equal([50, 0, 0]);
    expect(speedColour(0.75, stops)).to.deep.equal([100, 50, 0]);
    expect(speedColour(-1, stops)).to.deep.equal([0, 0, 0]);
    expect(speedColour(2, stops)).to.deep.equal([100, 100, 0]);
  });
});

describe('parseCssColour', () => {
  it('reads hex and rgb()/rgba() as the design tokens write them', () => {
    expect(parseCssColour('#D85A30')).to.deep.equal({ rgb: [216, 90, 48], alpha: 1 });
    expect(parseCssColour(' #fa0 ')).to.deep.equal({ rgb: [255, 170, 0], alpha: 1 });
    expect(parseCssColour('rgba(24, 95, 165, 0.5)')).to.deep.equal({ rgb: [24, 95, 165], alpha: 0.5 });
    expect(parseCssColour('rgb(1,2,3)')).to.deep.equal({ rgb: [1, 2, 3], alpha: 1 });
  });

  it('returns null for anything else rather than guessing', () => {
    expect(parseCssColour('')).to.equal(null);
    expect(parseCssColour(null)).to.equal(null);
    expect(parseCssColour('var(--info)')).to.equal(null);
    expect(parseCssColour('#12')).to.equal(null);
    expect(parseCssColour('rgb(a, b, c)')).to.equal(null);
  });
});
