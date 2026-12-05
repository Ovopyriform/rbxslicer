import { LitElement, html, css } from 'lit';
import {
  bedVariant, childSelectables, drillPath, groupSelection, isMacPlatform, isMultiSelectKey, leafExtruders, leafUrls, modelKey,
  modelPlacement, nextGroupName, nodeAt, nodeSelection, sameSelection, selectables,
} from './bed-scene.js';
import { effectiveExtruder, nozzleHeaterCount } from './printer-hardware.js';
import { bedFocus, bedKey, buildBed, createStage, disposeObject, focusCamera, frameBed, loadBedAssets, tintBed } from './bed-stage.js';
import '../design-system/icon-button.js';
import './model-toolbar.js';
import './group-toolbar.js';
import './transform-panel.js';
import {
  RING_ANGLE, applyFittedPlacement, createHandles, groundPoint, placementOf, ringAxes, ringSweepDegrees, roundTenth,
  clampZ, translateAlongAxis, wrapDegrees, worldBounds,
} from './transform-handles.js';

/** How far (mm) past the print volume a point may sit before it's flagged — float noise at a wall or the bed. */
const OUTSIDE_TOLERANCE_MM = 0.05;
/** The smallest sphere the centre button zooms to, so a tiny model doesn't fill the view. */
const MIN_FOCUS_RADIUS_MM = 15;

/**
 * Tints the parts of `material`'s meshes that lie outside the print volume. `uniforms` is shared by
 * every model material: `uVolume` (mm; all zero switches the tint off) and `uOutside` (the colour).
 * Tested per fragment on world position, so a model straddling a wall is split exactly at it.
 */
export function markOutsideVolume(material, uniforms) {
  material.onBeforeCompile = (shader) => {
    shader.uniforms.uVolume = uniforms.uVolume;
    shader.uniforms.uOutside = uniforms.uOutside;
    shader.vertexShader = shader.vertexShader
      .replace('#include <common>', '#include <common>\nvarying vec3 vOutsidePos;')
      .replace('#include <begin_vertex>', '#include <begin_vertex>\nvOutsidePos = (modelMatrix * vec4(transformed, 1.0)).xyz;');
    shader.fragmentShader = shader.fragmentShader
      .replace('#include <common>', '#include <common>\nvarying vec3 vOutsidePos;\nuniform vec3 uVolume;\nuniform vec3 uOutside;')
      .replace('#include <tonemapping_fragment>', `
        vec3 past = max(-vOutsidePos, vOutsidePos - uVolume);
        if (uVolume.x > 0.0 && max(past.x, max(past.y, past.z)) > ${OUTSIDE_TOLERANCE_MM.toFixed(2)})
          gl_FragColor.rgb = mix(gl_FragColor.rgb, uOutside, 0.75);
        #include <tonemapping_fragment>`);
  };
  material.customProgramCacheKey = () => 'outside-volume';
  return material;
}

/** @typedef {import('../bridge/bridge-contract.js').PrinterSummary} PrinterSummary */
/** @typedef {import('../bridge/bridge-contract.js').ProjectModel} ProjectModel */

/**
 * Each project's last camera view (`{position, target, focus}`), by `projectKey` — session-only UI
 * state, never persisted or sent to the host. Module-level rather than per element because
 * `<prepare-view>` (and so this viewport) is unmounted whenever Preview or Monitor is showing.
 *
 * @type {Map<string, {position: number[], target: number[], focus: 'bed'|'model'}>}
 */
const viewsByProject = new Map();

/**
 * `<bed-viewport .printer=…>` — the Prepare screen's 3D stage: the active printer's bed (legacy
 * OBJ geometry, `ui/public/bed_models/`, see `BED_MODELS.md`) with its print volume drawn as a
 * dashed box outline. Which assets and what box come from the pure helpers in `bed-scene.js`.
 *
 * Same stack and rules as `model-preview.js`: `three` and its addons are dynamic-imported
 * (Rule L-8), world-up is `Z` to match `rbxslicer/COORDINATES.md`, the renderer clears to
 * transparent so the stage's own gradient shows through, rendering is on demand (no idle loop),
 * and every GPU resource is disposed on teardown. Makes no bridge call (Rule L-7).
 *
 * **`OrbitControls`, not `TrackballControls`** — the opposite call from `model-preview.js`, for the
 * opposite reason: that viewer inspects an arbitrary free-floating object, where a fixed up axis
 * fights the user; this one shows a machine bed with a real "down", so a slicer-style orbit that
 * keeps the bed level (and stops at the horizon) is what's wanted.
 *
 * Colours come from design tokens (`--model-edge` frame, `--model-base` sheet, `--model-light`
 * clips, `--text-3` outline), not the legacy app's hardcoded `#0a0a0a`/`#a0a0a0`/`#f0f0f0`, and are
 * re-read when the light/dark theme flips. Only a change of bed variant or print-volume size
 * rebuilds anything — printers pushes arrive constantly and most don't touch either.
 *
 * `.models` are the active project's models (`ProjectModel`): each is a fetched local-space mesh,
 * placed by `modelPlacement` in the same frame as the bed. They live in their own group, so
 * changing them never rebuilds the bed (and vice versa); geometry is cached by `meshUrl`, which is
 * content-addressed. They're drawn in the colour of the reel their `extruder` names (`--info` when that
 * reel is absent or has no colour) — the bed itself already uses the `--model-*` greys, and a grey
 * part would vanish into the sheet. A mesh that fails to load is logged and skipped.
 *
 * **Groups.** A `ProjectModel` with `parts` is drawn as one `THREE.Group` holding a node per part —
 * a mesh for a leaf, a nested group for a group made from several models (`ProjectModelPart#parts`),
 * to any depth — and is selected group-first. A first click selects the whole top-level model
 * (`_selected` is `{index, key}` for a group): full toolbar, handles and panel. Each further click
 * goes one level deeper towards the struck leaf, or across to a sibling of the selected node
 * (`bed-scene.js#drillPath`); the selection then carries a `path` (the `parts` positions to follow),
 * the toolbar is reduced to name, material and delete, and the handles and panel are hidden. A click
 * on the selected leaf goes back up to its group. Nodes never move relative to one another: a
 * press-and-drag on any of them moves the whole top-level model and leaves it selected. With a group
 * or one of its nodes selected, the selection waits on the press: released within 4px it is the
 * click's, and only once the pointer moves is the top-level model selected and dragged.
 * `model-placement-change` carries only the model's `index`. `model-extruder-change`/`model-delete`
 * carry `{index, path}` (`[]` for the whole top-level model, which then applies to every leaf).
 * Escape on a nested node goes up one level; the arrow keys step through top-level models, or
 * through the siblings of the selected node.
 *
 * **Selection.** A click (pointer down/up within 4px, so an orbit drag never counts) on a model
 * selects it (the others dim to `--text-3`, the outline is `--text`); a click on empty bed, or Escape, clears it; ArrowLeft/ArrowRight on the focused
 * canvas cycle through the models (Rule A-4). The selected model is drawn with three's
 * `OutlinePass`. The `EffectComposer` is only used while something is selected — with no
 * selection the scene renders straight to the transparent canvas exactly as before, so the stage
 * gradient behind it can't be affected. Selection is identified by `index` + `meshUrl` (a group:
 * `index` + `key`; a node inside one: also its `path`) and clears itself when that leaves `.models`.
 *
 * **Multi-select.** With Command (Mac) or Control (elsewhere) held, a click adds the top-level model
 * or group under the pointer to the selection, or removes it again (`_picked`, two or more of them;
 * one on its own is just `_selected`). While the key is held nothing is grabbed or dragged and the
 * toolbar, handles and panel are hidden, though the selection stays drawn; releasing it brings them
 * back for a single selection. Two or more picks show a `<group-toolbar>` over them instead, whose
 * `create-group` becomes a bubbling, composed `model-group` `{indices, name}`; the group that results
 * is selected when it arrives in `.models`. A selected group with `origin: 'USER'` (not an imported
 * multi-part `SPLIT` one) gives its `<model-toolbar>` an Ungroup button, re-emitted as `model-ungroup`
 * `{index, path}`; the group's children take its place, and the now stale selection clears itself.
 * A top-level one also gets a padlock toggle (`lockable`), re-emitted as `model-lock-change`
 * `{index, path, locked}`; the lock shows from the group's `locked` flag.
 *
 * A `<model-toolbar>` floats above the selected model: after every render the top-centre of its
 * world bounding box is projected to the screen and the toolbar's wrapper moved there (an
 * imperative write to that inner element, not Lit state — it runs every orbit frame). Its events
 * are re-emitted here with the model's `index` as bubbling, composed `model-extruder-change`
 * `{index, extruder}` and `model-scale-change` `{index, scale}`; the viewport still makes no
 * bridge call (Rule L-7) — the host passes `.busy`/`.error` for the write in flight.
 *
 * **Transform handles.** A selected model also gets grab handles (`transform-handles.js`): a
 * double-headed Z (height) arrow left of the rings at the model's mid-height, and three gimbal-oriented
 * rotate rings around it, all drawn in an overlay pass that wraps the model (hidden behind it) but never sits behind the bed (circular cross-sections,
 * screen-constant thickness). X/Y have no handle: pressing on any model's body selects it and dragging
 * slides it across the bed, the grabbed point staying under the cursor (`groundPoint`). A drag previews on the local mesh with
 * no bridge traffic and commits once, on release, as bubbling, composed `model-placement-change`
 * `{index, x, y, z, turn, lean, twist}` (x/y/z = the bounding box's bottom-centre, bed mm); Escape
 * mid-drag reverts. A `<transform-panel>` at the top-left shows and edits the same numbers. Handles
 * are inert while `.busy`, and meshes snap back to the pushed models when a write ends (so a failed
 * write doesn't leave the preview pose behind).
 */
