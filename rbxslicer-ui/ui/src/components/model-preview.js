import { LitElement, html, css } from 'lit';
import '../design-system/rbx-icon.js';
import { meshUrl, computeBounds, computeVolume } from './mesh-geometry.js';

/**
 * `<model-preview library-id="…" model-id="…">` — an orbit-controllable three.js render of one
 * library model's real mesh, fetched as packed vertex bytes from
 * `app://model-mesh/<libraryId>/<modelId>` (`ModelMeshResourceHandler` on the Java side) and
 * parsed client-side into a `BufferGeometry`. Slots into `model-detail-dialog.js`'s `.preview`
 * container in place of the static `modelCube` glyph.
 *
 * A STEP model's mesh is the preview STL its library keeps; while Java is still making it the fetch
 * answers 202, and this shows "Preparing preview…" and asks again.
 *
 * `three` is a genuine runtime npm dependency (`ui/package.json`), not a design-system port —
 * Rule L-9's "no icon library / no invented tokens" is about visual vocabulary, and this
 * component's visual vocabulary *does* come from the design: the faceted-solid material colour is
 * one of the `--model-*` tokens (`guidelines/colors-model.card.html`'s "Model geometry greys —
 * faceted-solid shading for 3D previews and thumbnails", already ported to `app-theme.css`), and
 * the renderer clears to transparent so the host's own `--thumb-from`/`--thumb-to` gradient shows
 * through underneath, matching both themes with no JS theme logic here at all.
 *
 * `three` and `TrackballControls` are dynamically imported on first load (Rule L-8 — three's ESM
 * bundle is the single heaviest thing this app ships) rather than statically imported at module
 * top, so a session that never opens the model library never pays for it.
 *
 * The mesh arrives in `rbxslicer-mesh`'s own frame — right-handed, Z-up (see
 * `rbxslicer/COORDINATES.md`) — so the scene's world-up is set to Z (`THREE.Object3D.DEFAULT_UP`,
 * before any camera/controls are constructed) to match; three.js otherwise defaults to Y-up, which
 * would render every model lying on its side.
 *
 * **`TrackballControls`, not `OrbitControls`** — deliberately. `OrbitControls` constrains
 * rotation to a fixed world-up axis: horizontal drag always spins azimuth around world Y,
 * vertical drag always changes polar angle, regardless of how the camera is currently oriented.
 * That's correct for a "globe" (Google-Earth-style) camera, but wrong for inspecting an arbitrary
 * printed object — once the camera has tilted away from its starting orientation, a horizontal
 * drag visibly stops matching "drag right → the visible surface turns right," because the axis
 * it's actually spinning around no longer lines up with the screen's horizontal (reported as
 * "rotation direction is fixed to the model" after a few drags). `TrackballControls` has no fixed
 * axis — every drag reads the pointer purely relative to the *current* screen orientation, so the
 * mapping resets to viewport-relative on every new drag, matching a physical trackball (or
 * Blender's default rotate). `staticMoving = true` mirrors the old `enableDamping = false`
 * choice: no inertia, so nothing needs to keep animating once the pointer releases.
 *
 * Render-on-demand still holds, just via a *bounded* loop rather than a single-shot render per
 * event: unlike `OrbitControls` (which applies the transform directly inside its own pointer
 * handlers and dispatches `change` itself), `TrackballControls` only computes anything inside
 * `update()`, and nothing calls that but the loop below — so `update()` must run continuously
 * while a drag/zoom is in flight. `#startLoop`/`#stopLoop`, gated on `TrackballControls`' own
 * `start`/`end` events, keep that loop alive for exactly the duration of an interaction and no
 * longer — an idle dialog still costs nothing (WebGL on this stack was confirmed to run on a real
 * GPU via ANGLE/Metal, not SwiftShader, but this holds either way).
 *
 * Emits `mesh-loaded` `{ bounds, volume, triangleCount }` once geometry is parsed (Rule L-7) so
 * `model-detail-dialog.js` — which makes no bridge calls of its own — can render the Dimensions/
 * Volume rows. Makes no bridge call itself, consistent with that dialog's own contract.
 */
