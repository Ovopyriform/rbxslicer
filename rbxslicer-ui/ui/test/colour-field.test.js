/**
 * colour-field behavioral tests (Rule TE-1).
 *
 * Run: cd ui && npm test
 */

import { html, fixture, expect } from '@open-wc/testing';
import '../src/design-system/colour-field.js';

describe('colour-field', () => {

  it('opens the popover when the pencil button is clicked', async () => {
    const el = await fixture(html`<colour-field value="D85A30"></colour-field>`);
    expect(el.shadowRoot.querySelector('.popover')).to.not.exist;

    el.shadowRoot.querySelector('icon-button').shadowRoot.querySelector('button').click();
    await el.updateComplete;

    expect(el.shadowRoot.querySelector('.popover')).to.exist;
  });

  it('emits a bare uppercase hex when a swatch is clicked', async () => {
    const el = await fixture(html`<colour-field value="000000"></colour-field>`);
    el.shadowRoot.querySelector('icon-button').shadowRoot.querySelector('button').click();
    await el.updateComplete;

    let detail = null;
    el.addEventListener('colour-change', (e) => { detail = e.detail; });
    el.shadowRoot.querySelector('.swatches button[title="#D85A30"]').click();

    expect(detail.value).to.equal('D85A30');
    expect(detail.value).to.not.contain('#');
  });

  it('accepts a pasted "#RRGGBB" hex and emits it bare and uppercase', async () => {
    const el = await fixture(html`<colour-field value="000000"></colour-field>`);
    el.shadowRoot.querySelector('icon-button').shadowRoot.querySelector('button').click();
    await el.updateComplete;

    const input = el.shadowRoot.querySelector('.hex-entry input');
    input.value = '#d85a30';
    input.dispatchEvent(new Event('input'));

    let detail = null;
    el.addEventListener('colour-change', (e) => { detail = e.detail; });
    input.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', cancelable: true }));

    expect(detail.value).to.equal('D85A30');
  });

  it('does not emit for an invalid hex', async () => {
    const el = await fixture(html`<colour-field value="000000"></colour-field>`);
    el.shadowRoot.querySelector('icon-button').shadowRoot.querySelector('button').click();
    await el.updateComplete;

    const input = el.shadowRoot.querySelector('.hex-entry input');
    input.value = 'zzz';
    input.dispatchEvent(new Event('input'));

    let fired = false;
    el.addEventListener('colour-change', () => { fired = true; });
    input.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', cancelable: true }));

    expect(fired).to.equal(false);
    // The popover stays open on a rejected entry, letting the user correct it.
    expect(el.shadowRoot.querySelector('.popover')).to.exist;
  });

  it('closes on an outside mousedown', async () => {
    const el = await fixture(html`<colour-field value="D85A30"></colour-field>`);
    el.shadowRoot.querySelector('icon-button').shadowRoot.querySelector('button').click();
    await el.updateComplete;
    expect(el.shadowRoot.querySelector('.popover')).to.exist;

    document.body.dispatchEvent(new MouseEvent('mousedown', { bubbles: true }));
    await el.updateComplete;

    expect(el.shadowRoot.querySelector('.popover')).to.not.exist;
  });

});
