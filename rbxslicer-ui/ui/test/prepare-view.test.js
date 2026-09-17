/**
 * prepare-view structural tests (Rule TE-1).
 *
 * `<prepare-view>` has no props, no bridge, no state — it's a pure layout shell. These tests
 * assert the observable structure the design's `Prepare.jsx` calls for (a stage + a five-section
 * side panel), not CSS values.
 *
 * Run: cd ui && npm test
 */

import { html, fixture, expect } from '@open-wc/testing';
import '../src/components/prepare-view.js';

describe('prepare-view', () => {

  it('renders a viewport stage', async () => {
    const el = await fixture(html`<prepare-view></prepare-view>`);
    expect(el.shadowRoot.querySelector('.canvas')).to.not.equal(null);
  });

  it('renders exactly five side-panel sections, titled to match the design source', async () => {
    const el = await fixture(html`<prepare-view></prepare-view>`);
    const sections = [...el.shadowRoot.querySelectorAll('side-panel-section')];
    expect(sections.map((s) => s.title)).to.deep.equal([
      'Print head', 'Materials', 'Quality', 'Strength', 'Build',
    ]);
  });

  it('marks only the last section as `last`, closing its hairline border', async () => {
    const el = await fixture(html`<prepare-view></prepare-view>`);
    const sections = [...el.shadowRoot.querySelectorAll('side-panel-section')];
    expect(sections.slice(0, -1).every((s) => !s.last)).to.equal(true);
    expect(sections.at(-1).last).to.equal(true);
  });

});
