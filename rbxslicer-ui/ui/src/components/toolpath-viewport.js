import { LitElement, html, css } from 'lit';
import { bedVariant } from './bed-scene.js';
import { bedKey, buildBed, createStage, disposeObject, frameBed, loadBedAssets, tintBed } from './bed-stage.js';
import {
  EXTRUSION_STRIDE, SPEED_TOKENS, TYPE_TOKENS, colourExtrusions, parseCssColour,
} from './toolpath-colours.js';

/**
 * Draws every extrusion as a box in the shader from its two end points, so the toolpath is one
 * draw call and a layer scrub is just `instanceCount`. Each instance reads, from the interleaved
 * buffer, `aStart`/`aEnd` (mm), `aWidth`/`aHeight` (the line's cross-section) and a byte colour.
 * The box hangs below the nozzle tip: the segment's z is the top face. Normals are left to
 * `flatShading`, which derives them per fragment, so no normal basis is needed here.
 */
function extrusionMaterial(THREE) {
  const material = new THREE.MeshLambertMaterial({ flatShading: true });
  material.onBeforeCompile = (shader) => {
    shader.vertexShader = shader.vertexShader
      .replace('#include <common>', `#include <common>
        attribute vec3 aStart;
        attribute vec3 aEnd;
        attribute float aWidth;
        attribute float aHeight;
        attribute vec4 aColor;
        varying vec3 vInstanceColor;`)
      .replace('#include <begin_vertex>', `
        vec3 segment = aEnd - aStart;
        float segmentLength = length(segment);
        vec3 along = segmentLength > 1e-6 ? segment / segmentLength : vec3(1.0, 0.0, 0.0);
        vec3 across = cross(vec3(0.0, 0.0, 1.0), along);
        float acrossLength = length(across);
        across = acrossLength > 1e-4 ? across / acrossLength : vec3(0.0, 1.0, 0.0);
        vec3 up = cross(along, across);
        // a quarter width of overhang at each end hides the notch where two segments meet at an angle
        vec3 transformed = (aStart + aEnd) * 0.5
          + along * position.x * (segmentLength + aWidth * 0.5)
          + across * position.y * aWidth
          + up * (position.z * aHeight - aHeight * 0.5);
        vInstanceColor = aColor.rgb;`);
    shader.fragmentShader = shader.fragmentShader
      .replace('#include <common>', `#include <common>
        varying vec3 vInstanceColor;
        vec3 instanceSrgbToLinear(vec3 c) {
          return mix(c / 12.92, pow((c + 0.055) / 1.055, vec3(2.4)), step(vec3(0.04045), c));
        }`)
      .replace('#include <color_fragment>', `#include <color_fragment>
        diffuseColor.rgb = instanceSrgbToLinear(vInstanceColor);`);
  };
  return material;
}

/** The axis-aligned box around every segment's end points, or `null` for an empty buffer. */
function boundsOf(data, count) {
  if (count === 0) return null;
  const min = [Infinity, Infinity, Infinity];
  const max = [-Infinity, -Infinity, -Infinity];
  for (let i = 0; i < count; i++) {
    const o = i * EXTRUSION_STRIDE;
    for (let axis = 0; axis < 3; axis++) {
      const a = data[o + axis];
      const b = data[o + 3 + axis];
      if (a < min[axis]) min[axis] = a;
      if (b < min[axis]) min[axis] = b;
      if (a > max[axis]) max[axis] = a;
      if (b > max[axis]) max[axis] = b;
    }
  }
  return { min, max };
}

/** Fetches one of the toolpath buffers as float32. */
async function fetchFloats(url) {
  const response = await fetch(url);
  if (!response.ok) throw new Error(`Toolpath fetch failed (HTTP ${response.status})`);
  return new Float32Array(await response.arrayBuffer());
}

