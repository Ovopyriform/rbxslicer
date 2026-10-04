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
