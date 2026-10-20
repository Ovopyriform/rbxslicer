/**
 * live-gcode-log behavioural tests (Rule TE-1): the lines around the one the printer is running,
 * with that one marked and the next two faded.
 *
 * Run: cd ui && npm test
 */

import { html, fixture, expect } from '@open-wc/testing';
import '../src/components/live-gcode-log.js';

const LINES = [
  { line: 38, text: 'G1 X105.20 Y89.40 E2.4801 F2400 ; outer wall' },
  { line: 39, text: 'G1 X106.80 Y91.10 E2.4892 F2400' },
  { line: 40, text: 'G1 X108.40 Y89.40 E2.4983 F2400' },
  { line: 41, text: 'G1 X110.00 Y91.10 E2.5074 F2400' },
  { line: 42, text: 'G1 X111.60 Y89.40 E2.5165 F2400' },
  { line: 43, text: 'G1 X113.20 Y91.10 E2.5256 F2400' },
];

const rows = (el) => [...el.shadowRoot.querySelectorAll('.row')];

describe('live-gcode-log', () => {
  it('shows every line it is given, comments and all, in order', async () => {
    const el = await fixture(html`<live-gcode-log .lines=${LINES} .current=${41}></live-gcode-log>`);

    expect(rows(el).map((r) => r.textContent)).to.deep.equal(LINES.map((l) => l.text));
  });

  it('marks the line being run, fades the next two and leaves the ones already run plain', async () => {
    const el = await fixture(html`<live-gcode-log .lines=${LINES} .current=${41}></live-gcode-log>`);

    expect(rows(el).map((r) => r.className)).to.deep.equal(
      ['row', 'row', 'row', 'row current', 'row next-1', 'row next-2']);
  });

  it('follows the printer\'s line number as it moves', async () => {
    const el = await fixture(html`<live-gcode-log .lines=${LINES} .current=${41}></live-gcode-log>`);

    el.current = 38;
    await el.updateComplete;

    expect(rows(el).map((r) => r.className)).to.deep.equal(
      ['row current', 'row next-1', 'row next-2', 'row', 'row', 'row']);
  });

  it('highlights nothing before the printer has taken its first line', async () => {
    const el = await fixture(html`<live-gcode-log .lines=${LINES.slice(0, 3)} .current=${0}></live-gcode-log>`);

    expect(rows(el).map((r) => r.className)).to.deep.equal(['row', 'row', 'row']);
  });

  it('renders an empty box for no lines, without throwing', async () => {
    const el = await fixture(html`<live-gcode-log></live-gcode-log>`);

    expect(rows(el)).to.have.length(0);
  });

  it('is display only: nothing in it can take focus', async () => {
    const el = await fixture(html`<live-gcode-log .lines=${LINES} .current=${41}></live-gcode-log>`);

    expect(el.shadowRoot.querySelectorAll('[tabindex], button, a, input')).to.have.length(0);
  });
});
