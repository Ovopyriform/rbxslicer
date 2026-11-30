/**
 * model-preview behavioral tests (Rule TE-1): what it does while a STEP model's preview is still
 * being made. `fetch` is stubbed; no mesh is rendered.
 *
 * Run: cd ui && npm test
 */

import { html, fixture, expect, waitUntil, aTimeout } from '@open-wc/testing';
import { PREVIEW_POLL_MS } from '../src/components/model-preview.js';

describe('model-preview', () => {
  const realFetch = window.fetch;
  let statuses;
  let asked;

  beforeEach(() => {
    asked = 0;
    window.fetch = async () => {
      const status = statuses[Math.min(asked++, statuses.length - 1)];
      return new Response(null, { status });
    };
  });

  afterEach(() => {
    window.fetch = realFetch;
  });

  const preview = () => fixture(html`<model-preview library-id="lib" model-id="M1"></model-preview>`);
  const text = (el) => el.shadowRoot.textContent;

  it('says the preview is being prepared and asks again until there is an answer', async () => {
    statuses = [202, 404];
    const el = await preview();

    await waitUntil(() => text(el).includes('Preparing preview'));
    await waitUntil(() => text(el).includes('HTTP 404'), undefined, { timeout: PREVIEW_POLL_MS * 4 });
    expect(asked).to.equal(2);
  });

  it('stops asking once removed', async () => {
    statuses = [202];
    const el = await preview();
    await waitUntil(() => text(el).includes('Preparing preview'));

    el.remove();
    await aTimeout(PREVIEW_POLL_MS * 1.5);

    expect(asked).to.equal(1);
  });
});
