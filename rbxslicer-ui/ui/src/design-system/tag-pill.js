import { LitElement, html, css } from 'lit';

/**
 * `<tag-pill>Functional</tag-pill>` — a small rounded label for a model's categories. Ported from
 * `components/data/TagPill.jsx`.
 *
 * Named `tag-pill` rather than `rbx-tag-pill` (unlike `rbx-icon`/`rbx-button`/`rbx-pill`/etc.)
 * because the design source's own name for this component is already `TagPill`, not
 * `RbxTagPill` — there's no existing local `tag-pill` custom element to collide with.
 */
class TagPill extends LitElement {
  static styles = css`
    :host {
      display: inline-block;
      font-size: var(--fs-10);
      padding: 2px 7px;
      border-radius: var(--r-pill);
      background: var(--surface-2);
      color: var(--text-2);
      white-space: nowrap;
    }
  `;

  render() {
    return html`<slot></slot>`;
  }
}

customElements.define('tag-pill', TagPill);
