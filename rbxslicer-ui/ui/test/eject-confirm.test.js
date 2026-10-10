/**
 * eject-confirm behavioral tests (Rule TE-1): the confirmation in front of a head or reel eject,
 * ported from the design's `EjectConfirm`. Purely property/event-driven — it owns no state and
 * calls no bridge; the host sections do (see printer-sections.test.js).
 *
 * Run: cd ui && npm test
 */

import { html, fixture, expect, oneEvent, aTimeout } from '@open-wc/testing';
import '../src/design-system/eject-confirm.js';

const open = () => fixture(html`<eject-confirm open heading="Eject print head?">Remove <strong>Head</strong> from Bench.</eject-confirm>`);
const inner = (el, sel) => el.shadowRoot.querySelector(sel).shadowRoot.querySelector('button');

describe('eject-confirm', () => {

  it('renders nothing while closed', async () => {
    const el = await fixture(html`<eject-confirm heading="Eject print head?"></eject-confirm>`);
    expect(el.shadowRoot.querySelector('.dialog')).to.equal(null);
  });

  it('shows the heading and its slotted body in an alertdialog', async () => {
    const el = await open();
    const dialog = el.shadowRoot.querySelector('[role="alertdialog"]');

    expect(dialog.getAttribute('aria-modal')).to.equal('true');
    expect(el.shadowRoot.querySelector('h2').textContent).to.equal('Eject print head?');
    expect(el.textContent).to.contain('Remove Head from Bench.');
  });

  it('focuses Cancel, not Eject, when it opens', async () => {
    const el = await open();
    await aTimeout(50);
    // compared as booleans: a failing chai diff of two DOM nodes hangs the runner
    const cancel = el.shadowRoot.querySelector('.js-cancel');
    expect(cancel.shadowRoot.activeElement === cancel.shadowRoot.querySelector('button')).to.equal(true);
    expect(el.shadowRoot.activeElement === cancel).to.equal(true);
  });

  it('fires confirm on Eject', async () => {
    const el = await open();
    setTimeout(() => inner(el, '.js-eject').click());
    await oneEvent(el, 'confirm');
  });

  it('fires cancel on Cancel, the close button, Escape and a scrim click', async () => {
    const triggers = {
      Cancel: (el) => inner(el, '.js-cancel').click(),
      Close: (el) => el.shadowRoot.querySelector('icon-button').click(),
      Escape: () => window.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' })),
      Scrim: (el) => el.shadowRoot.querySelector('.scrim').click(),
    };
    for (const [name, trigger] of Object.entries(triggers)) {
      const el = await open();
      setTimeout(() => trigger(el));
      await oneEvent(el, 'cancel');
      expect(true, name).to.equal(true);
    }
  });

  it('does not fire cancel for a click inside the dialog', async () => {
    const el = await open();
    let fired = false;
    el.addEventListener('cancel', () => { fired = true; });
    el.shadowRoot.querySelector('.dialog').click();
    await aTimeout(0);
    expect(fired).to.equal(false);
  });

  it('while busy, disables both buttons and ignores Escape and Eject', async () => {
    const el = await open();
    el.busy = true;
    await el.updateComplete;
    const events = [];
    el.addEventListener('cancel', () => events.push('cancel'));
    el.addEventListener('confirm', () => events.push('confirm'));

    window.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));
    el.shadowRoot.querySelector('.js-eject').click();
    await aTimeout(0);

    expect(el.shadowRoot.querySelector('.js-cancel').disabled).to.equal(true);
    expect(el.shadowRoot.querySelector('.js-eject').disabled).to.equal(true);
    expect(events).to.deep.equal([]);
  });

});