/**
 * `<toolpath-viewport>` — the Preview screen's 3D stage: the active printer's bed and print volume
 * (built by `bed-stage.js`, exactly as `bed-viewport.js` does for Prepare) with the sliced
 * toolpath on it as 3D extrusion boxes, plus the current layer's travel moves as lines.
 *
 * Presentational: the parent gives it a `preview` (the bridge's `SlicePreview`), which layer to
 * show up to, how to colour, and whether to draw travel. It fetches the two binary buffers itself
 * (`app://slice-preview/…` — they are too big for the JSON bridge) whenever `preview.slicedAt`
 * changes, and does nothing when only other fields change. `layer` is an index into
 * `preview.layers`; every layer up to and including it is drawn.
 *
 * three.js is loaded on demand (Rule L-8) and rendering is on demand — orbit, resize, a new layer
 * or a colour change — never a loop.
 */
class ToolpathViewport extends LitElement {
  static properties = {
    /** @type {?import('../bridge/bridge-contract.js').PrinterSummary} */
    printer: { type: Object },
    /** @type {?import('../bridge/bridge-contract.js').SlicePreview} */
    preview: { type: Object },
    /** Zero-based index of the topmost layer drawn; omitted/out of range means the last layer. */
    layer: { type: Number },
    /** @type {'type'|'reel'|'speed'} */
    colorBy: { type: String },
    showTravel: { type: Boolean },
    _loading: { state: true },
    _errorMessage: { state: true },
  };

  static styles = css`
    :host {
      display: block;
      position: relative;
      width: 100%;
      height: 100%;
    }
    canvas {
      display: block;
      width: 100%;
      height: 100%;
    }
    .note {
      position: absolute;
      inset: 0;
      display: flex;
      align-items: center;
      justify-content: center;
      padding: 12px;
      text-align: center;
      font-size: var(--fs-12);
      color: var(--text-3);
      pointer-events: none;
    }
  `;

  #modules = null;
  #stage = null; // { renderer, scene, camera, controls }
  #stagePending = null;
  #THREE = null;
  #bed = null; // { group, tinted }
  #bedKey = null;
  #bedGeneration = 0;
  /** The loaded toolpath: `{mesh, lines, data, key}`; `data` is kept to recolour without refetching. */
  #path = null;
  #pathKey = null;
  #pathGeneration = 0;
  #resizeObserver = null;
  #themeObserver = new MutationObserver(() => this.#applyTheme());
  #scheme = window.matchMedia('(prefers-color-scheme: dark)');
  #onScheme = () => this.#applyTheme();

  constructor() {
    super();
    this.printer = null;
    this.preview = null;
    this.layer = undefined;
    this.colorBy = 'type';
    this.showTravel = false;
    this._loading = false;
    this._errorMessage = '';
  }

  connectedCallback() {
    super.connectedCallback();
    this.#themeObserver.observe(document.body, { attributes: true, attributeFilter: ['class'] });
    this.#scheme.addEventListener('change', this.#onScheme);
    // Re-attached after a teardown: `updated()` won't fire without a property change.
    if (this.hasUpdated) {
      this.#syncBed();
      this.#syncPath();
    }
  }

  disconnectedCallback() {
    super.disconnectedCallback();
    this.#themeObserver.disconnect();
    this.#scheme.removeEventListener('change', this.#onScheme);
    this.#teardown();
  }

  /** Sets the loading state in the same update as the preview change that causes it (a follow-up
   *  set from `updated()` makes Lit warn about a change-in-update). */
  willUpdate(changed) {
    if (!changed.has('preview')) return;
    const loading = Boolean(this.preview) && this.preview.slicedAt !== this.#pathKey;
    this._loading = loading;
    if (loading) this._errorMessage = '';
  }

  updated(changed) {
    if (changed.has('printer')) this.#syncBed();
    if (changed.has('preview')) this.#syncPath();
    else if (changed.has('colorBy')) this.#recolour();
    if (changed.has('layer') || changed.has('showTravel')) this.#applyLayer();
  }