class BedViewport extends LitElement {
  static properties = {
    /** @type {?PrinterSummary} the active printer */
    printer: { type: Object },
    /** @type {ProjectModel[]} the active project's models */
    models: { type: Array },
    /** @type {?string} the active project's id — its camera view is remembered under it (see {@link viewsByProject}) */
    projectKey: { type: String },
    /** A model write is in flight — passed to the toolbar. */
    busy: { type: Boolean },
    /** @type {string} message from the last failed model write — passed to the toolbar */
    error: { type: String },
    /** @type {?{index: number, path?: number[], meshUrl?: string, key?: string}} the selected model, group — or a node inside one */
    _selected: { state: true },
    /** @type {{index: number, meshUrl?: string, key?: string}[]} two or more top-level models picked together (then `_selected` is null) */
    _picked: { state: true },
    /** The multi-select key (Command on a Mac, Control elsewhere) is down. */
    _modifier: { state: true },
    /** @type {?object} the placement being dragged, shown live in the panel */
    _live: { state: true },
    /** @type {?{kind: string, axis: string}} the handle being dragged */
    _dragging: { state: true },
    /** @type {'bed'|'model'} what the camera is centred on — the centre button toggles it */
    _focus: { state: true },
    _state: { state: true }, // 'empty' | 'loading' | 'ready' | 'error'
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
    canvas:focus-visible {
      outline: none;
      box-shadow: inset 0 0 0 1.5px var(--info);
    }
    .details {
      position: absolute;
      top: 16px;
      left: 16px;
      z-index: 2;
    }
    .centre {
      position: absolute;
      top: 16px;
      right: 16px;
      z-index: 2;
    }
    .anchor {
      position: absolute;
      top: 0;
      left: 0;
      z-index: 2;
      visibility: hidden; /* shown by #positionToolbar once it has a place to be */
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
    }
  `;

  #THREE = null;
  #renderer = null;
  #scene = null;
  #camera = null;
  #controls = null;
  /** Everything rebuilt on a bed/volume change; disposed together. */
  #content = null;
  /** `{material, token}` pairs re-coloured on a theme flip. */
  #tinted = [];
  #builtKey = null;
  /** Project models: own group + shared material, never torn down by a bed rebuild. */
  #modelGroup = null;
  #modelMaterial = null; // the `--info` fallback
  #reelMaterials = new Map(); // `#RRGGBB` -> material, one per reel colour in use
  #reelSignature = ''; // present/colour of each reel, so printer pushes only re-tint on a real change
  /** Neutral material for the unselected models while one is selected. */
  #dimMaterial = null;
  /** Shared by every model material, see {@link markOutsideVolume}. */
  #outside = null;
  /** `meshUrl` → Promise<BufferGeometry>; cleared (and disposed) on teardown. */
  #geometries = new Map();
  #modelGeneration = 0;
  /** `index:part` → the toolbar's view of a selected part; reset whenever `.models` is replaced (see {@link #modelFor}). */
  #partViews = new Map();
  /** Post-processing, built the first time something is selected: see the class Javadoc. */
  #post = null; // { composer, outline, passes }
  #addons = null; // { EffectComposer, RenderPass, OutlinePass, OutputPass }
  #pointerDown = null;
  #mac = isMacPlatform(globalThis.navigator?.platform);
  /** The group `model-group` asked for, selected once it arrives in `.models`: `{index, name}`. */
  #pendingGroup = null;
  /** The top-level index `selectModel` asked for, selected once it arrives in `.models`. */
  #pendingSelect = null;
  /** The last detail announced in `selection-change`, as JSON. */
  #announced = JSON.stringify({ copyIndex: null, canDelete: false, canGroup: false, canUngroup: false });
  #onModifierKey = (e) => { this._modifier = isMultiSelectKey(e, this.#mac); };
  #onWindowBlur = () => { this._modifier = false; };
  /** Transform handles (overlay scene), built with the stage; `#hover` is the handle id under the pointer. */
  #handles = null;
  #hover = null;
  /** The handle drag in progress: `{id, kind, axis, model, base, pose, start, step, centre, faces}`. */
  #handleDrag = null;
  #onHandleDown = (e) => this.#handleDown(e);
  #onHandleHover = (e) => this.#handleHover(e);
  #onHandleLeave = () => { this.#setHover(null); this.#syncCursor(); };
  #onDragMove = (e) => this.#dragMove(e);
  #onDragUp = (e) => this.#endHandleDrag(false, e);
  #onDragCancel = () => this.#endHandleDrag(true);
  #loadPending = false;
  #resizeObserver = null;
  #abortController = null;
  #themeObserver = new MutationObserver(() => this.#applyColours());
  #scheme = window.matchMedia('(prefers-color-scheme: dark)');
  #onScheme = () => this.#applyColours();

  constructor() {
    super();
    this.printer = null;
    this.models = [];
    this.projectKey = null;
    this.busy = false;
    this.error = '';
    this._selected = null;
    this._picked = [];
    this._modifier = false;
    this._live = null;
    this._dragging = null;
    this._focus = 'bed';
    this._state = 'empty';
    this._errorMessage = '';
  }

  connectedCallback() {
    super.connectedCallback();
    this.#themeObserver.observe(document.body, { attributes: true, attributeFilter: ['class'] });
    this.#scheme.addEventListener('change', this.#onScheme);
    window.addEventListener('keydown', this.#onModifierKey);
    window.addEventListener('keyup', this.#onModifierKey);
    window.addEventListener('blur', this.#onWindowBlur);
    // Re-attached after a teardown: `updated()` won't fire without a property change.
    if (this.hasUpdated && this.printer) {
      this.#builtKey = this.#keyFor(this.printer);
      this.#load();
    }
  }

  disconnectedCallback() {
    super.disconnectedCallback();
    this.#themeObserver.disconnect();
    this.#scheme.removeEventListener('change', this.#onScheme);
    window.removeEventListener('keydown', this.#onModifierKey);
    window.removeEventListener('keyup', this.#onModifierKey);
    window.removeEventListener('blur', this.#onWindowBlur);
    this._modifier = false;
    this.#teardown();
  }

  /** Sets the loading/empty state in the same update as the printer change that caused it (a
   *  follow-up set from `updated()` makes Lit warn about a change-in-update); `updated()` below
   *  then kicks off the actual load. */
  willUpdate(changed) {
    if (changed.has('models')) this.#partViews.clear();
    // A drag started by pressing an unselected model selects that model in the same update — it keeps going.
    if (changed.has('models') || (changed.has('_selected') && !this.#dragsSelection())) this.#endHandleDrag(true);
    if (changed.has('models') && this._selected && !this.#modelFor(this._selected)) this._selected = null;
    if (changed.has('models')) this.#reconcilePicks();
    if (changed.has('printer')) {
      const key = this.#keyFor(this.printer);
      this.#loadPending = key !== this.#builtKey;
      if (this.#loadPending) {
        this.#builtKey = key;
        this._state = key ? 'loading' : 'empty';
      }
    }
    // A pending load rebuilds the bed and applies the view itself (see #buildContent).
    if (changed.has('projectKey') && !this.#loadPending) this.#showProjectView();
  }

  updated(changed) {
    if (changed.has('models')) this.#syncModels();
    if (changed.has('models') || changed.has('_selected') || changed.has('_picked')) this.#announceSelection();
    // A write just ended: put every mesh back to its pushed placement (undoes a failed write's preview).
    if (changed.has('busy') && changed.get('busy') && !this.busy) this.#restorePlacements();
    const signature = this.#reelSigFor(this.printer);
    const reelsChanged = signature !== this.#reelSignature;
    this.#reelSignature = signature;
    if (changed.has('_selected') || changed.has('_picked') || (reelsChanged && changed.has('printer'))) this.#applySelection();
    else if (changed.has('_modifier')) this.#render(); // the handles and the toolbar come and go with the key
    // The toolbar sizes itself asynchronously; place it once it has (and after any content change).
    this.renderRoot.querySelector('model-toolbar, group-toolbar')?.updateComplete.then(() => this.#positionToolbar());
    if (!this.#loadPending) return;
    this.#loadPending = false;
    this.#load();
  }

  /** Identity of everything the scene is built from — bed variant plus volume size. */
  #keyFor(printer) {
    return bedKey(printer);
  }

  async #load() {
    this.#abortController?.abort();
    this.#abortController = new AbortController();
    const { signal } = this.#abortController;

    const variant = bedVariant(this.printer);
    if (!variant) {
      this.#clearContent();
      if (this._state !== 'empty') this._state = 'empty';
      return;
    }
    const volume = this.printer.buildVolume;
    if (this._state !== 'loading') this._state = 'loading';

    try {
      const [THREE, { OBJLoader }, { OrbitControls }, { EffectComposer }, { RenderPass }, { OutlinePass }, { OutputPass }] =
        await Promise.all([
          import('three'),
          import('three/addons/loaders/OBJLoader.js'),
          import('three/addons/controls/OrbitControls.js'),
          import('three/addons/postprocessing/EffectComposer.js'),
          import('three/addons/postprocessing/RenderPass.js'),
          import('three/addons/postprocessing/OutlinePass.js'),
          import('three/addons/postprocessing/OutputPass.js'),
        ]);
      this.#addons = { EffectComposer, RenderPass, OutlinePass, OutputPass };
      const { objects, graphic } = await loadBedAssets(THREE, OBJLoader, variant);
      if (signal.aborted) {
        graphic.dispose();
        return;
      }

      this.#THREE = THREE;
      this.#ensureStage(THREE, OrbitControls);
      this.#buildContent(THREE, variant, objects, graphic, volume);
      this.#applyColours();
      this._state = 'ready';
      this.#syncModels();
      await this.updateComplete;
      this.#resize();
    } catch (e) {
      if (signal.aborted) return; // superseded by a newer load (or disconnect)
      console.error('bed-viewport: failed to build the bed scene', e);
      this._state = 'error';
      this._errorMessage = e.message || 'Failed to load the print bed';
    }
  }

  /** Creates renderer/scene/camera/controls once; later loads only swap the content. */
  #ensureStage(THREE, OrbitControls) {
    if (this.#renderer) return;
    const canvas = this.renderRoot.querySelector('canvas');
    const { renderer, scene, camera, controls } = createStage(THREE, OrbitControls, canvas, () => this.#render());

    this.#outside = { uVolume: { value: new THREE.Vector3() }, uOutside: { value: new THREE.Color() } };
    this.#modelMaterial = markOutsideVolume(new THREE.MeshLambertMaterial({ flatShading: true }), this.#outside);
    this.#dimMaterial = markOutsideVolume(new THREE.MeshLambertMaterial({ flatShading: true }), this.#outside);
    this.#modelGroup = new THREE.Group();
    scene.add(this.#modelGroup);
    this.#handles = createHandles(THREE);
    canvas.addEventListener('pointerdown', this.#onHandleDown, { capture: true });
    canvas.addEventListener('pointermove', this.#onHandleHover);
    canvas.addEventListener('pointerleave', this.#onHandleLeave);

    this.#renderer = renderer;
    this.#scene = scene;
    this.#camera = camera;
    this.#controls = controls;
    // 'end' fires for user gestures only, not for the programmatic framing/focus moves below.
    controls.addEventListener('end', () => this.#saveView());

    this.#resizeObserver = new ResizeObserver(() => this.#resize());
    this.#resizeObserver.observe(this);
  }

  #buildContent(THREE, variant, objects, graphic, volume) {
    this.#clearContent();
    const { group, tinted, hasVolume } = buildBed(THREE, variant, objects, graphic, volume);
    this.#tinted = tinted;
    this.#outside?.uVolume.value.set(...(hasVolume ? [volume.x, volume.y, volume.z] : [0, 0, 0]));
    this.#scene.add(group);
    this.#content = group;
    frameBed(THREE, this.#camera, this.#controls, volume);
    this._focus = 'bed';
    this.#restoreView();
  }

  /** Remembers the camera under the current project (no-op without one). */
  #saveView() {
    if (!this.projectKey || !this.#camera || !this.#controls) return;
    viewsByProject.set(this.projectKey, {
      position: this.#camera.position.toArray(),
      target: this.#controls.target.toArray(),
      focus: this._focus,
    });
  }

  /** Puts the camera back where the current project left it; false when it has no remembered view. */
  #restoreView() {
    const saved = this.projectKey ? viewsByProject.get(this.projectKey) : null;
    if (!saved || !this.#camera || !this.#controls) return false;
    this.#camera.position.fromArray(saved.position);
    this.#controls.target.fromArray(saved.target);
    this.#controls.update();
    this._focus = saved.focus;
    this.#render();
    return true;
  }

  /** Another project became active: its own view, or the default framing of the bed if it has none yet. */
  #showProjectView() {
    if (!this.#THREE || !this.#camera || !this.#content) return;
    if (this.#restoreView()) return;
    frameBed(this.#THREE, this.#camera, this.#controls, this.printer?.buildVolume);
    this._focus = 'bed';
    this.#render();
  }

  /**
   * Toggles the camera between the models and the build volume, keeping the angle it is viewed
   * from: the selected model (or group), else every model together, then back to the volume.
   */
  #toggleFocus() {
    if (!this.#THREE || !this.#camera) return;
    const THREE = this.#THREE;
    const volume = this.printer?.buildVolume;
    const box = this._focus === 'bed' ? this.#modelsBounds() : null;
    if (this._focus === 'bed' && !box) return;
    if (box) {
      const sphere = box.getBoundingSphere(new THREE.Sphere());
      focusCamera(THREE, this.#camera, this.#controls, sphere.center, Math.max(sphere.radius, MIN_FOCUS_RADIUS_MM), volume);
    } else {
      const { centre, radius } = bedFocus(THREE, volume);
      focusCamera(THREE, this.#camera, this.#controls, centre, radius, volume);
    }
    this._focus = box ? 'model' : 'bed';
    this.#saveView();
    this.#render();
  }

  /** World bounds of the selected model or group, else of every model; null with none on the bed. */
  #modelsBounds() {
    const selected = this.#selectionRoots();
    const objects = selected.length ? selected : (this.#modelGroup?.children ?? []);
    if (!objects.length) return null;
    const box = new this.#THREE.Box3();
    for (const object of objects) box.union(worldBounds(this.#THREE, object).box);
    return box;
  }

  /** Re-reads the design tokens into every tinted material (also runs on a theme flip). */
  #applyColours() {
    if (!this.#THREE || !this.#tinted.length) return;
    const style = getComputedStyle(this);
    tintBed(this.#tinted, style);
    const modelColour = style.getPropertyValue('--info').trim();
    if (modelColour) {
      this.#modelMaterial?.color.set(modelColour);
    }
    // The outline contrasts with the selected model's own --info rather than matching it.
    const outlineColour = style.getPropertyValue('--text').trim();
    if (outlineColour) {
      this.#post?.outline.visibleEdgeColor.set(outlineColour);
      this.#post?.outline.hiddenEdgeColor.set(outlineColour);
    }
    this.#handles?.tint(style);
    const outsideColour = style.getPropertyValue('--danger').trim();
    if (outsideColour) this.#outside?.uOutside.value.set(outsideColour);
    const dimColour = style.getPropertyValue('--text-3').trim();
    if (dimColour) this.#dimMaterial?.color.set(dimColour);
    this.#render();
  }

  /** The cached geometry for a model mesh URL — packed little-endian float32 triples. */
  #geometryFor(url) {
    let pending = this.#geometries.get(url);
    if (!pending) {
      const THREE = this.#THREE;
      pending = fetch(url)
        .then((response) => {
          if (!response.ok) throw new Error(`Mesh fetch failed (HTTP ${response.status})`);
          return response.arrayBuffer();
        })
        .then((buffer) => {
          const geometry = new THREE.BufferGeometry();
          geometry.setAttribute('position', new THREE.BufferAttribute(new Float32Array(buffer), 3));
          geometry.computeVertexNormals();
          return geometry;
        });
      pending.catch(() => this.#geometries.delete(url)); // let a later sync retry
      this.#geometries.set(url, pending);
    }
    return pending;
  }

  /** Poses `object` (a model, a group, or a part within one) from a `ProjectModel`/part `transform`. */
  #pose(object, transform) {
    const placement = modelPlacement(transform);
    object.rotation.order = placement.order;
    object.position.set(...placement.position);
    object.rotation.set(...placement.rotation);
    object.scale.set(...placement.scale);
  }

  /**
   * Makes the model group match `.models`: a leaf is one mesh; a group is a `THREE.Group` posed by
   * the group's transform holding one node per part — a mesh, or a group of its own — each posed by
   * its own (identity, in practice, for the parts of an imported model; a model gathered into a user
   * group keeps the placement it had). Superseded syncs bail out after their fetches.
   */
  async #syncModels() {
    if (!this.#THREE || !this.#modelGroup) return; // the stage isn't up yet; #load syncs when it is
    const THREE = this.#THREE;
    const generation = ++this.#modelGeneration;
    const loaded = await Promise.all((this.models ?? []).map(async (model) => {
      try {
        return { model, geometries: await Promise.all(leafUrls(model).map((url) => this.#geometryFor(url))) };
      } catch (e) {
        console.error('bed-viewport: failed to load model mesh', model.name, e);
        return null;
      }
    }));
    if (generation !== this.#modelGeneration || !this.#modelGroup) return;

    this.#modelGroup.clear(); // geometry stays cached; the material is shared
    for (const entry of loaded) {
      if (!entry) continue;
      const { model, geometries } = entry;
      let next = 0; // the leaves come out in the order leafUrls listed them
      const build = (node, path) => {
        let object;
        if (node.parts) {
          object = new THREE.Group();
          object.userData = { index: model.index, path, key: modelKey(node) };
          node.parts.forEach((part, i) => object.add(build(part, [...path, i])));
        } else {
          object = new THREE.Mesh(geometries[next++], this.#modelMaterial);
          object.userData = { index: model.index, path, meshUrl: node.meshUrl, extruder: node.extruder ?? 0 };
        }
        this.#pose(object, node.transform);
        return object;
      };
      const root = build(model, []);
      root.userData.key = modelKey(model);
      this.#modelGroup.add(root);
    }
    this.#applySelection(); // the meshes were rebuilt — re-point the outline at the new one
    this.#applyColours();
    this.requestUpdate(); // the panel reads the new meshes' placement
  }

  /** Re-poses every model (a group as a whole) from `.models` (undoing any un-committed drag preview). */
  #restorePlacements() {
    for (const root of this.#modelGroup?.children ?? []) {
      const model = (this.models ?? []).find((m) => m.index === root.userData.index && modelKey(m) === root.userData.key);
      if (!model) continue;
      this.#pose(root, model.transform);
      root.userData.boundsKey = null;
    }
    this.requestUpdate();
    this.#render();
  }

  /** Heater count and present reels' colours — changes only when the head or a reel is swapped or removed. */
  #reelSigFor(printer) {
    const reels = (printer?.reels ?? []).map((r) => `${r.reel}:${r.present ? r.colourHex ?? '' : ''}`);
    return [nozzleHeaterCount(printer?.head), ...reels].join('|');
  }

  /** The material for a model on `extruder`: the colour of the reel it prints from, else the `--info` fallback. */
  #materialFor(extruder) {
    const slot = effectiveExtruder(this.printer, extruder);
    const reel = this.printer?.reels?.find((r) => r.reel === slot);
    if (!reel?.present || !reel.colourHex) return this.#modelMaterial;
    const colour = `#${reel.colourHex}`;
    let material = this.#reelMaterials.get(colour);
    if (!material) {
      material = markOutsideVolume(new this.#THREE.MeshLambertMaterial({ flatShading: true, color: colour }), this.#outside);
      this.#reelMaterials.set(colour, material);
    }
    return material;
  }

  /**
   * What the toolbar shows for a selection, or `undefined` once it's gone from `.models`. A leaf is
   * its own `.models` entry. A group, or a node inside one, is shown under its own name with its
   * leaves' common extruder (a leaf's own; `null` when they differ), and the top-level model's `index`
   * and transform — a node inside a group also carries its `path`. Cached per `.models` so the toolbar
   * isn't handed a fresh object on every render (a changed `.model` discards its half-typed draft).
   */
  #modelFor(selected) {
    const model = (this.models ?? []).find((m) => m.index === selected.index);
    if (!model) return undefined;
    const path = selected.path ?? [];
    const node = nodeAt(model, path);
    if (!node) return undefined;
    if (node.parts ? selected.key !== modelKey(node) : selected.key != null || selected.meshUrl !== node.meshUrl) return undefined;
    if (!path.length && !node.parts) return model;
    const cacheKey = `${model.index}:${path.join('.')}`;
    let view = this.#partViews.get(cacheKey);
    if (!view) {
      const extruders = new Set(leafExtruders(node)); // the leaves' common extruder, or `null` ("mixed") when they differ
      view = { index: model.index, name: node.name, extruder: extruders.size === 1 ? [...extruders][0] : null, transform: model.transform };
      if (node.locked) view.locked = true;
      if (path.length) view.path = path;
      this.#partViews.set(cacheKey, view);
    }
    return view;
  }

  /** Every drawn leaf mesh, at any depth — the things a click can hit, and what is dimmed/outlined/tinted. */
  #meshes() {
    return (this.#modelGroup?.children ?? []).flatMap((root) => this.#meshesUnder(root));
  }

  #meshesUnder(object) {
    const meshes = [];
    object.traverse((o) => { if (o.isMesh) meshes.push(o); });
    return meshes;
  }

  /** The scene object a selection names — a leaf's mesh, or a group — or `null` once it isn't there. */
  #nodeObject(sel) {
    if (!sel || !this.#modelGroup) return null;
    let node = this.#modelGroup.children.find((r) => r.userData.index === sel.index);
    for (const position of sel.path ?? []) node = node?.children[position];
    if (!node) return null;
    return (sel.key != null ? node.userData.key === sel.key : node.userData.meshUrl === sel.meshUrl) ? node : null;
  }

  /** Whether `sel` is a group the user made (so it can be ungrouped) — not a leaf, and not an imported multi-part model. */
  #isUserGroup(sel) {
    const model = (this.models ?? []).find((m) => m.index === sel?.index);
    return !!model && nodeAt(model, sel.path ?? [])?.origin === 'USER';
  }

  /**
   * Whether the lock toggle shows: only a user group at the top level — Arrange only ever looks at
   * the lock of a top-level group, so a nested one's would do nothing.
   */
  #isLockable(sel) {
    return !sel?.path?.length && this.#isUserGroup(sel);
  }

  /** Whether a node inside a group (rather than a top-level leaf or a whole group) is selected. */
  #isPart() {
    return !!this._selected?.path?.length;
  }

  /**
   * What the selection moves as one: the selected leaf, or the top-level group a selected node
   * belongs to. Every drag, handle and placement readout works on this, never on a nested node —
   * nodes never move relative to one another.
   */
  #selectedObject() {
    const sel = this._selected;
    if (!sel || !this.#nodeObject(sel)) return null;
    return this.#modelGroup.children.find((r) => r.userData.index === sel.index) ?? null;
  }

  /** The top-level objects the whole selection covers: each pick, or the one selection's. */
  #selectionRoots() {
    if (this._picked.length) return this._picked.map((p) => this.#nodeObject(p)).filter(Boolean);
    const root = this.#selectedObject();
    return root ? [root] : [];
  }

  /** The meshes the selection highlights: those of every pick, or of the one selected node. */
  #selectedMeshes() {
    const nodes = this._picked.length ? this._picked.map((p) => this.#nodeObject(p)) : [this.#nodeObject(this._selected)];
    return nodes.flatMap((node) => (node ? this.#meshesUnder(node) : []));
  }

  /** Whether the grab handles apply: a leaf or a whole group is selected (a nested node has none), and the multi-select key is up. */
  #handlesShown() {
    return !!this._selected && !this.#isPart() && !this._modifier && !!this.#selectedObject();
  }

  /** Selects `next` — one thing on its own, two or more as picks (never both). */
  #setPicks(next) {
    if (next.length >= 2) {
      this._picked = next;
      this._selected = null;
    } else {
      this._picked = [];
      this._selected = next[0] ?? null;
    }
  }

  /** Drops picks that have left `.models`, and selects the group `model-group` asked for once it is there. */
  #reconcilePicks() {
    if (this._picked.length) {
      const kept = this._picked.filter((p) => this.#modelFor(p));
      if (kept.length !== this._picked.length) this.#setPicks(kept);
    }
    if (this.#pendingSelect !== null && this.#selectPending()) return;
    const pending = this.#pendingGroup;
    const group = pending && (this.models ?? []).find((m) => m.index === pending.index && m.parts && m.name === pending.name);
    if (!group) return;
    this.#pendingGroup = null;
    this._picked = [];
    this._selected = groupSelection(group);
  }

  /**
   * Selects the top-level model or group at `index` — now if `.models` already has it, else as soon
   * as it arrives (a paste answers before or after its push).
   *
   * @param {number} index
   */
  selectModel(index) {
    this.#pendingSelect = index;
    this.#selectPending();
  }

  /** @returns {boolean} whether the pending selection was made */
  #selectPending() {
    const selection = nodeSelection(this.models, this.#pendingSelect, []);
    if (!selection) return false;
    this.#pendingSelect = null;
    this._picked = [];
    this._selected = selection;
    return true;
  }

  /**
   * Tells the host what the selection can take: the top-level model or group Copy would take
   * (`copyIndex`; `null`: none, several, or a node inside a group), and whether Delete, Group and
   * Ungroup apply.
   */
  #announceSelection() {
    const selected = this._selected;
    const detail = {
      copyIndex: selected && !selected.path?.length ? selected.index : null,
      canDelete: !!selected,
      canGroup: this._picked.length >= 2,
      canUngroup: !!selected && this.#isUserGroup(selected),
    };
    const key = JSON.stringify(detail);
    if (key === this.#announced) return;
    this.#announced = key;
    this.dispatchEvent(new CustomEvent('selection-change', { detail, bubbles: true, composed: true }));
  }

  /** Asks the host to delete the selection, as the toolbar's trash button does. */
  deleteSelected() {
    if (this._selected && !this.busy) this.#emitForSelection('model-delete');
  }

  /** Asks the host to ungroup the selected user group. */
  ungroupSelected() {
    if (this._selected && !this.busy && this.#isUserGroup(this._selected)) this.#emitForSelection('model-ungroup');
  }

  /** Groups the picked models under the name in the group toolbar. */
  groupPicked() {
    this.shadowRoot.querySelector('group-toolbar')?.create();
  }

  /** Builds the composer + outline pass on first use. */
  #ensurePost() {
    if (this.#post || !this.#addons || !this.#renderer) return this.#post;
    const { EffectComposer, RenderPass, OutlinePass, OutputPass } = this.#addons;
    const THREE = this.#THREE;
    const composer = new EffectComposer(this.#renderer);
    const renderPass = new RenderPass(this.#scene, this.#camera);
    renderPass.clearAlpha = 0; // keep the canvas transparent so the stage gradient shows through
    const outline = new OutlinePass(new THREE.Vector2(this.clientWidth || 1, this.clientHeight || 1), this.#scene, this.#camera);
    outline.edgeStrength = 6;
    outline.edgeThickness = 2.5;
    outline.edgeGlow = 0;
    outline.pulsePeriod = 0; // static, so rendering stays on demand
    // OutlinePass blends additively by default, which makes a dark outline (--text in the light theme) vanish.
    outline.overlayMaterial.blending = THREE.NormalBlending;
    const output = new OutputPass();
    composer.addPass(renderPass);
    composer.addPass(outline);
    composer.addPass(output);
    composer.setSize(this.clientWidth || 1, this.clientHeight || 1);
    this.#post = { composer, outline, passes: [renderPass, outline, output] };
    return this.#post;
  }

  /** Points the outline at the selected mesh (or nothing) and re-renders. */
  #applySelection() {
    const selected = this.#selectedMeshes();
    // Dim everything else while a model is selected, so the selection reads at a glance.
    for (const other of this.#meshes())
      other.material = selected.length && !selected.includes(other) ? this.#dimMaterial : this.#materialFor(other.userData.extruder);
    if (selected.length) {
      const post = this.#ensurePost();
      if (post) {
        post.outline.selectedObjects = selected;
        this.#applyColours();
        return;
      }
    }
    if (this.#post) this.#post.outline.selectedObjects = [];
    this.#render();
  }

  #onPointerDown(e) {
    this._modifier = isMultiSelectKey(e, this.#mac); // a press knows better than the last key event
    if (this.#handleDrag) return;
    this.#pointerDown = e.button === 0 ? { x: e.clientX, y: e.clientY } : null;
  }

  #onPointerUp(e) {
    if (this.#handleDrag) return;
    const down = this.#pointerDown;
    this.#pointerDown = null;
    if (!down || Math.hypot(e.clientX - down.x, e.clientY - down.y) >= 4) return; // a drag orbits, it doesn't pick
    this.#pick(e);
  }

  /**
   * Selects the model under the pointer, or clears the selection on a miss. With the multi-select
   * key down it adds or removes that model's top-level model instead, and a miss changes nothing.
   */
  #pick(e) {
    if (!this.#THREE || !this.#camera || !this.#modelGroup) return;
    const hit = this.#modelHit(this.#pointerRay(e).raycaster);
    if (isMultiSelectKey(e, this.#mac)) {
      this.#togglePick(hit);
      return;
    }
    this.#pendingGroup = null;
    this._picked = [];
    this._selected = hit ? this.#clickTarget(hit) : null;
  }

  /** The selection a plain click on `hit` (a leaf's mesh) makes: the whole top-level model first, then one level deeper per click — see {@link drillPath}. */
  #clickTarget(hit) {
    const { index, path } = hit.object.userData;
    const here = this._selected?.index === index ? (this._selected.path ?? []) : null;
    return nodeSelection(this.models, index, drillPath(here, path));
  }

  /** Adds the top-level model `hit` struck to the picks, or takes it out if it is already there. */
  #togglePick(hit) {
    if (!hit) return;
    const item = nodeSelection(this.models, hit.object.userData.index, []);
    if (!item) return;
    this.#pendingGroup = null;
    const current = this._picked.length ? this._picked
      : (this._selected ? [nodeSelection(this.models, this._selected.index, [])] : []);
    this.#setPicks(current.some((c) => sameSelection(c, item)) ? current.filter((c) => !sameSelection(c, item)) : [...current, item]);
  }

  /** Whether the current selection is the group at `index` or a node inside it. */
  #inGroup(index) {
    const sel = this._selected;
    return !!sel && sel.index === index && (sel.key != null || !!sel.path?.length);
  }

  /** The `_selected` value for the whole top-level model that `hit` (a leaf's mesh) belongs to. */
  #topSelectionOf(hit) {
    return nodeSelection(this.models, hit.object.userData.index, []);
  }

  /** The nearest model-mesh intersection of `raycaster`, or `undefined`. */
  #modelHit(raycaster) {
    return raycaster.intersectObjects(this.#modelGroup.children, true)[0];
  }

  /** The `_selected` value naming the leaf `hit` struck (`null` for a miss). */
  #selectionOf(hit) {
    if (!hit) return null;
    const { index, path } = hit.object.userData;
    return nodeSelection(this.models, index, path);
  }

  /** Whether the drag in progress is moving the model `_selected` names. */
  #dragsSelection() {
    const drag = this.#handleDrag;
    return !!drag && sameSelection(drag.model, this._selected);
  }

  #onKeyDown(e) {
    if (this.#handleDrag) {
      if (e.key === 'Escape') this.#endHandleDrag(true); // reverts the drag; doesn't also deselect
      return;
    }
    if (e.key === 'Escape') {
      this.#pendingGroup = null;
      if (this._picked.length) this.#setPicks([]);
      else if (this.#isPart()) this._selected = nodeSelection(this.models, this._selected.index, this._selected.path.slice(0, -1)); // up one level
      else if (this._selected) this._selected = null;
      return;
    }
    if (this._picked.length) return; // delete and the arrows are for one selection
    if (e.key === 'Delete' || e.key === 'Backspace') {
      if (!this._selected || this.busy) return;
      e.preventDefault();
      this.dispatchEvent(new CustomEvent('model-delete', {
        detail: { index: this._selected.index, path: this._selected.path ?? [] }, bubbles: true, composed: true,
      }));
      return;
    }
    if (e.key !== 'ArrowRight' && e.key !== 'ArrowLeft') return;
    const all = this.#isPart()
      ? childSelectables(this.models, this._selected.index, this._selected.path.slice(0, -1))
      : selectables(this.models);
    if (!all.length) return;
    e.preventDefault();
    const at = this._selected ? all.findIndex((s) => sameSelection(s, this._selected)) : -1;
    const step = e.key === 'ArrowRight' ? 1 : -1;
    this._selected = all[at === -1 ? (step > 0 ? 0 : all.length - 1) : (at + step + all.length) % all.length];
  }

  /** A raycaster through the pointer, plus the canvas rect and pointer position in px. */
  #pointerRay(e) {
    const THREE = this.#THREE;
    const rect = this.renderRoot.querySelector('canvas').getBoundingClientRect();
    const point = { x: e.clientX - rect.left, y: e.clientY - rect.top };
    const ndc = new THREE.Vector2((point.x / rect.width) * 2 - 1, -(point.y / rect.height) * 2 + 1);
    const raycaster = new THREE.Raycaster();
    raycaster.setFromCamera(ndc, this.#camera);
    return { raycaster, rect, point };
  }

  #setHover(id) {
    if (id === this.#hover) return;
    this.#hover = id;
    this.#syncCursor();
    this.#render();
  }

  /** `grabbing` mid-drag, `grab` over a handle, `move` over a model's body (press-drag slides it). */
  #syncCursor(overModel = false) {
    const canvas = this.renderRoot.querySelector('canvas');
    if (canvas) canvas.style.cursor = this.#handleDrag ? 'grabbing' : this.#hover ? 'grab' : overModel ? 'move' : '';
  }

  #handleHover(e) {
    if (this.#handleDrag || e.buttons || !this.#handles || !this.#modelGroup) return;
    if (this.busy) {
      this.#setHover(null);
      return;
    }
    const { raycaster } = this.#pointerRay(e);
    const modelHit = this.#modelHit(raycaster);
    this.#setHover(this.#handlesShown() ? this.#handles.pick(raycaster, modelHit?.distance) : null);
    this.#syncCursor(!!modelHit && !this._modifier);
  }

  /**
   * Capture-phase on the canvas, so a press on a handle — or on a model's body, which slides it
   * across the bed — starts a drag before OrbitControls sees it. A handle wins over the body.
   */
  #handleDown(e) {
    if (e.button !== 0 || this.busy || !this.#handles || this.#handleDrag || !this.#modelGroup) return;
    if (isMultiSelectKey(e, this.#mac)) return; // Command/Control-click picks; it never grabs a handle or drags a model
    const { raycaster, rect, point } = this.#pointerRay(e);
    const modelHit = this.#modelHit(raycaster);
    const id = (this.#handlesShown() && this.#handles.pick(raycaster, modelHit?.distance)) || null;
    const bodyHit = id ? null : modelHit;
    if (!id && !bodyHit) return;
    const THREE = this.#THREE;
    // Pressing a node of the selected group (or the group itself) grabs the whole top-level model, but
    // the selection waits: a release without movement selects what a click would (see #clickTarget and
    // #endHandleDrag), and only a move takes the group (see #dragMove). A node of any other group
    // takes the group at once.
    let clickSelect = null;
    let dragGroup = null;
    if (bodyHit) {
      this._picked = [];
      const hitSelection = this.#selectionOf(bodyHit);
      if (hitSelection.path?.length) {
        dragGroup = this.#topSelectionOf(bodyHit);
        if (this.#inGroup(hitSelection.index)) clickSelect = this.#clickTarget(bodyHit);
        else this._selected = dragGroup;
      } else {
        this._selected = hitSelection;
      }
    }
    const mesh = this.#selectedObject();
    if (!mesh) return;
    const [kind, axis] = id ? id.split(':') : ['move', 'xy'];
    const base = placementOf(THREE, mesh);
    const drag = {
      id: id ?? 'move:xy', kind, axis, model: { ...this._selected }, base, start: point, step: null, centre: null, faces: false,
      pose: { position: mesh.position.clone(), rotation: mesh.rotation.clone() }, // exact, for Escape
      click: clickSelect && { x: e.clientX, y: e.clientY, select: clickSelect },
      group: dragGroup,
    };
    if (bodyHit)
    {
      // The plane through the grabbed point, so the point stays under the cursor.
      drag.plane = bodyHit.point.z;
      drag.start = groundPoint(THREE, raycaster, drag.plane);
    }
    else if (kind === 'move')
    {
      drag.step = this.#handles.arrowStep(this.#camera, rect.width, rect.height);
    }
    else
    {
      const centre = worldBounds(THREE, mesh).box.getCenter(new THREE.Vector3());
      const ndc = centre.clone().project(this.#camera);
      drag.centre = { x: ((ndc.x + 1) / 2) * rect.width, y: ((1 - ndc.y) / 2) * rect.height };
      const ringAxis = new THREE.Vector3(...ringAxes(base.turn, base.lean, base.twist)[axis]);
      drag.faces = ringAxis.dot(this.#camera.position.clone().sub(centre)) > 0;
    }
    this.#handleDrag = drag;
    this._live = base;
    this._dragging = { kind, axis };
    this.#pointerDown = null;
    this.#controls.enabled = false;
    e.target.setPointerCapture?.(e.pointerId);
    e.target.focus();
    e.preventDefault();
    window.addEventListener('pointermove', this.#onDragMove);
    window.addEventListener('pointerup', this.#onDragUp);
    window.addEventListener('pointercancel', this.#onDragCancel);
    this.#setHover(drag.id);
    this.#render();
  }

  #dragMove(e) {
    const drag = this.#handleDrag;
    const mesh = this.#selectedObject();
    if (!drag || !mesh) return;
    if (drag.click) {
      if (Math.hypot(e.clientX - drag.click.x, e.clientY - drag.click.y) < 4) return; // still a click
      drag.click = null;
      // The press moved: it is a drag of the whole group, which is selected now. The drag's model
      // changes with the selection so #dragsSelection() lets this update through.
      drag.model = { ...drag.group };
      this._selected = drag.group;
    }
    const { raycaster, point: now } = this.#pointerRay(e);
    const p = { ...drag.base };
    if (drag.axis === 'xy')
    {
      const here = groundPoint(this.#THREE, raycaster, drag.plane);
      if (!here || !drag.start) return; // the ray runs along the plane: nothing sensible to follow
      p.x = roundTenth(drag.base.x + here.x - drag.start.x);
      p.y = roundTenth(drag.base.y + here.y - drag.start.y);
    }
    else if (drag.kind === 'move')
    {
      p.z = clampZ(drag.base.z + translateAlongAxis(drag.start, now, drag.step));
    }
    else
    {
      const field = RING_ANGLE[drag.axis];
      p[field] = wrapDegrees(drag.base[field] + ringSweepDegrees(drag.centre, drag.start, now, drag.faces));
    }
    this._live = applyFittedPlacement(this.#THREE, mesh, p, this.printer?.buildVolume);
    this.#render();
  }

  /**
   * Ends the drag: `cancel` reverts the preview, otherwise a changed placement is emitted. A press
   * on a part of the already-selected group released within 4px (`up` is the release event) was a
   * click, not a drag: nothing moves and the click's selection is made — that part, or the group
   * when the part was already selected.
   */
  #endHandleDrag(cancel, up) {
    const drag = this.#handleDrag;
    if (!drag) return;
    this.#handleDrag = null;
    window.removeEventListener('pointermove', this.#onDragMove);
    window.removeEventListener('pointerup', this.#onDragUp);
    window.removeEventListener('pointercancel', this.#onDragCancel);
    if (this.#controls) this.#controls.enabled = true;
    const canvas = this.renderRoot?.querySelector('canvas');
    if (canvas) canvas.style.cursor = '';
    const placed = this._live;
    this._live = null;
    this._dragging = null;
    this.#hover = null;
    const mesh = this.#selectedObject();
    const clicked = !cancel && !!drag.click && !!up && Math.hypot(up.clientX - drag.click.x, up.clientY - drag.click.y) < 4;
    if (mesh && (cancel || clicked || !placed))
    {
      mesh.position.copy(drag.pose.position);
      mesh.rotation.copy(drag.pose.rotation);
      mesh.userData.boundsKey = null;
      mesh.updateWorldMatrix(true, false);
    }
    this.#render();
    if (clicked) {
      this._selected = drag.click.select;
      return;
    }
    if (cancel || !placed || !this._selected) return;
    if (Object.keys(placed).every((k) => placed[k] === drag.base[k])) return;
    this.dispatchEvent(new CustomEvent('model-placement-change', {
      detail: { index: this._selected.index, ...placed }, bubbles: true, composed: true,
    }));
  }

  /** Draws the grab handles over the selected model (own pass, cleared depth — tested against the models only, so rings wrap them but clear the bed). */
  #renderHandles() {
    const mesh = this.#selectedObject();
    const width = this.clientWidth;
    const height = this.clientHeight;
    if (!this.#handles || !mesh || this.#isPart() || this._modifier || !width || !height) {
      this.#handles?.hide();
      return;
    }
    this.#handles.layout({
      camera: this.#camera, width, height, mesh, hover: this.#hover, active: this.#handleDrag?.id ?? null,
      occluders: this.#meshes(),
    });
    this.#renderer.autoClear = false;
    this.#renderer.clearDepth();
    this.#renderer.render(this.#handles.scene, this.#camera);
    this.#renderer.autoClear = true;
  }

  /** The selected model's current placement (bottom-centre + angles), or `null`. */
  #currentPlacement() {
    const mesh = this.#selectedObject();
    return mesh && this.#THREE ? placementOf(this.#THREE, mesh) : null;
  }

  /** What the toolbar floats over: every pick, or the one selected node — nothing while the multi-select key is down. */
  #toolbarObjects() {
    if (this._picked.length) return this.#selectionRoots();
    if (!this._selected || this._modifier) return [];
    const node = this.#nodeObject(this._selected);
    return node ? [node] : [];
  }

  /** Moves the toolbar wrapper over the selection's top-centre, clamped inside the host. */
  #positionToolbar() {
    const anchor = this.renderRoot?.querySelector('.anchor');
    if (!anchor) return;
    const objects = this.#toolbarObjects();
    const width = this.clientWidth;
    const height = this.clientHeight;
    if (!objects.length || !this.#camera || !width || !height) {
      anchor.style.visibility = 'hidden';
      return;
    }
    const THREE = this.#THREE;
    const box = new THREE.Box3();
    for (const object of objects) {
      object.updateWorldMatrix(true, false);
      box.union(new THREE.Box3().setFromObject(object));
    }
    const top = new THREE.Vector3((box.min.x + box.max.x) / 2, (box.min.y + box.max.y) / 2, box.max.z).project(this.#camera);
    if (top.z > 1) { // behind the camera
      anchor.style.visibility = 'hidden';
      return;
    }
    const margin = 8; // keep-clear distance from the host's edges
    const gap = 32; // clearance between the toolbar's caret and the top of the model
    const w = anchor.offsetWidth;
    const h = anchor.offsetHeight;
    const x = Math.min(Math.max(((top.x + 1) / 2) * width, w / 2 + margin), Math.max(width - w / 2 - margin, w / 2 + margin));
    const y = Math.max(((1 - top.y) / 2) * height - gap, h + margin);
    anchor.style.transform = `translate(${Math.round(x - w / 2)}px, ${Math.round(y - h)}px)`;
    anchor.style.visibility = 'visible';
  }

  #resize() {
    if (!this.#renderer || !this.#camera) return;
    const { clientWidth: w, clientHeight: h } = this;
    if (w === 0 || h === 0) return;
    this.#renderer.setSize(w, h, false);
    this.#post?.composer.setSize(w, h);
    this.#camera.aspect = w / h;
    this.#camera.updateProjectionMatrix();
    this.#render();
  }

  #render() {
    if (!this.#renderer || !this.#scene || !this.#camera) return;
    if (this.#post?.outline.selectedObjects.length) this.#post.composer.render();
    else this.#renderer.render(this.#scene, this.#camera);
    this.#renderHandles();
    this.#positionToolbar();
  }

  #clearContent() {
    if (!this.#content) return;
    this.#scene?.remove(this.#content);
    disposeObject(this.#content);
    this.#content = null;
    this.#tinted = [];
    this.#render();
  }

  #teardown() {
    this.#endHandleDrag(true);
    const canvas = this.renderRoot?.querySelector('canvas');
    canvas?.removeEventListener('pointerdown', this.#onHandleDown, { capture: true });
    canvas?.removeEventListener('pointermove', this.#onHandleHover);
    canvas?.removeEventListener('pointerleave', this.#onHandleLeave);
    this.#handles?.dispose();
    this.#handles = null;
    this.#hover = null;
    this.#abortController?.abort();
    this.#abortController = null;
    this.#resizeObserver?.disconnect();
    this.#resizeObserver = null;
    this.#clearContent();
    this.#modelGeneration++;
    this.#modelGroup?.clear();
    this.#modelGroup = null;
    this.#modelMaterial?.dispose();
    this.#modelMaterial = null;
    for (const m of this.#reelMaterials.values()) m.dispose();
    this.#reelMaterials.clear();
    this.#dimMaterial?.dispose();
    this.#dimMaterial = null;
    this.#outside = null;
    for (const pending of this.#geometries.values()) pending.then((g) => g.dispose(), () => {});
    this.#geometries.clear();
    this.#controls?.dispose();
    this.#controls = null;
    if (this.#post) {
      for (const pass of this.#post.passes) pass.dispose?.();
      this.#post.composer.dispose();
      this.#post = null;
    }
    this.#addons = null;
    this.#renderer?.dispose();
    this.#renderer = null;
    this.#scene = null;
    this.#camera = null;
    this.#builtKey = null; // a reconnect rebuilds
  }

  /** Re-emits a toolbar event for the selected model, with its `index`. */
  #forward(e, name) {
    e.stopPropagation();
    if (this._selected) this.#emitForSelection(name, e.detail);
  }

  #emitForSelection(name, extra) {
    this.dispatchEvent(new CustomEvent(name, {
      detail: { index: this._selected.index, path: this._selected.path ?? [], ...extra }, bubbles: true, composed: true,
    }));
  }

  /** Re-emits the group toolbar's `create-group` as `model-group`, remembering to select the group that comes of it. */
  #onCreateGroup(e) {
    e.stopPropagation();
    if (this._picked.length < 2 || this.busy) return;
    const indices = this._picked.map((p) => p.index).sort((a, b) => a - b);
    this.#pendingGroup = { index: indices[0], name: e.detail.name.trim() };
    this.dispatchEvent(new CustomEvent('model-group', { detail: { indices, name: e.detail.name }, bubbles: true, composed: true }));
  }

  /** Forwards a typed/stepped placement, moved inside the print volume the way a gizmo drag is. */
  #forwardPlacement(e) {
    e.stopPropagation();
    const mesh = this.#selectedObject();
    if (!this._selected || !mesh) return;
    const scratch = mesh.clone(); // shares the geometry; posing it leaves the real mesh alone
    scratch.userData = {};
    const placement = applyFittedPlacement(this.#THREE, scratch, e.detail, this.printer?.buildVolume);
    const current = this.#currentPlacement();
    if (current && Object.keys(placement).every((k) => placement[k] === current[k])) return; // clamped back to where it is
    this.dispatchEvent(new CustomEvent('model-placement-change', {
      detail: { index: this._selected.index, ...placement }, bubbles: true, composed: true,
    }));
  }

  #renderPanel() {
    if (!this._selected || this.#isPart() || this._modifier || !this.#modelFor(this._selected)) return '';
    const placement = this._live ?? this.#currentPlacement();
    if (!placement) return '';
    return html`<transform-panel class="details" .placement=${placement} .dragging=${this._dragging}
      .busy=${this.busy} @placement-change=${(e) => this.#forwardPlacement(e)}></transform-panel>`;
  }

  #renderCentre() {
    const onModel = this._focus === 'model';
    const hasModels = (this.models?.length ?? 0) > 0;
    return html`<icon-button class="centre" variant="viewport" icon="fullscreen" ?active=${onModel}
      ?disabled=${!onModel && !hasModels}
      label=${onModel ? 'Centre on build volume' : (hasModels ? 'Centre on model' : 'Centre on model (no models on the bed)')}
      @click=${() => this.#toggleFocus()}></icon-button>`;
  }

  render() {
    return html`
      <canvas ?hidden=${this._state !== 'ready'} role="img" tabindex="0"
        aria-label="3D view of the print bed. Arrow keys switch the selected model; Delete removes it; Escape clears the selection. Hold Command or Control and click to select several models."
        @pointerdown=${this.#onPointerDown} @pointerup=${this.#onPointerUp} @keydown=${this.#onKeyDown}></canvas>
      ${this.#renderPanel()}
      ${this._state === 'ready' ? this.#renderCentre() : ''}
      <div class="anchor">
        ${this._picked.length >= 2 ? html`
          <group-toolbar .defaultName=${nextGroupName(this.models)} .count=${this._picked.length}
            .busy=${this.busy} .error=${this.error}
            @create-group=${(e) => this.#onCreateGroup(e)}></group-toolbar>`
          : this._selected && !this._modifier && this.#modelFor(this._selected) ? html`
          <model-toolbar .model=${this.#modelFor(this._selected)} .printer=${this.printer} .scalable=${!this.#isPart()}
            .ungroupable=${this.#isUserGroup(this._selected)} .lockable=${this.#isLockable(this._selected)}
            .busy=${this.busy} .error=${this.error}
            @extruder-change=${(e) => this.#forward(e, 'model-extruder-change')}
            @scale-change=${(e) => this.#forward(e, 'model-scale-change')}
            @ungroup=${(e) => this.#forward(e, 'model-ungroup')}
            @lock-change=${(e) => this.#forward(e, 'model-lock-change')}
            @delete=${(e) => this.#forward(e, 'model-delete')}></model-toolbar>` : ''}
      </div>
      ${this._state === 'empty' ? html`<div class="note">No printer selected</div>` : ''}
      ${this._state === 'error' ? html`<div class="note">${this._errorMessage}</div>` : ''}
    `;
  }
}

customElements.define('bed-viewport', BedViewport);
