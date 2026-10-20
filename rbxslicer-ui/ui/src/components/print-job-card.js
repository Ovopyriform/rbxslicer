import { LitElement, html, css } from 'lit';
import '../design-system/progress-bar.js';
import '../design-system/side-panel-section.js';
import { formatEta, formatSpan, jobTimes, printPercent } from './print-job.js';

/** How often the elapsed/left/ETA wording is refreshed between pushes (it only reads in minutes). */
const TICK_MS = 15_000;

/**
 * `<print-job-card .printJob=${job}>` — the live job block that tops the Monitor's right-hand
 * panel while a print this app started is running: `Monitor.jsx`'s `MonitorSidePanel` `live` block.
 * The project's name with "18 min elapsed · 1h 51m left", the percentage large on the right, a 6px
 * `info` progress bar (its title says which layer), and the ETA.
 *
 * Everything is derived from the pushed entry (`print-job.js`): the percentage is the clock at the
 * printer's line number over the slice's estimated duration — the same figure the printer card
 * shows. Elapsed is wall-clock since the printer was told to start and ticks on its own timer, since
 * a paused print pushes nothing while the clock still runs.
 *
 * Delta from the design: no thumbnail art beside the name — projects have none.
 */
class PrintJobCard extends LitElement {
  static properties = {
    /** @type {import('../bridge/bridge-contract.js').PrintJob} a running job's entry */
    printJob: { type: Object },
  };

  static styles = css`
    .head {
      display: flex;
      align-items: center;
      gap: var(--sp-5);
    }
    .who {
      min-width: 0;
      flex: 1;
    }
    .name {
      overflow: hidden;
      white-space: nowrap;
      text-overflow: ellipsis;
      font-size: var(--fs-13);
      font-weight: var(--fw-medium);
      color: var(--text);
    }
    .sub {
      font-size: var(--fs-11);
      color: var(--text-3);
    }
    .percent {
      font-size: var(--fs-22);
      font-weight: var(--fw-medium);
      letter-spacing: var(--ls-display);
      line-height: 1;
      color: var(--text);
    }
    .percent small {
      font-size: 12px;
      font-weight: var(--fw-regular);
      color: var(--text-3);
    }
    progress-bar {
      margin-top: var(--sp-5);
    }
    .eta {
      display: flex;
      justify-content: space-between;
      margin-top: var(--sp-4);
      font-size: var(--fs-11);
      color: var(--text-3);
    }
    .eta strong {
      font-weight: var(--fw-medium);
      color: var(--text);
    }
  `;

  #timer = null;

  constructor() {
    super();
    this.printJob = null;
  }

  connectedCallback() {
    super.connectedCallback();
    this.#timer = setInterval(() => this.requestUpdate(), TICK_MS);
  }

  disconnectedCallback() {
    super.disconnectedCallback();
    clearInterval(this.#timer);
    this.#timer = null;
  }

  render() {
    const job = this.printJob;
    if (!job) return html``;
    const now = Date.now();
    const { elapsed, remaining, eta } = jobTimes(job, now);
    const percent = printPercent(job);
    return html`
      <side-panel-section>
        <div class="head">
          <div class="who">
            <div class="name" title=${job.projectName}>${job.projectName}</div>
            <div class="sub">${formatSpan(elapsed)} elapsed · ${formatSpan(remaining)} left</div>
          </div>
          <div class="percent">${percent}<small>%</small></div>
        </div>
        <progress-bar .value=${percent} .height=${6} tone="info"
          title="Layer ${job.layer + 1} of ${job.layerCount}"></progress-bar>
        <div class="eta"><span>ETA</span><strong>${formatEta(eta, now)}</strong></div>
      </side-panel-section>
    `;
  }
}

customElements.define('print-job-card', PrintJobCard);