  /**
   * What is on screen right now: how many extrusion segments are drawn (every layer up to
   * {@link layer}) and how many travel segments (the current layer's, and only while
   * {@link showTravel} is on).
   *
   * @returns {{extrusions: number, travels: number}}
   */
  get drawn() {
    if (!this.#path) return { extrusions: 0, travels: 0 };
    const { mesh, lines } = this.#path;
    return { extrusions: mesh.geometry.instanceCount, travels: lines.visible ? lines.geometry.drawRange.count / 2 : 0 };
  }

  #loadModules() {
    this.#modules ??= Promise.all([
      import('three'),
      import('three/addons/loaders/OBJLoader.js'),
      import('three/addons/controls/OrbitControls.js'),
    ]).then(([THREE, { OBJLoader }, { OrbitControls }]) => ({ THREE, OBJLoader, OrbitControls }));
    return this.#modules;
  }

  /** Creates the renderer/scene/camera once; resolves to the stage (or `null` if torn down meanwhile). */
  #ensureStage() {
    this.#stagePending ??= this.#loadModules().then(({ THREE, OrbitControls }) => {
      if (!this.isConnected) return null;
      this.#THREE = THREE;
      if (!this.#stage) {
        this.#stage = createStage(THREE, OrbitControls, this.renderRoot.querySelector('canvas'), () => this.#render());
        this.#resizeObserver = new ResizeObserver(() => this.#resize());
        this.#resizeObserver.observe(this);
      }
      return this.#stage;
    });
    return this.#stagePending;
  }

  async #syncBed() {
    const key = bedKey(this.printer);
    if (key === this.#bedKey) return;
    this.#bedKey = key;
    const generation = ++this.#bedGeneration;
    const variant = bedVariant(this.printer);
    if (!variant) {
      this.#clearBed();
      return;
    }
    try {
      const stage = await this.#ensureStage();
      if (!stage || generation !== this.#bedGeneration) return;
      const { THREE, OBJLoader } = await this.#loadModules();
      const { objects, graphic } = await loadBedAssets(THREE, OBJLoader, variant);
      if (generation !== this.#bedGeneration || !this.#stage) {
        graphic.dispose();
        return;
      }
      this.#clearBed();
      const volume = this.printer.buildVolume;
      const { group, tinted } = buildBed(THREE, variant, objects, graphic, volume);
      stage.scene.add(group);
      this.#bed = { group, tinted };
      this.#frame();
      this.#applyTheme();
      this.#resize();
    } catch (e) {
      if (generation !== this.#bedGeneration) return;
      console.error('toolpath-viewport: failed to build the bed scene', e);
      this._errorMessage = e.message || 'Failed to load the print bed';
    }
  }

  async #syncPath() {
    const preview = this.preview;
    const key = preview ? preview.slicedAt : null;
    if (key === this.#pathKey) {
      this.#applyLayer();
      return;
    }
    this.#pathKey = key;
    const generation = ++this.#pathGeneration;
    this.#clearPath();
    if (!preview) return;
    try {
      const [stage, data, travels] = await Promise.all([
        this.#ensureStage(), fetchFloats(preview.extrusionsUrl), fetchFloats(preview.travelsUrl),
      ]);
      if (!stage || generation !== this.#pathGeneration) return;
      this.#buildPath(this.#THREE, stage, preview, data, travels);
      this._loading = false;
    } catch (e) {
      if (generation !== this.#pathGeneration) return;
      console.error('toolpath-viewport: failed to load the toolpath', e);
      this._loading = false;
      this._errorMessage = e.message || 'Failed to load the toolpath';
    }
  }

  #buildPath(THREE, stage, preview, data, travels) {
    const count = Math.floor(data.length / EXTRUSION_STRIDE);

    const box = new THREE.BoxGeometry(1, 1, 1);
    const geometry = new THREE.InstancedBufferGeometry();
    geometry.index = box.index;
    geometry.setAttribute('position', box.getAttribute('position'));
    geometry.setAttribute('normal', box.getAttribute('normal'));
    const interleaved = new THREE.InstancedInterleavedBuffer(data, EXTRUSION_STRIDE);
    geometry.setAttribute('aStart', new THREE.InterleavedBufferAttribute(interleaved, 3, 0));
    geometry.setAttribute('aEnd', new THREE.InterleavedBufferAttribute(interleaved, 3, 3));
    geometry.setAttribute('aWidth', new THREE.InterleavedBufferAttribute(interleaved, 1, 6));
    geometry.setAttribute('aHeight', new THREE.InterleavedBufferAttribute(interleaved, 1, 7));
    geometry.setAttribute('aColor', new THREE.InstancedBufferAttribute(new Uint8Array(count * 4), 4, true));
    geometry.instanceCount = count;
    const mesh = new THREE.Mesh(geometry, extrusionMaterial(THREE));
    mesh.frustumCulled = false; // an instanced geometry has no bounds of its own to cull by
    stage.scene.add(mesh);

    const lineGeometry = new THREE.BufferGeometry();
    lineGeometry.setAttribute('position', new THREE.BufferAttribute(travels, 3));
    const lineMaterial = new THREE.LineBasicMaterial({ transparent: true, depthWrite: false });
    const lines = new THREE.LineSegments(lineGeometry, lineMaterial);
    lines.frustumCulled = false;
    stage.scene.add(lines);

    this.#path = { mesh, lines, data, bounds: boundsOf(data, count) };
    this.#frame();
    this.#recolour();
    this.#applyLayer();
  }

  /**
   * Aims the orbit at the print — its bounding box centre — and backs off to fit it, but never
   * closer than a third of the whole-bed view, so a small part still sits visibly on its bed
   * instead of floating in a close-up. With no print yet (or none to frame) it frames the whole
   * build volume like Prepare does. Runs when a bed or a toolpath arrives, never on a layer scrub.
   */
  #frame() {
    const stage = this.#stage;
    const THREE = this.#THREE;
    if (!stage || !THREE) return;
    const volume = this.printer?.buildVolume;
    const bounds = this.#path?.bounds;
    if (!bounds) {
      if (this.#bed) frameBed(THREE, stage.camera, stage.controls, volume);
      return;
    }
    const { min, max } = bounds;
    const halfFov = THREE.MathUtils.degToRad(stage.camera.fov / 2);
    const radius = Math.max(Math.hypot(max[0] - min[0], max[1] - min[1], max[2] - min[2]) / 2, 5);
    const printFit = (radius / Math.sin(halfFov)) * 1.3;
    const volumeFit = (Math.hypot(volume?.x ?? 210, volume?.y ?? 150, volume?.z ?? 100) / 2 / Math.sin(halfFov)) * 1.2;
    const distance = Math.max(printFit, volumeFit * 0.3);
    const target = new THREE.Vector3((min[0] + max[0]) / 2, (min[1] + max[1]) / 2, (min[2] + max[2]) / 2);
    // Front-left, above — the front of the bed is y = 0 (same view as `frameBed`).
    stage.camera.position.copy(new THREE.Vector3(-0.5, -1.1, 0.8).normalize().multiplyScalar(distance).add(target));
    stage.camera.far = Math.max(volumeFit, distance) * 4;
    stage.camera.updateProjectionMatrix();
    stage.controls.target.copy(target);
    stage.controls.minDistance = Math.max(radius * 0.4, 5);
    stage.controls.maxDistance = Math.max(volumeFit, distance) * 2;
    stage.controls.update();
  }

  #clearPath() {
    if (!this.#path) return;
    this.#stage?.scene.remove(this.#path.mesh, this.#path.lines);
    disposeObject(this.#path.mesh);
    disposeObject(this.#path.lines);
    this.#path = null;
    this.#render();
  }

  #clearBed() {
    if (!this.#bed) return;
    this.#stage?.scene.remove(this.#bed.group);
    disposeObject(this.#bed.group);
    this.#bed = null;
    this.#render();
  }

  /** The topmost layer drawn, clamped into `preview.layers`; `null` with no layers. */
  #layerIndex() {
    const layers = this.preview?.layers;
    if (!layers?.length) return null;
    const wanted = Number.isFinite(this.layer) ? this.layer : layers.length - 1;
    return Math.min(Math.max(Math.trunc(wanted), 0), layers.length - 1);
  }

  /** Draws extrusions up to the layer, and (optionally) only that layer's travel moves. */
  #applyLayer() {
    const index = this.#layerIndex();
    if (!this.#path || index === null) return;
    const layers = this.preview.layers;
    this.#path.mesh.geometry.instanceCount = layers[index].extrusionEnd;
    const first = index > 0 ? layers[index - 1].travelEnd : 0;
    this.#path.lines.visible = Boolean(this.showTravel);
    // two vertices per travel segment
    this.#path.lines.geometry.setDrawRange(first * 2, (layers[index].travelEnd - first) * 2);
    this.#render();
  }

  /** The token-derived colours for the current theme and the sliced reels. */
  #palette() {
    const style = getComputedStyle(this);
    const colour = (token) => parseCssColour(style.getPropertyValue(token))?.rgb ?? [136, 135, 128];
    const fallback = colour('--info');
    const reelColour = (extruder) => {
      const hex = this.preview?.reels?.find((r) => r.extruder === extruder)?.colourHex;
      return parseCssColour(hex ? `#${hex}` : '')?.rgb ?? fallback;
    };
    return {
      types: TYPE_TOKENS.map(colour),
      reels: [reelColour(0), reelColour(1)],
      speed: SPEED_TOKENS.map(colour),
    };
  }

  #recolour() {
    if (!this.#path || !this.preview) return;
    const attribute = this.#path.mesh.geometry.getAttribute('aColor');
    colourExtrusions(this.#path.data, attribute.count, this.colorBy, this.#palette(), this.preview.speed, attribute.array);
    attribute.needsUpdate = true;
    this.#render();
  }

  /** Re-reads the design tokens (also runs on a theme flip). */
  #applyTheme() {
    if (!this.#THREE) return;
    const style = getComputedStyle(this);
    if (this.#bed) tintBed(this.#bed.tinted, style);
    if (this.#path) {
      const travel = parseCssColour(style.getPropertyValue('--feature-travel'));
      if (travel) {
        const [r, g, b] = travel.rgb;
        this.#path.lines.material.color.setRGB(r / 255, g / 255, b / 255, this.#THREE.SRGBColorSpace);
        this.#path.lines.material.opacity = travel.alpha;
      }
      this.#recolour();
    }
    this.#render();
  }

  #resize() {
    if (!this.#stage) return;
    const { clientWidth: w, clientHeight: h } = this;
    if (w === 0 || h === 0) return;
    this.#stage.renderer.setSize(w, h, false);
    this.#stage.camera.aspect = w / h;
    this.#stage.camera.updateProjectionMatrix();
    this.#render();
  }

  #render() {
    if (!this.#stage) return;
    this.#stage.renderer.render(this.#stage.scene, this.#stage.camera);
  }

  #teardown() {
    this.#bedGeneration++;
    this.#pathGeneration++;
    this.#bedKey = null;
    this.#pathKey = null;
    this.#resizeObserver?.disconnect();
    this.#resizeObserver = null;
    this.#clearPath();
    this.#clearBed();
    this.#stage?.controls.dispose();
    this.#stage?.renderer.dispose();
    this.#stage = null;
    this.#stagePending = null; // a reconnect builds a fresh stage
  }

  render() {
    return html`
      <canvas role="img" aria-label="3D view of the sliced toolpath on the print bed. Drag to orbit, scroll to zoom."></canvas>
      ${!this.printer ? html`<div class="note">No printer selected</div>` : ''}
      ${this._errorMessage ? html`<div class="note">${this._errorMessage}</div>` : ''}
      ${this._loading && !this._errorMessage ? html`<div class="note">Loading toolpath…</div>` : ''}
    `;
  }
}

customElements.define('toolpath-viewport', ToolpathViewport);
