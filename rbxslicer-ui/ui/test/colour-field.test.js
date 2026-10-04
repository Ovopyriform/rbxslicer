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

  const open = async (el) => {
    el.shadowRoot.querySelector('icon-button').shadowRoot.querySelector('button').click();
    await el.updateComplete;
  };
  const okButton = (el) => el.shadowRoot.querySelector('.footer rbx-button[variant="primary"]');

  it('treats a swatch pick as a draft until OK, then emits a bare uppercase hex', async () => {
    const el = await fixture(html`<colour-field value="000000"></colour-field>`);
    await open(el);

    let detail = null;
    el.addEventListener('colour-change', (e) => { detail = e.detail; });
    el.shadowRoot.querySelector('.palette button[title="#D85A30"]').click();
    await el.updateComplete;
    expect(detail, 'nothing committed before OK').to.equal(null);

    okButton(el).click();
    expect(detail.value).to.equal('D85A30');
    expect(detail.value).to.not.contain('#');
    await el.updateComplete;
    expect(el.shadowRoot.querySelector('.popover')).to.not.exist;
  });

  it('discards the draft on Cancel', async () => {
    const el = await fixture(html`<colour-field value="000000"></colour-field>`);
    await open(el);
    let fired = false;
    el.addEventListener('colour-change', () => { fired = true; });

    el.shadowRoot.querySelector('.palette button[title="#D85A30"]').click();
    el.shadowRoot.querySelector('.footer rbx-button[variant="outlined"]').click();
    await el.updateComplete;

    expect(fired).to.equal(false);
    expect(el.shadowRoot.querySelector('.popover')).to.not.exist;
  });

  it('applies a palette swatch immediately on double-click', async () => {
    const el = await fixture(html`<colour-field value="000000"></colour-field>`);
    await open(el);
    let detail = null;
    el.addEventListener('colour-change', (e) => { detail = e.detail; });

    el.shadowRoot.querySelector('.palette button[title="#185FA5"]').dispatchEvent(new MouseEvent('dblclick', { bubbles: true }));

    expect(detail.value).to.equal('185FA5');
  });

  it('accepts a pasted "#rrggbb" on the HSB tab and emits it bare and uppercase on OK', async () => {
    const el = await fixture(html`<colour-field value="000000" default-tab="hsb"></colour-field>`);
    await open(el);

    const input = el.shadowRoot.querySelector('.hex-row input');
    input.value = '#d85a30';
    input.dispatchEvent(new Event('input'));
    await el.updateComplete;

    let detail = null;
    el.addEventListener('colour-change', (e) => { detail = e.detail; });
    okButton(el).click();

    expect(detail.value).to.equal('D85A30');
  });

  it('does not emit when OK is pressed without changing the colour', async () => {
    const el = await fixture(html`<colour-field value="D85A30"></colour-field>`);
    await open(el);
    let fired = false;
    el.addEventListener('colour-change', () => { fired = true; });

    okButton(el).click();

    expect(fired).to.equal(false);
  });

  it('ignores an invalid hex: the draft keeps its last valid colour', async () => {
    const el = await fixture(html`<colour-field value="D85A30" default-tab="hsb"></colour-field>`);
    await open(el);

    const input = el.shadowRoot.querySelector('.hex-row input');
    input.value = 'zzz';
    input.dispatchEvent(new Event('input'));
    await el.updateComplete;
    expect(input.classList.contains('invalid')).to.equal(true);

    let fired = false;
    el.addEventListener('colour-change', () => { fired = true; });
    okButton(el).click();

    expect(fired, 'draft still equals current value').to.equal(false);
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
