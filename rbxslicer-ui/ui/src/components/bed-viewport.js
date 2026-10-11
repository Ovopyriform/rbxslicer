import { LitElement, html, css } from 'lit';
import { bedVariant, modelPlacement, printVolumeBox } from './bed-scene.js';
import './model-toolbar.js';

/** @typedef {import('../bridge/bridge-contract.js').PrinterSummary} PrinterSummary */
/** @typedef {import('../bridge/bridge-contract.js').ProjectModel} ProjectModel */

/**
 * `<bed-viewport .printer=…>` — the Prepare screen's 3D stage: the active printer's bed (legacy
 * OBJ geometry, `ui/public/bed_models/`, see `BED_MODELS.md`) with its print volume drawn as a
 * dashed box outline. Which assets and what box come from the pure helpers in `bed-scene.js`.
 *
 * Same stack and rules as `model-preview.js`: `three` and its addons are dynamic-imported
 * (Rule L-8), world-up is `Z` to match `rbxslicer-parent/COORDINATES.md`, the renderer clears to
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
 * **Selection.** A click (pointer down/up within 4px, so an orbit drag never counts) on a model
 * selects it (the others dim to `--text-3`, the outline is `--text`); a click on empty bed, or Escape, clears it; ArrowLeft/ArrowRight on the focused
 * canvas cycle through the models (Rule A-4). The selected model is drawn with three's
 * `OutlinePass`. The `EffectComposer` is only used while something is selected — with no
 * selection the scene renders straight to the transparent canvas exactly as before, so the stage
 * gradient behind it can't be affected. Selection is identified by `index` + `meshUrl` and clears
 * itself when that pair leaves `.models`.
 *
 * A `<model-toolbar>` floats above the selected model: after every render the top-centre of its
 * world bounding box is projected to the screen and the toolbar's wrapper moved there (an
 * imperative write to that inner element, not Lit state — it runs every orbit frame). Its events
 * are re-emitted here with the model's `index` as bubbling, composed `model-extruder-change`
 * `{index, extruder}` and `model-scale-change` `{index, scale}`; the viewport still makes no
 * bridge call (Rule L-7) — the host passes `.busy`/`.error` for the write in flight.
 */
class BedViewport extends LitElement {
  static properties = {
    /** @type {?PrinterSummary} the active printer */
    printer: { type: Object },
    /** @type {ProjectModel[]} the active project's models */
    models: { type: Array },
    /** A model write is in flight — passed to the toolbar. */
    busy: { type: Boolean },
    /** @type {string} message from the last failed model write — passed to the toolbar */
    error: { type: String },
    /** @type {?{index: number, meshUrl: string}} the selected model */
    _selected: { state: true },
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

  /** Token each tone is coloured from. */
  static #TONE_TOKEN = { frame: '--model-edge', sheet: '--model-base', clips: '--model-light' };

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
  /** `meshUrl` → Promise<BufferGeometry>; cleared (and disposed) on teardown. */
  #geometries = new Map();
  #modelGeneration = 0;
  /** Post-processing, built the first time something is selected: see the class Javadoc. */
  #post = null; // { composer, outline, passes }
  #addons = null; // { EffectComposer, RenderPass, OutlinePass, OutputPass }
  #pointerDown = null;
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
    this.busy = false;
    this.error = '';
    this._selected = null;
    this._state = 'empty';
    this._errorMessage = '';
  }

  connectedCallback() {
    super.connectedCallback();
    this.#themeObserver.observe(document.body, { attributes: true, attributeFilter: ['class'] });
    this.#scheme.addEventListener('change', this.#onScheme);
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
    this.#teardown();
  }

