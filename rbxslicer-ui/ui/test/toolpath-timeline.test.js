/**
 * toolpath-timeline behavioural tests (Rule TE-1): the playback bar reports what the person did
 * (play, restart, seek, speed, include waits), marks every stop in the layer, and changes nothing
 * itself.
 *
 * Run: cd ui && npm test
 */

import { html, fixture, expect } from '@open-wc/testing';
import '../src/components/toolpath-timeline.js';

const WAITS = [
  { start: 0, end: 60, kind: 'homing' }, // before this layer
  { start: 104, end: 105, kind: 'toolChange' },
  { start: 110, end: 110, kind: 'heat' },
  { start: 118, end: 123, kind: 'dwell' }, // runs past the end of the layer
];

async function mounted(props = {}) {
  const el = await fixture(html`<toolpath-timeline style="display:block;width:560px" .start=${100} .end=${120} .time=${props.time ?? 105}
    .waits=${WAITS} .playing=${props.playing ?? false} .speed=${props.speed ?? 10}
    .includeWaits=${props.includeWaits ?? false}></toolpath-timeline>`);
  const events = [];
  for (const name of ['playback-toggle', 'playback-restart', 'time-change', 'speed-change', 'include-waits-change']) {
    el.addEventListener(name, (e) => events.push([name, e.detail]));
  }
  return { el, events, track: el.shadowRoot.querySelector('.track') };
}

const key = (track, k, init = {}) => track.dispatchEvent(new KeyboardEvent('keydown', { key: k, bubbles: true, cancelable: true, ...init }));

describe('toolpath-timeline', () => {
  it('marks the stops inside the layer: a band as wide as the stop, a tick for a zero-length one', async () => {
    const { el } = await mounted();
    const bands = [...el.shadowRoot.querySelectorAll('.band')];
    const ticks = [...el.shadowRoot.querySelectorAll('.tick')];

    expect(bands, 'homing is before the layer and is not drawn; the dwell is clipped to the layer').to.have.length(2);
    expect(ticks).to.have.length(1);
    expect(bands[0].title).to.equal('Tool change · 1.0 s');
    expect(bands[0].style.left).to.equal('20%');
    expect(bands[0].style.width).to.equal('5%');
    expect(bands[1].title).to.equal('Dwell · 5.0 s');
    expect(ticks[0].title).to.contain('Heat wait');
    expect(ticks[0].style.left).to.equal('50%');
  });

  it('shows the time into the layer against the length of the layer, and where the playhead is', async () => {
    const { el } = await mounted({ time: 105 });
    expect(el.shadowRoot.querySelector('.readout').textContent.replace(/\s+/g, ' ').trim()).to.equal('0:05 / 0:20');
    expect(el.shadowRoot.querySelector('.playhead').style.left).to.equal('25%');
  });

  it('offers play while paused and pause while playing, and fires the toggle either way', async () => {
    const paused = await mounted();
    const buttons = () => [...paused.el.shadowRoot.querySelectorAll('icon-button')];
    expect(buttons().map((b) => b.icon)).to.deep.equal(['reset', 'play']);
    buttons()[1].click();
    expect(paused.events).to.deep.equal([['playback-toggle', {}]]);

    const playing = await mounted({ playing: true });
    expect([...playing.el.shadowRoot.querySelectorAll('icon-button')].map((b) => b.icon)).to.deep.equal(['reset', 'pause']);
  });

  it('fires restart', async () => {
    const { el, events } = await mounted();
    el.shadowRoot.querySelectorAll('icon-button')[0].click();
    expect(events).to.deep.equal([['playback-restart', {}]]);
  });

  it('seeks to where the track is pressed, clamped into the layer, and nothing changes locally', async () => {
    const { el, events, track } = await mounted();
    const rect = track.getBoundingClientRect();
    track.dispatchEvent(new PointerEvent('pointerdown', { button: 0, pointerId: 1, clientX: rect.left + rect.width * 0.75, bubbles: true }));
    expect(events).to.have.length(1);
    expect(events[0][0]).to.equal('time-change');
    expect(events[0][1].time).to.be.closeTo(115, 0.5);
    expect(el.time, 'the parent owns the clock').to.equal(105);

    track.dispatchEvent(new PointerEvent('pointerdown', { button: 0, pointerId: 1, clientX: rect.right + 500, bubbles: true }));
    expect(events[1][1].time).to.equal(120);
  });

  it('steps with the arrow keys (a second, or ten with Shift), jumps with Home/End, and stays in the layer', async () => {
    const { events, track } = await mounted({ time: 105 });
    key(track, 'ArrowRight');
    key(track, 'ArrowLeft', { shiftKey: true });
    key(track, 'End');
    key(track, 'Home');
    key(track, 'Tab');
    expect(events.map((e) => e[1].time)).to.deep.equal([106, 100, 120, 100]);
  });

  it('reports the chosen speed as a number, listing the speeds with the current one selected', async () => {
    const { el, events } = await mounted({ speed: 10 });
    const select = el.shadowRoot.querySelector('select');
    expect(select.value).to.equal('10');
    expect([...select.options].map((o) => o.textContent.trim())).to.include.members(['1×', '10×', '100×']);

    select.value = '50';
    select.dispatchEvent(new Event('change', { bubbles: true }));
    expect(events).to.deep.equal([['speed-change', { speed: 50 }]]);
  });

  it('reports the include-waits switch, from the switch or its label', async () => {
    const { el, events } = await mounted({ includeWaits: false });
    el.shadowRoot.querySelector('rbx-toggle').shadowRoot.querySelector('.track').click();
    el.shadowRoot.querySelector('.waits span').click();
    expect(events).to.deep.equal([['include-waits-change', { value: true }], ['include-waits-change', { value: true }]]);
  });
});
