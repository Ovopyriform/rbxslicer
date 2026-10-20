/**
 * print-job-card behavioural tests (Rule TE-1): the live job block at the top of the Monitor's
 * panel — name, elapsed/left, percentage, bar and ETA, all derived from the pushed job.
 *
 * Run: cd ui && npm test
 */

import { html, fixture, expect } from '@open-wc/testing';
import '../src/components/print-job-card.js';

const startedAgo = (minutes) => Date.now() - minutes * 60_000;

/** 18 minutes in; 25% of the 3600 s estimate is done. */
function job(patch = {}) {
  return {
    jobId: '1234567890123456', phase: 'PRINTING', progress: 1, totalLines: 200, projectName: 'spaceship_base',
    duration: 3600, time: 900, layer: 46, layerCount: 138, startedAt: startedAgo(18), ...patch,
  };
}

const text = (el, selector) => el.shadowRoot.querySelector(selector).textContent.replace(/\s+/g, ' ').trim();

describe('print-job-card', () => {
  it('names the project and says how long it has run and how long is left', async () => {
    const el = await fixture(html`<print-job-card .printJob=${job()}></print-job-card>`);

    expect(text(el, '.name')).to.equal('spaceship_base');
    expect(text(el, '.sub')).to.equal('18 min elapsed · 45 min left');
  });

  it('shows the percentage large, the same figure the printer card shows, and fills the bar to it', async () => {
    const el = await fixture(html`<print-job-card .printJob=${job()}></print-job-card>`);

    expect(text(el, '.percent')).to.equal('25%');
    expect(el.shadowRoot.querySelector('progress-bar').value).to.equal(25);
  });

  it('says which layer the bar is at in its title', async () => {
    const el = await fixture(html`<print-job-card .printJob=${job()}></print-job-card>`);

    expect(el.shadowRoot.querySelector('progress-bar').title).to.equal('Layer 47 of 138');
  });

  it('gives an ETA, which moves out as the estimate\'s remainder does', async () => {
    const el = await fixture(html`<print-job-card .printJob=${job()}></print-job-card>`);
    expect(text(el, '.eta')).to.match(/^ETA.*(today|tomorrow)$/);

    el.printJob = job({ time: 3600 });
    await el.updateComplete;
    expect(text(el, '.percent')).to.equal('100%');
    expect(text(el, '.sub')).to.contain('<1 min left');
  });

  it('follows each new position pushed to it', async () => {
    const el = await fixture(html`<print-job-card .printJob=${job()}></print-job-card>`);

    el.printJob = job({ time: 1800, layer: 69 });
    await el.updateComplete;

    expect(text(el, '.percent')).to.equal('50%');
    expect(el.shadowRoot.querySelector('progress-bar').title).to.equal('Layer 70 of 138');
  });

  it('renders nothing without a job', async () => {
    const el = await fixture(html`<print-job-card></print-job-card>`);

    expect(el.shadowRoot.querySelector('side-panel-section')).to.equal(null);
  });

  it('stops its refresh timer when removed', async () => {
    const el = await fixture(html`<print-job-card .printJob=${job()}></print-job-card>`);
    const realClear = window.clearInterval;
    const cleared = [];
    window.clearInterval = (id) => { cleared.push(id); return realClear(id); };
    try {
      el.remove();
    } finally {
      window.clearInterval = realClear;
    }

    expect(cleared).to.have.length(1);
  });
});
