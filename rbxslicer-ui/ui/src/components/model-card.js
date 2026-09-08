import { LitElement, html, css } from 'lit';
import { classMap } from 'lit/directives/class-map.js';
import '../design-system/rbx-icon.js';
import '../design-system/tag-pill.js';

/**
 * `<model-card name=… meta=… .tags=${[...]} ?favorite=${…}>` — one model in the Library grid.
 * Ported from `components/data/ModelCard.jsx`.
 *
 * `thumbnail` is a default `<slot>` rather than a Lit property, matching the source's own
 * `thumbnail: React.ReactNode` prop shape (arbitrary composed content, not a plain value) — see
 * `model-library-mode.js`, which slots in a centred `modelCube` glyph plus the model's owning
 * library chip, exactly as the design's `LibraryScreen` composes `ModelCard`'s `thumbnail` prop.
 *
 * `lastPrinted` is dropped (the design's bottom-left "Printed 18m ago" chip) — there is no print
 * history anywhere in this product yet; see `rbxslicer-ui/CLAUDE.md`'s component map.
 *
 * Thumb is 1:1, not the design source's 1.4:1 — model previews render square here.
 *
 * The favourite star is interactive here, unlike the design source's static indicator — following
 * the local precedent already established for `materials-mode.js`'s row star cell (Rule A-4):
 * `role="button" tabindex="0"` plus Enter/Space, and `e.stopPropagation()` so it never also opens
 * the card's own click handler.
 *
 * Hover only darkens the hairline to `--border-2` — cards never lift or scale (Rule L-9's "the
 * mockup never hides an unavailable action" cousin: nothing here is decorative motion either).
 */
class ModelCard extends LitElement {
  static properties = {
    name: { type: String },
    meta: { type: String },
    /** @type {string[]} */
    tags: { type: Array },
    favorite: { type: Boolean },
  };

  static styles = css`
    :host {
      display: block;
      background: var(--surface);
      border: var(--hairline) solid var(--border);
      border-radius: var(--r-md);
      overflow: hidden;
      cursor: pointer;
    }
    :host(:hover) {
      border-color: var(--border-2);
    }

    .thumb {
      position: relative;
      aspect-ratio: 1 / 1;
      overflow: hidden;
      background: linear-gradient(180deg, var(--thumb-from) 0%, var(--thumb-to) 100%);
    }

    .fav {
      position: absolute;
      top: 8px;
      right: 8px;
      width: 22px;
      height: 22px;
      display: flex;
      align-items: center;
      justify-content: center;
      border-radius: var(--r-sm);
      background: rgba(255, 255, 255, 0.7);
      backdrop-filter: blur(4px);
      color: var(--text-4);
      cursor: pointer;
    }
    .fav.on {
      color: var(--brand);
    }
    .fav:focus-visible {
      outline: none;
      box-shadow: var(--focus-ring);
    }

    .body {
      padding: 10px 12px;
    }

    .name {
      font-size: var(--fs-13);
      font-weight: var(--fw-medium);
      margin-bottom: 2px;
      white-space: nowrap;
      overflow: hidden;
      text-overflow: ellipsis;
    }

    .meta {
      font-size: var(--fs-11);
      color: var(--text-3);
    }

    .tags {
      display: flex;
      gap: 4px;
      margin-top: 6px;
      flex-wrap: wrap;
    }
  `;

  constructor() {
    super();
    this.name = '';
    this.meta = '';
    this.tags = [];
    this.favorite = false;
  }

  #onClick() {
    this.dispatchEvent(new CustomEvent('card-click', { bubbles: true, composed: true }));
  }

  #onFavClick(e) {
    e.stopPropagation();
    this.dispatchEvent(new CustomEvent('favorite-toggle', { bubbles: true, composed: true }));
  }

  #onFavKeydown(e) {
    if (e.key !== 'Enter' && e.key !== ' ') return;
    e.preventDefault();
    this.#onFavClick(e);
  }

  render() {
    return html`
      <div @click=${this.#onClick}>
        <div class="thumb">
          <slot></slot>
          <span
            class=${classMap({ fav: true, on: this.favorite })}
            role="button"
            tabindex="0"
            aria-pressed=${this.favorite ? 'true' : 'false'}
            title=${this.favorite ? 'Remove from favourites' : 'Add to favourites'}
            @click=${this.#onFavClick}
            @keydown=${this.#onFavKeydown}
          >
            <rbx-icon name=${this.favorite ? 'starFilled' : 'star'} size="13"></rbx-icon>
          </span>
        </div>
        <div class="body">
          <div class="name">${this.name}</div>
          <div class="meta">${this.meta}</div>
          ${this.tags.length ? html`
            <div class="tags">
              ${this.tags.map((t) => html`<tag-pill>${t}</tag-pill>`)}
            </div>
          ` : ''}
        </div>
      </div>
    `;
  }
}

customElements.define('model-card', ModelCard);
