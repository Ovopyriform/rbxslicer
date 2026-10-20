/**
 * printer-card connection-stability tests (Rule TE-1).
 *
 * Run: cd ui && npm test
 */

import { html, fixture, expect } from '@open-wc/testing';
import '../src/components/printer-card.js';

const card = (attrs) => fixture(html`<printer-card name="RBX-01" .status=${attrs.status ?? 'idle'}
  .connection=${attrs.connection} .link=${attrs.link ?? 'network'}></printer-card>`);

describe('printer-card connection stability', () => {

  it('shows signal bars but no warning line for a stable network printer', async () => {
    const el = await card({ connection: 'stable' });
    const signal = el.shadowRoot.querySelector('.signal');
    expect(signal).to.exist;
    expect(signal.classList.contains('unstable')).to.be.false;
    expect(signal.getAttribute('aria-label')).to.equal('Connection stable');
    expect(el.shadowRoot.querySelector('.unstable-note')).to.not.exist;
  });

  it('flags an unstable network printer on the bars and with a text line', async () => {
    const el = await card({ connection: 'unstable' });
    const signal = el.shadowRoot.querySelector('.signal');
    expect(signal.classList.contains('unstable')).to.be.true;
    expect(signal.getAttribute('aria-label')).to.equal('Connection unstable');
    expect(el.shadowRoot.querySelector('.unstable-note').textContent).to.contain('Connection unstable');
  });

  it('shows neither for a non-network (USB/virtual) printer', async () => {
    const el = await card({ connection: 'unstable', link: 'direct' });
    expect(el.shadowRoot.querySelector('.signal')).to.not.exist;
  });

  it('shows neither for an offline printer, even if its Root is flagged', async () => {
    const el = await card({ connection: 'unstable', status: 'offline' });
    expect(el.shadowRoot.querySelector('.signal')).to.not.exist;
    expect(el.shadowRoot.querySelector('.unstable-note')).to.not.exist;
  });
});

describe('printer-card job progress', () => {
  it('draws the bar only when given a percentage', async () => {
    const without = await fixture(html`<printer-card name="RBX-01" status="printing"></printer-card>`);
    expect(without.shadowRoot.querySelector('progress-bar')).to.not.exist;

    const withBar = await fixture(html`<printer-card name="RBX-01" status="printing" .progress=${40}></printer-card>`);
    const bar = withBar.shadowRoot.querySelector('progress-bar');
    expect(bar).to.exist;
    expect(bar.value).to.equal(40);
    expect(bar.height).to.equal(3);
  });

  it('draws an empty bar at 0%, not no bar', async () => {
    const el = await fixture(html`<printer-card name="RBX-01" status="printing" .progress=${0}></printer-card>`);

    expect(el.shadowRoot.querySelector('progress-bar')).to.exist;
  });

  it('puts the progress text where the bare line number would go', async () => {
    const bare = await fixture(html`<printer-card name="RBX-01" status="printing" .jobLine=${50}></printer-card>`);
    expect(bare.shadowRoot.querySelector('.meta').textContent).to.contain('line 50');

    const known = await fixture(html`<printer-card name="RBX-01" status="printing" .jobLine=${50}
      progress-text="25% · line 50 of 200"></printer-card>`);
    expect(known.shadowRoot.querySelector('.meta').textContent).to.equal('25% · line 50 of 200');
  });
});
