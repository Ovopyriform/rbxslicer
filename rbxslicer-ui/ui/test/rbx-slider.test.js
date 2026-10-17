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

  describe('profile comparison', () => {
    const profileSlider = (value) => fixture(html`
      <rbx-slider label="Layer height" min="0.05" max="0.3" step="0.01" .value=${value}
        display="${value.toFixed(2)} mm" .profileValue=${0.2} profile-display="0.20 mm"
        .marks=${['0.05', '0.30']}></rbx-slider>
    `);

    it('shows nothing extra without a profileValue', async () => {
      const el = await fixture(html`<rbx-slider label="x" min="0" max="10" .value=${3} display="3"></rbx-slider>`);

      expect(el.shadowRoot.querySelector('.tick')).to.equal(null);
      expect(el.shadowRoot.querySelector('.dot')).to.equal(null);
      expect(el.shadowRoot.querySelector('.reset')).to.equal(null);
    });

    it('marks the profile value on the track but shows no dot or active reset while unchanged', async () => {
      const el = await profileSlider(0.2);

      expect(el.shadowRoot.querySelector('.tick')).to.not.equal(null);
      expect(el.shadowRoot.querySelector('.dot')).to.equal(null);
      expect(el.shadowRoot.querySelector('.reset').disabled).to.equal(true);
      expect(el.shadowRoot.querySelector('.readout').classList.contains('modified')).to.equal(false);
    });

    it('flags a changed value with a dot naming the profile value, and tints the readout', async () => {
      const el = await profileSlider(0.15);

      expect(el.shadowRoot.querySelector('.dot').title).to.equal('Changed from profile (0.20 mm)');
      expect(el.shadowRoot.querySelector('.readout').classList.contains('modified')).to.equal(true);
      expect(el.shadowRoot.querySelector('.thumb').classList.contains('modified')).to.equal(true);
    });

    it('treats a difference under 0.2% of the range as unchanged', async () => {
      const el = await profileSlider(0.2004);

      expect(el.shadowRoot.querySelector('.dot')).to.equal(null);
    });

    it('fires slider-reset with the profile value from the reset button', async () => {
      const el = await profileSlider(0.15);
      let detail = null;
      el.addEventListener('slider-reset', (e) => { detail = e.detail; });

      const reset = el.shadowRoot.querySelector('.reset');
      expect(reset.disabled).to.equal(false);
      expect(reset.title).to.equal('Reset to profile (0.20 mm)');
      reset.click();

      expect(detail).to.deep.equal({ profileValue: 0.2 });
    });

    it('renders the end-caption marks', async () => {
      const el = await profileSlider(0.2);

      expect([...el.shadowRoot.querySelectorAll('.marks span')].map((n) => n.textContent)).to.deep.equal(['0.05', '0.30']);
    });
  });

  describe('slider-commit', () => {
    const sliderAt = (value) => fixture(html`
      <rbx-slider min="0" max="10" step="1" .value=${value} display="${value}"></rbx-slider>
    `);

    it('fires immediately after a key step, carrying the stepped value', async () => {
      const el = await sliderAt(4);
      const commits = [];
      el.addEventListener('slider-commit', (e) => commits.push(e.detail.value));

      el.shadowRoot.querySelector('.track').dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowRight', cancelable: true }));

      expect(commits).to.deep.equal([5]);
    });

    it('does not fire for a key that is already at the limit', async () => {
      const el = await sliderAt(10);
      const commits = [];
      el.addEventListener('slider-commit', (e) => commits.push(e.detail.value));

      el.shadowRoot.querySelector('.track').dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowRight', cancelable: true }));

      expect(commits).to.deep.equal([]);
    });

    it('waits for the pointer release, then commits the last dragged value once', async () => {
      const el = await sliderAt(4);
      const track = el.shadowRoot.querySelector('.track');
      track.getBoundingClientRect = () => ({ left: 0, width: 100 });
      track.setPointerCapture = () => {};
      const changes = [];
      const commits = [];
      el.addEventListener('slider-change', (e) => { changes.push(e.detail.value); el.value = e.detail.value; });
      el.addEventListener('slider-commit', (e) => commits.push(e.detail.value));

      track.dispatchEvent(new PointerEvent('pointerdown', { clientX: 60, pointerId: 1 }));
      track.dispatchEvent(new PointerEvent('pointermove', { clientX: 80, buttons: 1, pointerId: 1 }));
      expect(changes).to.deep.equal([6, 8]);
      expect(commits).to.deep.equal([]); // still dragging

      track.dispatchEvent(new PointerEvent('pointerup', { pointerId: 1 }));

      expect(commits).to.deep.equal([8]);
    });

    it('does not commit a pointer release that changed nothing', async () => {
      const el = await sliderAt(5);
      const track = el.shadowRoot.querySelector('.track');
      track.getBoundingClientRect = () => ({ left: 0, width: 100 });
      track.setPointerCapture = () => {};
      const commits = [];
      el.addEventListener('slider-commit', (e) => commits.push(e.detail.value));

      track.dispatchEvent(new PointerEvent('pointerdown', { clientX: 50, pointerId: 1 })); // lands on 5 = current value
      track.dispatchEvent(new PointerEvent('pointerup', { pointerId: 1 }));

      expect(commits).to.deep.equal([]);
    });
  });

});