  /** Sets the loading/empty state in the same update as the printer change that caused it (a
   *  follow-up set from `updated()` makes Lit warn about a change-in-update); `updated()` below
   *  then kicks off the actual load. */
  willUpdate(changed) {
    if (changed.has('models') && this._selected && !this.#modelFor(this._selected)) this._selected = null;
    if (!changed.has('printer')) return;
    const key = this.#keyFor(this.printer);
    this.#loadPending = key !== this.#builtKey;
    if (!this.#loadPending) return;
    this.#builtKey = key;
    this._state = key ? 'loading' : 'empty';
  }

  updated(changed) {
    if (changed.has('models')) this.#syncModels();
    const signature = this.#reelSigFor(this.printer);
    const reelsChanged = signature !== this.#reelSignature;
    this.#reelSignature = signature;
    if (changed.has('_selected') || (reelsChanged && changed.has('printer'))) this.#applySelection();
    // The toolbar sizes itself asynchronously; place it once it has (and after any content change).
    this.renderRoot.querySelector('model-toolbar')?.updateComplete.then(() => this.#positionToolbar());
    if (!this.#loadPending) return;
    this.#loadPending = false;
    this.#load();
  }

  /** Identity of everything the scene is built from — bed variant plus volume size. */
  #keyFor(printer) {
    const variant = bedVariant(printer);
    const v = printer?.printVolume;
    if (!variant) return null;
    return `${variant.key}|${v ? `${v.x}x${v.y}x${v.z}` : 'none'}`;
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
    const volume = this.printer.printVolume;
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
      const objLoader = new OBJLoader();
      const [objects, graphic] = await Promise.all([
        Promise.all(variant.parts.map((p) => objLoader.loadAsync(p.url))),
        new THREE.TextureLoader().loadAsync(variant.graphicUrl),
      ]);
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

    // Z-up, matching rbxslicer's frame — must precede camera/controls construction.
    THREE.Object3D.DEFAULT_UP.set(0, 0, 1);

    const renderer = new THREE.WebGLRenderer({ canvas, antialias: true, alpha: true });
    renderer.setClearColor(0x000000, 0);
    renderer.setPixelRatio(Math.min(window.devicePixelRatio || 1, 2));

    const scene = new THREE.Scene();
    scene.add(new THREE.HemisphereLight(0xffffff, 0x888780, 1.15));
    const key = new THREE.DirectionalLight(0xffffff, 0.9);
    key.position.set(-1, -1.2, 1.6);
    scene.add(key);

    this.#modelMaterial = new THREE.MeshLambertMaterial({ flatShading: true });
    this.#dimMaterial = new THREE.MeshLambertMaterial({ flatShading: true });
    this.#modelGroup = new THREE.Group();
    scene.add(this.#modelGroup);

    const camera = new THREE.PerspectiveCamera(35, 1, 1, 5000);

    const controls = new OrbitControls(camera, renderer.domElement);
    controls.enableDamping = false; // no inertia — keeps the render-on-demand loop idle
    controls.enablePan = false;
    controls.maxPolarAngle = Math.PI / 2 - 0.02; // never under the bed
    controls.addEventListener('change', () => this.#render());

    this.#renderer = renderer;
    this.#scene = scene;
    this.#camera = camera;
    this.#controls = controls;

    this.#resizeObserver = new ResizeObserver(() => this.#resize());
    this.#resizeObserver.observe(this);
  }

  #buildContent(THREE, variant, objects, graphic, volume) {
    this.#clearContent();
    const group = new THREE.Group();
    this.#tinted = [];

    objects.forEach((object, i) => {
      const { tone } = variant.parts[i];
      const material = new THREE.MeshLambertMaterial({
        side: THREE.DoubleSide,
        // The sheet shares z = 0 with the decal and the frame's rim — push it back so they win.
        polygonOffset: tone === 'sheet',
        polygonOffsetFactor: 1,
        polygonOffsetUnits: 1,
      });
      this.#tinted.push({ material, token: BedViewport.#TONE_TOKEN[tone] });
      object.traverse((child) => {
        if (child.isMesh) child.material = material;
      });
      group.add(object);
    });

    // Logo decal: the legacy image is drawn at 0.1 mm per pixel from the bed origin.
    graphic.colorSpace = THREE.SRGBColorSpace;
    const w = graphic.image.width * 0.1;
    const h = graphic.image.height * 0.1;
    const decal = new THREE.Mesh(
      new THREE.PlaneGeometry(w, h),
      new THREE.MeshBasicMaterial({
        map: graphic,
        transparent: true,
        polygonOffset: true,
        polygonOffsetFactor: -1,
        polygonOffsetUnits: -1,
      }),
    );
    decal.position.set(w / 2, h / 2, 0.02);
    group.add(decal);

    const box = printVolumeBox(volume);
    if (box) {
      const geometry = new THREE.BufferGeometry();
      geometry.setAttribute('position', new THREE.BufferAttribute(box, 3));
      const material = new THREE.LineDashedMaterial({ dashSize: 4, gapSize: 3 });
      this.#tinted.push({ material, token: '--text-3' });
      const outline = new THREE.LineSegments(geometry, material);
      outline.computeLineDistances();
      group.add(outline);
    }

    this.#scene.add(group);
    this.#content = group;
    this.#frame(THREE, volume);
  }

  /** Aims the orbit at the volume's floor centre and backs off to fit its bounding sphere. */
  #frame(THREE, volume) {
    const x = volume?.x ?? 210;
    const y = volume?.y ?? 150;
    const z = volume?.z ?? 100;
    const target = new THREE.Vector3(x / 2, y / 2, z / 3);
    const radius = Math.hypot(x, y, z) / 2;
    const fit = (radius / Math.sin(THREE.MathUtils.degToRad(this.#camera.fov / 2))) * 1.2;
    // Front-left, above — the front of the bed is y = 0.
    this.#camera.position.copy(
      new THREE.Vector3(-0.5, -1.1, 0.8).normalize().multiplyScalar(fit).add(target),
    );
    this.#camera.far = fit * 4;
    this.#camera.updateProjectionMatrix();
    this.#controls.target.copy(target);
    this.#controls.minDistance = fit * 0.4;
    this.#controls.maxDistance = fit * 2;
    this.#controls.update();
  }

  /** Re-reads the design tokens into every tinted material (also runs on a theme flip). */
  #applyColours() {
    if (!this.#THREE || !this.#tinted.length) return;
    const style = getComputedStyle(this);
    for (const { material, token } of this.#tinted) {
      const value = style.getPropertyValue(token).trim();
      if (value) material.color.set(value);
    }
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

  /** Makes the model group match `.models`. Superseded syncs bail out after their fetches. */
  async #syncModels() {
    if (!this.#THREE || !this.#modelGroup) return; // the stage isn't up yet; #load syncs when it is
    const THREE = this.#THREE;
    const generation = ++this.#modelGeneration;
    const loaded = await Promise.all((this.models ?? []).map(async (model) => {
      try {
        return { model, geometry: await this.#geometryFor(model.meshUrl) };
      } catch (e) {
        console.error('bed-viewport: failed to load model mesh', model.name, e);
        return null;
      }
    }));
    if (generation !== this.#modelGeneration || !this.#modelGroup) return;

    this.#modelGroup.clear(); // geometry stays cached; the material is shared
    for (const entry of loaded) {
      if (!entry) continue;
      const placement = modelPlacement(entry.model.transform);
      const mesh = new THREE.Mesh(entry.geometry, this.#modelMaterial);
      mesh.userData = { index: entry.model.index, meshUrl: entry.model.meshUrl, extruder: entry.model.extruder ?? 0 };
      mesh.rotation.order = placement.order;
      mesh.position.set(...placement.position);
      mesh.rotation.set(...placement.rotation);
      mesh.scale.set(...placement.scale);
      this.#modelGroup.add(mesh);
    }
    this.#applySelection(); // the meshes were rebuilt — re-point the outline at the new one
    this.#applyColours();
  }

  /** Present reels' colours, in slot order — changes only when a reel is swapped or removed. */
  #reelSigFor(printer) {
    return (printer?.reels ?? []).map((r) => `${r.reel}:${r.present ? r.colourHex ?? '' : ''}`).join('|');
  }

  /** The material for a model on `extruder`: its reel's colour, else the `--info` fallback. */
  #materialFor(extruder) {
    const reel = this.printer?.reels?.find((r) => r.reel === extruder);
    if (!reel?.present || !reel.colourHex) return this.#modelMaterial;
    const colour = `#${reel.colourHex}`;
    let material = this.#reelMaterials.get(colour);
    if (!material) {
      material = new this.#THREE.MeshLambertMaterial({ flatShading: true, color: colour });
      this.#reelMaterials.set(colour, material);
    }
    return material;
  }

  /** The `.models` entry a selection refers to, or `undefined` once it's gone. */
  #modelFor(selected) {
    return (this.models ?? []).find((m) => m.index === selected.index && m.meshUrl === selected.meshUrl);
  }

  /** The scene mesh for the current selection, or `null`. */
  #selectedMesh() {
    const sel = this._selected;
    if (!sel || !this.#modelGroup) return null;
    return this.#modelGroup.children.find((m) => m.userData.index === sel.index && m.userData.meshUrl === sel.meshUrl) ?? null;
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
    const mesh = this.#selectedMesh();
    // Dim everything else while a model is selected, so the selection reads at a glance.
    for (const other of this.#modelGroup?.children ?? [])
      other.material = mesh && other !== mesh ? this.#dimMaterial : this.#materialFor(other.userData.extruder);
    if (mesh) {
      const post = this.#ensurePost();
      if (post) {
        post.outline.selectedObjects = [mesh];
        this.#applyColours();
        return;
      }
    }
    if (this.#post) this.#post.outline.selectedObjects = [];
    this.#render();
  }

  #onPointerDown(e) {
    this.#pointerDown = e.button === 0 ? { x: e.clientX, y: e.clientY } : null;
  }

  #onPointerUp(e) {
    const down = this.#pointerDown;
    this.#pointerDown = null;
    if (!down || Math.hypot(e.clientX - down.x, e.clientY - down.y) >= 4) return; // a drag orbits, it doesn't pick
    this.#pick(e);
  }

  /** Selects the model under the pointer, or clears the selection on a miss. */
  #pick(e) {
    if (!this.#THREE || !this.#camera || !this.#modelGroup) return;
    const THREE = this.#THREE;
    const rect = this.renderRoot.querySelector('canvas').getBoundingClientRect();
    const ndc = new THREE.Vector2(((e.clientX - rect.left) / rect.width) * 2 - 1, -((e.clientY - rect.top) / rect.height) * 2 + 1);
    const raycaster = new THREE.Raycaster();
    raycaster.setFromCamera(ndc, this.#camera);
    const hit = raycaster.intersectObjects(this.#modelGroup.children, false)[0];
    this._selected = hit ? { index: hit.object.userData.index, meshUrl: hit.object.userData.meshUrl } : null;
  }

  #onKeyDown(e) {
    if (e.key === 'Escape') {
      if (this._selected) this._selected = null;
      return;
    }
    if (e.key !== 'ArrowRight' && e.key !== 'ArrowLeft') return;
    const models = this.models ?? [];
    if (!models.length) return;
    e.preventDefault();
    const at = this._selected ? models.findIndex((m) => m.index === this._selected.index && m.meshUrl === this._selected.meshUrl) : -1;
    const step = e.key === 'ArrowRight' ? 1 : -1;
    const next = models[at === -1 ? (step > 0 ? 0 : models.length - 1) : (at + step + models.length) % models.length];
    this._selected = { index: next.index, meshUrl: next.meshUrl };
  }

  /** Moves the toolbar wrapper over the selected model's top-centre, clamped inside the host. */
  #positionToolbar() {
    const anchor = this.renderRoot?.querySelector('.anchor');
    if (!anchor) return;
    const mesh = this.#selectedMesh();
    const width = this.clientWidth;
    const height = this.clientHeight;
    if (!mesh || !this.#camera || !width || !height) {
      anchor.style.visibility = 'hidden';
      return;
    }
    const THREE = this.#THREE;
    mesh.updateWorldMatrix(true, false);
    const box = new THREE.Box3().setFromObject(mesh);
    const top = new THREE.Vector3((box.min.x + box.max.x) / 2, (box.min.y + box.max.y) / 2, box.max.z).project(this.#camera);
    if (top.z > 1) { // behind the camera
      anchor.style.visibility = 'hidden';
      return;
    }
    const margin = 8; // keep-clear distance from the host's edges
    const gap = 20; // clearance between the toolbar's caret and the top of the model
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
    this.#positionToolbar();
  }

  #clearContent() {
    if (!this.#content) return;
    this.#scene?.remove(this.#content);
    this.#content.traverse((o) => {
      o.geometry?.dispose();
      const materials = Array.isArray(o.material) ? o.material : [o.material];
      for (const m of materials) {
        m?.map?.dispose();
        m?.dispose();
      }
    });
    this.#content = null;
    this.#tinted = [];
    this.#render();
  }

  #teardown() {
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
    if (!this._selected) return;
    this.dispatchEvent(new CustomEvent(name, {
      detail: { index: this._selected.index, ...e.detail }, bubbles: true, composed: true,
    }));
  }

  render() {
    return html`
      <canvas ?hidden=${this._state !== 'ready'} role="img" tabindex="0"
        aria-label="3D view of the print bed. Arrow keys switch the selected model; Escape clears the selection."
        @pointerdown=${this.#onPointerDown} @pointerup=${this.#onPointerUp} @keydown=${this.#onKeyDown}></canvas>
      <div class="anchor">
        ${this._selected && this.#modelFor(this._selected) ? html`
          <model-toolbar .model=${this.#modelFor(this._selected)} .printer=${this.printer}
            .busy=${this.busy} .error=${this.error}
            @extruder-change=${(e) => this.#forward(e, 'model-extruder-change')}
            @scale-change=${(e) => this.#forward(e, 'model-scale-change')}></model-toolbar>` : ''}
      </div>
      ${this._state === 'empty' ? html`<div class="note">No printer selected</div>` : ''}
      ${this._state === 'error' ? html`<div class="note">${this._errorMessage}</div>` : ''}
    `;
  }
}

customElements.define('bed-viewport', BedViewport);
