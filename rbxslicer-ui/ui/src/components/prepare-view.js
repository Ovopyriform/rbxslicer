import { LitElement, html, css } from 'lit';
import '../design-system/side-panel-section.js';

/**
 * `<prepare-view>` — the Prepare screen's shell: a viewport stage on the left, a 296px settings
 * panel on the right. Ported from `ui_kits/rbxslicer/Prepare.jsx`'s layout only — no props, no
 * bridge, no state, since there is no model, no slicer settings, and no viewport renderer behind
 * it yet (see `rbxslicer-ui/CLAUDE.md`'s "Prepare/Preview not ported" note and `BED_MODELS.md`).
 *
 * Deliberately absent, all because the pieces they'd show don't exist yet:
 * - No viewport toolbar, orient gizmo, bed, or `ViewportInfo` overlay — `Viewport.jsx` is itself a
 *   static SVG mock in the design source, not a real renderer to port.
 * - No `HeadCard`/`ReelCard`/`Slider`/`Toggle`/`Select` in the right-hand panel — there is no data
 *   or write path behind any of them (no active project, no resolved profile).
 *
 * Each half instead names itself honestly rather than hiding — "the app never hides an
 * unavailable action" (Rule L-9's source guidance), extended here to an unavailable screen.
 */
class PrepareView extends LitElement {
  static styles = css`
    :host {
      display: grid;
      grid-template-columns: 1fr var(--w-side-panel);
      height: 100%;
      min-height: 0;
      overflow: hidden;
    }

    .stage {
      background: var(--surface);
      padding: 0 var(--sp-2) var(--sp-5) var(--sp-5);
      min-width: 0;
      min-height: 0;
    }

    .canvas {
      height: 100%;
      display: grid;
      place-items: center;
      overflow: hidden;
      border-radius: var(--r-lg);
      border: var(--hairline) solid var(--border);
      background: linear-gradient(180deg, var(--canvas-from) 0%, var(--canvas-to) 100%);
    }

    .side {
      border-left: var(--hairline) solid var(--border);
      background: var(--surface);
      overflow-y: auto;
    }

    .note {
      font-size: var(--fs-12);
      color: var(--text-3);
    }
  `;

  render() {
    return html`
      <div class="stage">
        <div class="canvas">
          <div class="note">The 3D viewport isn't built yet.</div>
        </div>
      </div>
      <div class="side">
        <side-panel-section title="Print head"><div class="note">Not built yet.</div></side-panel-section>
        <side-panel-section title="Materials"><div class="note">Not built yet.</div></side-panel-section>
        <side-panel-section title="Quality"><div class="note">Not built yet.</div></side-panel-section>
        <side-panel-section title="Strength"><div class="note">Not built yet.</div></side-panel-section>
        <side-panel-section title="Build" last><div class="note">Not built yet.</div></side-panel-section>
      </div>
    `;
  }
}

customElements.define('prepare-view', PrepareView);