/** How long to wait before asking again for a preview that is still being made. */
export const PREVIEW_POLL_MS = 1000;

/** Resolves after `ms`, or rejects as soon as `signal` aborts. */
function pause(ms, signal) {
  return new Promise((resolve, reject) => {
    const timer = setTimeout(resolve, ms);
    signal.addEventListener('abort', () => {
      clearTimeout(timer);
      reject(signal.reason);
    }, { once: true });
  });
}

class ModelPreview extends LitElement {
  static properties = {
    libraryId: { type: String, attribute: 'library-id' },
    modelId: { type: String, attribute: 'model-id' },
    _state: { state: true }, // 'empty' | 'loading' | 'preparing' | 'ready' | 'error'
    _errorMessage: { state: true },
  };

  static styles = css`
    :host {
      display: block;
      width: 100%;
      /* .preview's flex align-items:center would otherwise size us to content — stretch to fill
         the container's cross axis instead, matching what a plain img/canvas would do. */
      align-self: stretch;
    }
    canvas {
      display: block;
      width: 100%;
      height: 100%;
    }
    .fallback {
      width: 100%;
      height: 100%;
      display: flex;
      align-items: center;
      justify-content: center;
      color: var(--text-4);
    }
    .preparing {
      flex-direction: column;
      gap: 8px;
      font-size: var(--fs-11);
    }
    .error {
      width: 100%;
      height: 100%;
      display: flex;
      align-items: center;
      justify-content: center;
      padding: 12px;
      text-align: center;
      font-size: var(--fs-11);
      color: var(--text-3);
    }
  `;

  #renderer = null;
  #scene = null;
  #camera = null;
  #controls = null;
  #mesh = null;
  #resizeObserver = null;
  #abortController = null;
  #rafId = null;

  constructor() {
    super();
    this._state = 'empty';
    this._errorMessage = '';
  }

  /** Sets the loading/empty state synchronously, in the same update as the property change that
   *  caused it (avoids Lit's "scheduled an update after an update completed" dev warning for what
   *  would otherwise be a same-tick follow-up set from `updated()`). The actual fetch is kicked
   *  off from `updated()` below, once this state is already reflected in the DOM. */
  willUpdate(changed) {
    if (changed.has('libraryId') || changed.has('modelId')) {
      this._state = this.libraryId && this.modelId ? 'loading' : 'empty';
    }
  }

  updated(changed) {
    if (changed.has('libraryId') || changed.has('modelId')) this.#load();
  }

  disconnectedCallback() {
    super.disconnectedCallback();
    this.#teardown();
  }

  async #load() {
    this.#teardown();
    if (!this.libraryId || !this.modelId) return; // willUpdate already set _state = 'empty'

    this.#abortController = new AbortController();
    const { signal } = this.#abortController;

