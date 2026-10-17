/**
 * preview-format behavioural tests (Rule TE-1): the wording of the Preview estimate and layer
 * readouts. Pure functions, no DOM.
 *
 * Run: cd ui && npm test
 */

import { expect } from '@open-wc/testing';
import { formatDuration, formatFilament, formatLength } from '../src/components/preview-format.js';

describe('formatDuration', () => {
  it('reads hours and minutes for an hour or more, minutes and seconds for a minute or more', () => {
    expect(formatDuration(2 * 3600 + 47 * 60)).to.equal('2h 47m');
    expect(formatDuration(72)).to.equal('1m 12s');
    expect(formatDuration(45)).to.equal('45s');
    expect(formatDuration(0)).to.equal('0s');
  });

  it('never reads 60 minutes: it rolls into the next hour', () => {
    expect(formatDuration(3600 + 59 * 60 + 40)).to.equal('2h 0m');
  });

  it('treats a negative or fractional value sensibly', () => {
    expect(formatDuration(-5)).to.equal('0s');
    expect(formatDuration(59.6)).to.equal('1m 0s');
  });
});

describe('formatLength', () => {
  it('uses metres, and centimetres below a metre', () => {
    expect(formatLength(7.14)).to.equal('7.1 m');
    expect(formatLength(0.42)).to.equal('42 cm');
  });
});

describe('formatFilament', () => {
  it('sums weight and length across reels', () => {
    expect(formatFilament([
      { lengthM: 5, grams: 12 }, { lengthM: 2.14, grams: 9.5 },
    ])).to.equal('21.5 g · 7.1 m');
  });

  it('drops the weight rather than understate it when any reel\'s density is unknown', () => {
    expect(formatFilament([{ lengthM: 5, grams: 12 }, { lengthM: 2, grams: null }])).to.equal('7.0 m');
  });

  it('reads a dash with no reels', () => {
    expect(formatFilament([])).to.equal('—');
  });
});
