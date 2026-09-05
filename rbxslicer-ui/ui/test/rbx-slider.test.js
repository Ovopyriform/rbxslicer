/**
 * rbx-slider behavioral tests (Rule TE-1).
 *
 * Run: cd ui && npm test
 */

import { html, fixture, expect } from '@open-wc/testing';
import '../src/design-system/rbx-slider.js';

describe('rbx-slider', () => {

  it('steps up/down by `step` on ArrowRight/ArrowLeft', async () => {
    const el = await fixture(html`
      <rbx-slider min="0.8" max="1.2" step="0.01" .value=${1.0} display="1.00×"></rbx-slider>
    `);
    const track = el.shadowRoot.querySelector('.track');
    let detail = null;
    el.addEventListener('slider-change', (e) => { detail = e.detail; });

    track.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowRight', cancelable: true }));
    expect(detail.value).to.be.closeTo(1.01, 0.001);

    track.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowLeft', cancelable: true }));
    expect(detail.value).to.be.closeTo(0.99, 0.001);
  });

  it('clamps to min/max and never exceeds them', async () => {
    const el = await fixture(html`
      <rbx-slider min="0.8" max="1.2" step="0.01" .value=${1.2} display="1.20×"></rbx-slider>
    `);
    const track = el.shadowRoot.querySelector('.track');
    let detail = null;
    el.addEventListener('slider-change', (e) => { detail = e.detail; });

    track.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowRight', cancelable: true }));

    expect(detail).to.equal(null); // already at max — no-op emit guard
  });

  it('Home/End jump to min/max', async () => {
    const el = await fixture(html`
      <rbx-slider min="0.8" max="1.2" step="0.01" .value=${1.0} display="1.00×"></rbx-slider>
    `);
    const track = el.shadowRoot.querySelector('.track');
    let detail = null;
    el.addEventListener('slider-change', (e) => { detail = e.detail; });

    track.dispatchEvent(new KeyboardEvent('keydown', { key: 'End', cancelable: true }));
    expect(detail.value).to.equal(1.2);

    track.dispatchEvent(new KeyboardEvent('keydown', { key: 'Home', cancelable: true }));
    expect(detail.value).to.equal(0.8);
  });

  it('exposes aria-valuemin/max/now for the current range and value', async () => {
    const el = await fixture(html`
      <rbx-slider min="0.8" max="1.2" step="0.01" .value=${1.05} display="1.05×"></rbx-slider>
    `);
    const track = el.shadowRoot.querySelector('.track');
    expect(track.getAttribute('aria-valuemin')).to.equal('0.8');
    expect(track.getAttribute('aria-valuemax')).to.equal('1.2');
    expect(track.getAttribute('aria-valuenow')).to.equal('1.05');
  });

  it('does not dispatch when disabled', async () => {
    const el = await fixture(html`
      <rbx-slider min="0.8" max="1.2" step="0.01" .value=${1.0} disabled></rbx-slider>
    `);
    const track = el.shadowRoot.querySelector('.track');
    let fired = false;
    el.addEventListener('slider-change', () => { fired = true; });

    track.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowRight', cancelable: true }));

    expect(fired).to.equal(false);
  });

  it('_valueAt clamps to step and range from a raw clientX/rect pair', async () => {
    const el = await fixture(html`
      <rbx-slider min="0" max="10" step="1"></rbx-slider>
    `);
    const rect = { left: 0, width: 100 };

    expect(el._valueAt(50, rect)).to.equal(5);
    expect(el._valueAt(-50, rect)).to.equal(0);
    expect(el._valueAt(500, rect)).to.equal(10);
  });

});
