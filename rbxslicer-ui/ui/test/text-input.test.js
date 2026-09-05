/**
 * text-input behavioral tests (Rule TE-1).
 *
 * Run: cd ui && npm test
 */

import { html, fixture, expect } from '@open-wc/testing';
import '../src/design-system/text-input.js';

describe('text-input', () => {

  it('dispatches input-change with the new value on keystroke', async () => {
    const el = await fixture(html`<text-input value="foo"></text-input>`);
    const input = el.shadowRoot.querySelector('input');

    let detail = null;
    el.addEventListener('input-change', (e) => { detail = e.detail; });
    input.value = 'foobar';
    input.dispatchEvent(new Event('input'));

    expect(detail).to.deep.equal({ value: 'foobar' });
  });

  it('renders label, help, and suffix when provided', async () => {
    const el = await fixture(html`
      <text-input value="1.75" label="Diameter" help="mm" suffix=" mm"></text-input>
    `);
    expect(el.shadowRoot.querySelector('label').textContent).to.equal('Diameter');
    expect(el.shadowRoot.querySelector('.help').textContent).to.equal('mm');
    expect(el.shadowRoot.querySelector('.suffix').textContent).to.equal(' mm');
  });

  it('does not render label/help/suffix when absent', async () => {
    const el = await fixture(html`<text-input value="x"></text-input>`);
    expect(el.shadowRoot.querySelector('label')).to.not.exist;
    expect(el.shadowRoot.querySelector('.help')).to.not.exist;
    expect(el.shadowRoot.querySelector('.suffix')).to.not.exist;
  });

  it('disables the inner input when disabled', async () => {
    const el = await fixture(html`<text-input value="x" disabled></text-input>`);
    expect(el.shadowRoot.querySelector('input').disabled).to.equal(true);
  });

  it('focus() lands on the inner input (delegatesFocus, Rule A-4)', async () => {
    const el = await fixture(html`<text-input value="x"></text-input>`);
    el.focus();
    expect(el.shadowRoot.activeElement).to.equal(el.shadowRoot.querySelector('input'));
  });

  describe('bounds', () => {

    it('reaches the inner input as min/max/step attributes when set, and is absent when not', async () => {
      const bounded = await fixture(html`<text-input value="1.75" min="1.65" max="1.85" step="0.01"></text-input>`);
      const boundedInput = bounded.shadowRoot.querySelector('input');
      expect(boundedInput.getAttribute('min')).to.equal('1.65');
      expect(boundedInput.getAttribute('max')).to.equal('1.85');
      expect(boundedInput.getAttribute('step')).to.equal('0.01');

      const unbounded = await fixture(html`<text-input value="x"></text-input>`);
      const unboundedInput = unbounded.shadowRoot.querySelector('input');
      expect(unboundedInput.hasAttribute('min')).to.equal(false);
      expect(unboundedInput.hasAttribute('max')).to.equal(false);
      expect(unboundedInput.hasAttribute('step')).to.equal(false);
    });

    it('clamps an above-max commit down to max', async () => {
      const el = await fixture(html`<text-input value="220" min="170" max="300" step="1"></text-input>`);
      const input = el.shadowRoot.querySelector('input');
      let detail = null;
      el.addEventListener('input-commit', (e) => { detail = e.detail; });

      input.value = '999';
      input.dispatchEvent(new Event('change'));
      await el.updateComplete;

      expect(detail).to.deep.equal({ value: '300' });
      expect(input.value).to.equal('300');
    });

    it('clamps a below-min commit up to min', async () => {
      const el = await fixture(html`<text-input value="220" min="170" max="300" step="1"></text-input>`);
      const input = el.shadowRoot.querySelector('input');
      let detail = null;
      el.addEventListener('input-commit', (e) => { detail = e.detail; });

      input.value = '20';
      input.dispatchEvent(new Event('change'));

      expect(detail).to.deep.equal({ value: '170' });
    });

    it('snaps an off-step commit to the nearest step', async () => {
      const el = await fixture(html`<text-input value="1.75" min="1.65" max="1.85" step="0.01"></text-input>`);
      const input = el.shadowRoot.querySelector('input');
      let detail = null;
      el.addEventListener('input-commit', (e) => { detail = e.detail; });

      input.value = '1.713';
      input.dispatchEvent(new Event('change'));

      expect(detail).to.deep.equal({ value: '1.71' });
    });

    it('reverts to the last good value and emits nothing when the commit is empty', async () => {
      const el = await fixture(html`<text-input value="220" min="170" max="300" step="1"></text-input>`);
      const input = el.shadowRoot.querySelector('input');
      let fired = false;
      el.addEventListener('input-commit', () => { fired = true; });

      input.value = '';
      input.dispatchEvent(new Event('change'));
      await el.updateComplete;

      expect(fired).to.equal(false);
      expect(input.value).to.equal('220');
    });

    it('visibly re-corrects the input when the same out-of-range value is entered twice', async () => {
      const el = await fixture(html`<text-input value="220" min="170" max="300" step="1"></text-input>`);
      const input = el.shadowRoot.querySelector('input');

      input.value = '999';
      input.dispatchEvent(new Event('change'));
      await el.updateComplete;
      expect(input.value).to.equal('300');

      input.value = '999';
      input.dispatchEvent(new Event('change'));
      await el.updateComplete;
      expect(input.value).to.equal('300');
    });

    it('an unbounded text field keeps firing input-change per keystroke and never fires input-commit', async () => {
      const el = await fixture(html`<text-input value="foo" type="text"></text-input>`);
      const input = el.shadowRoot.querySelector('input');
      let changeCount = 0;
      let commitFired = false;
      el.addEventListener('input-change', () => { changeCount += 1; });
      el.addEventListener('input-commit', () => { commitFired = true; });

      input.value = 'foobar';
      input.dispatchEvent(new Event('input'));
      input.dispatchEvent(new Event('change'));

      expect(changeCount).to.equal(1);
      expect(commitFired).to.equal(false);
    });

  });

});
