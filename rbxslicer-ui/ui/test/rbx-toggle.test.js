/**
 * rbx-toggle behavioral tests (Rule TE-1).
 *
 * Run: cd ui && npm test
 */

import { html, fixture, expect } from '@open-wc/testing';
import '../src/design-system/rbx-toggle.js';

describe('rbx-toggle', () => {

  it('dispatches toggle-change with the flipped value on click', async () => {
    const el = await fixture(html`<rbx-toggle></rbx-toggle>`);
    let detail = null;
    el.addEventListener('toggle-change', (e) => { detail = e.detail; });

    el.shadowRoot.querySelector('.track').click();

    expect(detail).to.deep.equal({ checked: true });
  });

  it('dispatches toggle-change on Space and Enter', async () => {
    const el = await fixture(html`<rbx-toggle checked></rbx-toggle>`);
    const track = el.shadowRoot.querySelector('.track');
    let count = 0;
    el.addEventListener('toggle-change', () => { count += 1; });

    track.dispatchEvent(new KeyboardEvent('keydown', { key: ' ', cancelable: true }));
    track.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', cancelable: true }));

    expect(count).to.equal(2);
  });

  it('does not dispatch when disabled', async () => {
    const el = await fixture(html`<rbx-toggle disabled></rbx-toggle>`);
    let fired = false;
    el.addEventListener('toggle-change', () => { fired = true; });

    el.shadowRoot.querySelector('.track').click();

    expect(fired).to.equal(false);
  });

  it('sets tabindex to -1 when disabled, 0 otherwise', async () => {
    const enabled = await fixture(html`<rbx-toggle></rbx-toggle>`);
    const disabled = await fixture(html`<rbx-toggle disabled></rbx-toggle>`);
    expect(enabled.shadowRoot.querySelector('.track').getAttribute('tabindex')).to.equal('0');
    expect(disabled.shadowRoot.querySelector('.track').getAttribute('tabindex')).to.equal('-1');
  });

  it('reflects checked state via role=switch and aria-checked', async () => {
    const el = await fixture(html`<rbx-toggle checked></rbx-toggle>`);
    const track = el.shadowRoot.querySelector('.track');
    expect(track.getAttribute('role')).to.equal('switch');
    expect(track.getAttribute('aria-checked')).to.equal('true');
  });

});
