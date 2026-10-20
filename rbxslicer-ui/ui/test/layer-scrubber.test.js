/**
 * layer-scrubber behavioural tests (Rule TE-1): the Preview layer slider reports a new layer on
 * drag and keys, stays within range, and shows 1-based numbers for a 0-based index.
 *
 * Run: cd ui && npm test
 */

import { html, fixture, expect } from '@open-wc/testing';
import '../src/components/layer-scrubber.js';

async function mounted(count = 10, value = 4) {
  const el = await fixture(html`<layer-scrubber style="display:block;width:56px;height:400px" .count=${count} .value=${value}></layer-scrubber>`);
  const changes = [];
  el.addEventListener('layer-change', (e) => changes.push(e.detail.layer));
  return { el, changes, track: el.shadowRoot.querySelector('.track') };
}

const key = (track, k) => track.dispatchEvent(new KeyboardEvent('keydown', { key: k, bubbles: true, cancelable: true }));

describe('layer-scrubber', () => {
  it('shows the top layer and the selected layer as 1-based numbers', async () => {
    const { el, track } = await mounted(138, 41);
    const numbers = [...el.shadowRoot.querySelectorAll('.number')].map((n) => n.textContent);
    expect(numbers).to.deep.equal(['138', '42']);
    expect(track.getAttribute('aria-valuenow')).to.equal('42');
    expect(track.getAttribute('aria-valuemax')).to.equal('138');
    expect(track.getAttribute('aria-valuetext')).to.equal('Layer 42 of 138');
  });

  it('steps with the arrow keys, pages by ten, and jumps with Home/End', async () => {
    const { track, changes } = await mounted(100, 50);
    key(track, 'ArrowUp');
    key(track, 'ArrowDown');
    key(track, 'PageUp');
    key(track, 'PageDown');
    key(track, 'Home');
    key(track, 'End');
    expect(changes).to.deep.equal([51, 49, 60, 40, 0, 99]);
  });

  it('does not report a change when already at the limit', async () => {
    const top = await mounted(10, 9);
    key(top.track, 'ArrowUp');
    key(top.track, 'End');
    expect(top.changes).to.deep.equal([]);
    const bottom = await mounted(10, 0);
    key(bottom.track, 'ArrowDown');
    key(bottom.track, 'Home');
    expect(bottom.changes).to.deep.equal([]);
  });

  it('picks the layer under the pointer: the bottom of the track is layer 1, the top the last', async () => {
    const { track, changes } = await mounted(11, 5);
    const rect = track.getBoundingClientRect();
    const press = (y) => track.dispatchEvent(new PointerEvent('pointerdown', {
      clientX: rect.left + 2, clientY: y, button: 0, pointerId: 1, bubbles: true,
    }));
    press(rect.top + rect.height * 0.1); // 90% of the way up
    press(rect.bottom + 50); // dragged past the bottom clamps
    press(rect.top - 50); // …and past the top
    expect(changes).to.deep.equal([9, 0, 10]);
  });

  it('renders nothing without layers', async () => {
    const { el } = await mounted(0, 0);
    expect(el.shadowRoot.querySelector('.card')).to.equal(null);
  });
});

describe('layer-scrubber readonly', () => {
  async function display(value = 41) {
    const el = await fixture(html`<layer-scrubber readonly caption="printing" style="display:block;width:56px;height:400px"
      .count=${138} .value=${value}></layer-scrubber>`);
    const changes = [];
    el.addEventListener('layer-change', (e) => changes.push(e.detail.layer));
    return { el, changes, track: el.shadowRoot.querySelector('.track') };
  }

  it('follows its value but is informational: a progressbar, not a focusable slider', async () => {
    const { el, track } = await display();
    expect(track.getAttribute('role')).to.equal('progressbar');
    expect(track.hasAttribute('tabindex')).to.equal(false);
    expect(track.getAttribute('aria-valuetext')).to.equal('Layer 42 of 138');
    expect([...el.shadowRoot.querySelectorAll('.number')].map((n) => n.textContent)).to.deep.equal(['138', '42']);

    el.value = 99;
    await el.updateComplete;
    expect(el.shadowRoot.querySelector('.track').getAttribute('aria-valuetext')).to.equal('Layer 100 of 138');
  });

  it('fires nothing on a press, a drag or a key', async () => {
    const { track, changes } = await display();
    const rect = track.getBoundingClientRect();
    track.dispatchEvent(new PointerEvent('pointerdown', {
      clientX: rect.left + 2, clientY: rect.top + 5, button: 0, pointerId: 1, bubbles: true,
    }));
    track.dispatchEvent(new PointerEvent('pointermove', {
      clientX: rect.left + 2, clientY: rect.top + 50, pointerId: 1, bubbles: true,
    }));
    for (const k of ['ArrowUp', 'ArrowDown', 'PageUp', 'Home', 'End'])
      track.dispatchEvent(new KeyboardEvent('keydown', { key: k, bubbles: true, cancelable: true }));
    expect(changes).to.deep.equal([]);
  });

  it('shows the caption it is given under the number', async () => {
    const { el } = await display();
    expect(el.shadowRoot.querySelector('.caption').textContent).to.equal('printing');
  });

  it('is the scrubbable slider again without the attribute, captioned "layer"', async () => {
    const el = await fixture(html`<layer-scrubber .count=${10} .value=${3}></layer-scrubber>`);
    expect(el.shadowRoot.querySelector('.track').getAttribute('role')).to.equal('slider');
    expect(el.shadowRoot.querySelector('.caption').textContent).to.equal('layer');
  });
});