    try {
      const url = meshUrl(this.libraryId, this.modelId);
      let [THREE, { TrackballControls }, response] = await Promise.all([
        import('three'),
        import('three/addons/controls/TrackballControls.js'),
        fetch(url, { signal }),
      ]);
      while (response.status === 202) {
        this._state = 'preparing';
        await pause(PREVIEW_POLL_MS, signal);
        response = await fetch(url, { signal });
      }
      if (!response.ok) throw new Error(`Mesh fetch failed (HTTP ${response.status})`);

      const buffer = await response.arrayBuffer();
      if (signal.aborted) return;

      const vertices = new Float32Array(buffer);
      if (vertices.length === 0) throw new Error('Empty mesh');

      const bounds = computeBounds(vertices);
      const volume = computeVolume(vertices);

      this.#buildScene(THREE, TrackballControls, vertices, bounds);
      this._state = 'ready';

      this.dispatchEvent(new CustomEvent('mesh-loaded', {
        detail: { bounds, volume, triangleCount: vertices.length / 9 },
        bubbles: true,
        composed: true,
      }));
    } catch (e) {
      if (signal.aborted) return; // superseded by a newer load (or disconnect) — not a real failure
      console.error('model-preview: failed to load mesh for', this.libraryId, this.modelId, e);
      this._state = 'error';
      this._errorMessage = e.message || 'Failed to load preview';
    }
  }

  #buildScene(THREE, TrackballControls, vertices, bounds) {
    const canvas = this.renderRoot.querySelector('canvas');
    if (!canvas) return;

    const style = getComputedStyle(this);
    const modelBase = style.getPropertyValue('--model-base').trim() || '#A8A6A0';
    const modelDark = style.getPropertyValue('--model-dark').trim() || '#888780';

    // Match rbxslicer-mesh's right-handed, Z-up frame (see rbxslicer/COORDINATES.md) —
    // three.js otherwise defaults every new Object3D (including the camera below) to Y-up.
    THREE.Object3D.DEFAULT_UP.set(0, 0, 1);

    const renderer = new THREE.WebGLRenderer({ canvas, antialias: true, alpha: true });
    renderer.setClearColor(0x000000, 0); // transparent — the .preview container's gradient shows through
    renderer.setPixelRatio(Math.min(window.devicePixelRatio || 1, 2));

    const scene = new THREE.Scene();

    const geometry = new THREE.BufferGeometry();
    geometry.setAttribute('position', new THREE.BufferAttribute(vertices, 3));
    geometry.computeVertexNormals();

    const material = new THREE.MeshLambertMaterial({ color: modelBase, flatShading: true });
    const mesh = new THREE.Mesh(geometry, material);
    // Recentre on the bounding-box centre so OrbitControls (which targets the origin) orbits
    // around the model rather than around whatever corner of the mesh happened to be at (0,0,0).
    mesh.position.set(
      -(bounds.minX + bounds.maxX) / 2,
      -(bounds.minY + bounds.maxY) / 2,
      -(bounds.minZ + bounds.maxZ) / 2,
    );
    scene.add(mesh);

    scene.add(new THREE.HemisphereLight(0xffffff, modelDark, 1.15));
    const key = new THREE.DirectionalLight(0xffffff, 0.9);
    key.position.set(1, 1.2, 1.6); // was (1, 1.6, 1.2) under the old Y-up frame — Y/Z swapped to match
    scene.add(key);

    const radius = Math.max(Math.hypot(bounds.width, bounds.height, bounds.depth) / 2, 1);
    const camera = new THREE.PerspectiveCamera(35, 1, radius * 0.01, radius * 50);
    // Distance so the bounding sphere is inscribed in the (now-square, so equal on both axes)
    // frustum, plus 10% headroom — sin-based, not tan-based, since a sphere's silhouette edge is
    // tangent to the frustum, not flush with a plane at distance d. A fixed multiplier here was
    // fine while the viewport was 4:3 (vertical fov was always the tighter constraint, horizontal
    // had slack); now that both axes share the same fov, it must be computed, not eyeballed.
    const fitDistance = (radius / Math.sin(THREE.MathUtils.degToRad(camera.fov / 2))) * 1.1;
    // was (1.6, 1.3, 1.6) under the old Y-up frame — Y/Z swapped to match the same viewing angle
    camera.position.copy(new THREE.Vector3(1.6, 1.6, 1.3).normalize().multiplyScalar(fitDistance));

    const controls = new TrackballControls(camera, renderer.domElement);
    controls.staticMoving = true; // no inertia — see class javadoc, matches the old enableDamping=false intent
    controls.noPan = true;
    controls.minDistance = radius * 0.3;
    controls.maxDistance = radius * 6;
    controls.addEventListener('change', () => this.#render());
    // TrackballControls only computes anything inside update() — nothing calls that but our own
    // loop, so it must run for the duration of a drag/zoom (see class javadoc).
    controls.addEventListener('start', () => this.#startLoop());
    controls.addEventListener('end', () => this.#stopLoop());

    this.#renderer = renderer;
    this.#scene = scene;
    this.#camera = camera;
    this.#controls = controls;
    this.#mesh = mesh;

    this.#resizeObserver = new ResizeObserver(() => this.#resize());
    this.#resizeObserver.observe(this);
    this.#resize();
  }

  #resize() {
    if (!this.#renderer || !this.#camera) return;
    const { clientWidth: w, clientHeight: h } = this;
    if (w === 0 || h === 0) return;
    this.#renderer.setSize(w, h, false);
    this.#camera.aspect = w / h;
    this.#camera.updateProjectionMatrix();
    this.#controls?.handleResize(); // TrackballControls tracks the element's screen rect itself
    this.#render();
  }

  /**
   * Runs `controls.update()` (and, via its own `change` event, a render) every frame for as long
   * as a drag/zoom is in flight. A wheel-zoom fires `start` immediately followed by `end` on the
   * same tick — before this loop's first `requestAnimationFrame` callback ever runs — so
   * `#stopLoop` always does one last synchronous `update()`/`render()` itself rather than relying
   * on the loop to have produced at least one frame.
   */
  #startLoop() {
    if (this.#rafId != null) return;
    const tick = () => {
      this.#controls?.update();
      this.#rafId = requestAnimationFrame(tick);
    };
    this.#rafId = requestAnimationFrame(tick);
  }

  #stopLoop() {
    if (this.#rafId != null) {
      cancelAnimationFrame(this.#rafId);
      this.#rafId = null;
    }
    this.#controls?.update();
    this.#render();
  }

  #render() {
    if (!this.#renderer || !this.#scene || !this.#camera) return;
    this.#renderer.render(this.#scene, this.#camera);
  }

  /**
   * Renders one fresh frame and returns it as a PNG data URL — the camera-icon snapshot button in
   * `model-detail-dialog.js` calls this to produce a library thumbnail. Per threejs.org's own
   * screenshot guidance (https://threejs.org/manual/#tips#screenshot), `toDataURL()` is called
   * synchronously right after `render()`, in the same task: the WebGL drawing buffer is still
   * intact at that point even without the renderer's `preserveDrawingBuffer: true` flag (which
   * this component deliberately doesn't set — it would cost every frame of the on-demand render
   * loop above, not just this one-off capture).
   *
   * @returns {?string} a `data:image/png;base64,...` string, or `null` if there's no rendered
   *   scene to capture yet (still loading, errored, or torn down)
   */
  captureSnapshot() {
    if (this._state !== 'ready' || !this.#renderer) return null;
    this.#render();
    return this.#renderer.domElement.toDataURL('image/png');
  }

  #teardown() {
    if (this.#rafId != null) {
      cancelAnimationFrame(this.#rafId);
      this.#rafId = null;
    }
    this.#abortController?.abort();
    this.#abortController = null;
    this.#resizeObserver?.disconnect();
    this.#resizeObserver = null;
    this.#controls?.dispose();
    this.#controls = null;
    if (this.#mesh) {
      this.#mesh.geometry?.dispose();
      this.#mesh.material?.dispose();
      this.#mesh = null;
    }
    this.#renderer?.dispose();
    this.#renderer = null;
    this.#scene = null;
    this.#camera = null;
  }

  render() {
    const label = this.modelId ? `3D preview of ${this.modelId}` : '3D preview';
    return html`
      <canvas ?hidden=${this._state !== 'ready'} role="img" aria-label=${label}></canvas>
      ${this._state === 'loading' || this._state === 'empty' ? html`
        <div class="fallback"><rbx-icon name="modelCube" size="48"></rbx-icon></div>
      ` : ''}
      ${this._state === 'preparing' ? html`
        <div class="fallback preparing" role="status">
          <rbx-icon name="modelCube" size="48"></rbx-icon>
          <span>Preparing preview…</span>
        </div>
      ` : ''}
      ${this._state === 'error' ? html`<div class="error">${this._errorMessage}</div>` : ''}
    `;
  }
}
customElements.define('model-preview', ModelPreview);
