/**
 * rbx-button behavioral tests (Rule TE-1).
 *
 * Consumers attach `@click` to the `<rbx-button>` host, so a disabled button must not be
 * hit-testable at all — otherwise a real mouse click lands on the host and fires the handler even
 * though the inner `<button>` is disabled. `HTMLElement#click()` bypasses hit-testing, so these
 * tests use `elementFromPoint`, which is what a real pointer click resolves through.
 *
 * Run: cd ui && npm test
 */

import { html, fixture, expect } from '@open-wc/testing';
import '../src/design-system/rbx-button.js';

/** The element a real pointer click at the centre of `el` would target. */
function targetAtCentre(el) {
  const r = el.getBoundingClientRect();
  return document.elementFromPoint(r.left + r.width / 2, r.top + r.height / 2);
}

describe('rbx-button', () => {
  it('is the click target when enabled', async () => {
    const el = await fixture(html`<rbx-button>Go</rbx-button>`);
    expect(targetAtCentre(el) === el, 'host is the click target').to.be.true;
  });

  it('is not hit-testable when disabled, so a consumer click handler on the host cannot fire', async () => {
    const el = await fixture(html`<rbx-button disabled>Go</rbx-button>`);
    expect(targetAtCentre(el) === el, 'host is the click target').to.be.false;
  });
});
