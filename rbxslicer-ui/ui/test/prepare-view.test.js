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

  it('renders a viewport stage hosting the bed viewport', async () => {
    const el = await fixture(html`<prepare-view></prepare-view>`);
    expect(el.shadowRoot.querySelector('.canvas bed-viewport')).to.not.equal(null);
  });

  it('hands the active printer to the bed viewport', async () => {
    const printer = { identity: '0001', model: 'Robox', printVolume: { x: 210, y: 150, z: 100 } };
    const el = await fixture(html`<prepare-view .printer=${printer}></prepare-view>`);
    expect(el.shadowRoot.querySelector('bed-viewport').printer).to.equal(printer);
  });

  it('renders Strength and Build placeholders, titled to match the design source', async () => {
    const el = await fixture(html`<prepare-view></prepare-view>`);
    const sections = [...el.shadowRoot.querySelectorAll('side-panel-section')];
    expect(sections.map((s) => s.title)).to.deep.equal(['Strength', 'Build']);
  });

  it('renders the Quality section between Materials and Strength', async () => {
    const el = await fixture(html`<prepare-view></prepare-view>`);
    const tags = [...el.shadowRoot.querySelector('.side').children].map((c) => c.localName);
    expect(tags).to.deep.equal([
      'printer-head-section', 'printer-materials-section', 'print-quality-section',
      'side-panel-section', 'side-panel-section',
    ]);
  });

  it('shows the shared Print head and Materials sections first once a printer is active', async () => {
    const printer = { identity: '0001', model: 'Robox', status: 'idle', reels: [], head: { present: false } };
    const el = await fixture(html`<prepare-view .printer=${printer}></prepare-view>`);
    const tags = [...el.shadowRoot.querySelector('.side').children].map((c) => c.localName);
    expect(tags.slice(0, 2)).to.deep.equal(['printer-head-section', 'printer-materials-section']);
  });

  it('omits head and materials entirely when no printer is active, rather than faking empty bays', async () => {
    const el = await fixture(html`<prepare-view></prepare-view>`);
    const head = el.shadowRoot.querySelector('printer-head-section');
    expect(head.shadowRoot.querySelector('side-panel-section')).to.equal(null);
  });

  it('marks only the last section as `last`, closing its hairline border', async () => {
    const el = await fixture(html`<prepare-view></prepare-view>`);
    const sections = [...el.shadowRoot.querySelectorAll('side-panel-section')];
    expect(sections.slice(0, -1).every((s) => !s.last)).to.equal(true);
    expect(sections.at(-1).last).to.equal(true);
  });

});
