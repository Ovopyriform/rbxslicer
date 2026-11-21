/**
 * slice-progress-modal behavioral tests (Rule TE-1).
 *
 * Run: cd ui && npm test
 */

import { html, fixture, expect, oneEvent } from '@open-wc/testing';
import '../src/components/slice-progress-modal.js';

function footerButton(el, text) {
  return [...el.shadowRoot.querySelectorAll('rbx-button')].find((b) => b.textContent.trim() === text);
}

function click(el) {
  el.shadowRoot.querySelector('button').click();
}

describe('slice-progress-modal', () => {
  it('renders nothing when closed', async () => {
    const el = await fixture(html`<slice-progress-modal></slice-progress-modal>`);
    expect(el.shadowRoot.querySelector('.scrim')).to.not.exist;
  });

  it('shows the phase and percentage of the pushed progress', async () => {
    const el = await fixture(html`<slice-progress-modal ?open=${true}
      .progress=${{ phase: 'SLICE', progress: 0.42 }}></slice-progress-modal>`);
    const phase = el.shadowRoot.querySelector('.phase');
    expect(phase.textContent).to.contain('Slicing');
    expect(phase.textContent).to.contain('42%');
    expect(el.shadowRoot.querySelector('progress-bar').value).to.be.closeTo(42, 0.001);
  });

  it('says it is starting before the first progress tick', async () => {
    const el = await fixture(html`<slice-progress-modal ?open=${true}></slice-progress-modal>`);
    expect(el.shadowRoot.querySelector('.phase').textContent).to.contain('Starting');
  });

  it('Cancel fires `cancel` while running, and is disabled once cancelling', async () => {
    const el = await fixture(html`<slice-progress-modal ?open=${true}></slice-progress-modal>`);
    setTimeout(() => click(footerButton(el, 'Cancel')));
    await oneEvent(el, 'cancel');

    el.cancelling = true;
    await el.updateComplete;
    expect(footerButton(el, 'Cancel').hasAttribute('disabled')).to.be.true;
    expect(el.shadowRoot.querySelector('.phase').textContent).to.contain('Cancelling');
  });

  it('offers only Cancel while running — no Hide, no close icon, and Escape/scrim clicks do nothing', async () => {
    const el = await fixture(html`<slice-progress-modal ?open=${true}></slice-progress-modal>`);
    const events = [];
    ['hide', 'close'].forEach((name) => el.addEventListener(name, () => events.push(name)));

    expect(footerButton(el, 'Hide')).to.not.exist;
    expect(el.shadowRoot.querySelector('icon-button')).to.not.exist;
    expect([...el.shadowRoot.querySelectorAll('rbx-button')].map((b) => b.textContent.trim())).to.deep.equal(['Cancel']);

    window.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));
    el.shadowRoot.querySelector('.scrim').click();

    expect(events).to.deep.equal([]);
  });

  it('does not dim or block the app around it — it only fills its parent', async () => {
    const el = await fixture(html`<div style="position: relative; height: 300px">
      <slice-progress-modal ?open=${true}></slice-progress-modal></div>`);
    const scrim = el.querySelector('slice-progress-modal').shadowRoot.querySelector('.scrim');
    const style = getComputedStyle(scrim);
    expect(style.position).to.equal('absolute');
    expect(style.backgroundColor).to.equal('rgba(0, 0, 0, 0)');
    expect(scrim.getBoundingClientRect().height).to.equal(el.getBoundingClientRect().height);
  });

  it('Escape and the scrim fire `close` after a failure', async () => {
    const el = await fixture(html`<slice-progress-modal ?open=${true} error="boom"></slice-progress-modal>`);
    let closed = 0;
    el.addEventListener('close', () => { closed += 1; });

    window.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));
    el.shadowRoot.querySelector('.scrim').click();

    expect(closed).to.equal(2);
  });

  it('shows the message and a Close button after a failure, and Close fires `close`', async () => {
    const el = await fixture(html`<slice-progress-modal ?open=${true}
      error="CuraEngine is not available"></slice-progress-modal>`);
    expect(el.shadowRoot.querySelector('.error').textContent).to.contain('CuraEngine is not available');
    expect(footerButton(el, 'Cancel')).to.not.exist;
    setTimeout(() => click(footerButton(el, 'Close')));
    await oneEvent(el, 'close');
  });
});
