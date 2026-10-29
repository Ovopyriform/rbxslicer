/**
 * The print bed as a three.js scene, shared by every viewport that shows one (`bed-viewport.js`'s
 * Prepare stage, `toolpath-viewport.js`'s Preview stage): the renderer/lights/camera/controls, the
 * bed meshes and logo decal for a printer's variant, the dashed print-volume outline, and the
 * framing and theme tinting that go with them.
 *
 * Every function takes the `THREE` module (and loaders) as a parameter rather than importing it —
 * three is loaded on demand by each viewer (Rule L-8), so this file stays free of a static
 * dependency on it. Asset selection stays in `bed-scene.js`; see `BED_MODELS.md` for the files.
 */
import { bedVariant, printVolumeBox } from './bed-scene.js';

/** The design token each bed part's tone is coloured from. */
const TONE_TOKEN = { frame: '--model-edge', sheet: '--model-base', clips: '--model-light' };

/**
 * Identity of everything a bed scene is built from — the bed variant plus the volume size — so a
 * viewer rebuilds only when it changes. `null` when the printer has no bed to draw.
 */
export function bedKey(printer) {
  const variant = bedVariant(printer);
  const v = printer?.buildVolume;
  if (!variant) return null;
  return `${variant.key}|${v ? `${v.x}x${v.y}x${v.z}` : 'none'}`;
}

/**
 * Loads the OBJ parts and logo texture of a bed variant (see `bed-scene.js#bedVariant`).
 *
 * @returns {Promise<{objects: object[], graphic: object}>} the loaded parts, in `variant.parts` order
 */
export async function loadBedAssets(THREE, OBJLoader, variant) {
  const objLoader = new OBJLoader();
  const [objects, graphic] = await Promise.all([
    Promise.all(variant.parts.map((p) => objLoader.loadAsync(p.url))),
    new THREE.TextureLoader().loadAsync(variant.graphicUrl),
  ]);
  return { objects, graphic };
}

/**
 * Renderer, scene (with the shared lighting), camera and orbit controls on `canvas`. Z-up, matching
 * rbxslicer's frame. `onChange` runs when the user orbits — viewers render on demand, never in a loop.
 */
export function createStage(THREE, OrbitControls, canvas, onChange) {
  // Z-up — must precede camera/controls construction.
  THREE.Object3D.DEFAULT_UP.set(0, 0, 1);

  const renderer = new THREE.WebGLRenderer({ canvas, antialias: true, alpha: true });
  renderer.setClearColor(0x000000, 0);
  renderer.setPixelRatio(Math.min(window.devicePixelRatio || 1, 2));

  const scene = new THREE.Scene();
  scene.add(new THREE.HemisphereLight(0xffffff, 0x888780, 1.15));
  const key = new THREE.DirectionalLight(0xffffff, 0.9);
  key.position.set(-1, -1.2, 1.6);
  scene.add(key);

  const camera = new THREE.PerspectiveCamera(35, 1, 1, 5000);

  const controls = new OrbitControls(camera, renderer.domElement);
  controls.enableDamping = false; // no inertia — keeps the render-on-demand loop idle
  controls.enablePan = false;
  controls.maxPolarAngle = Math.PI / 2 - 0.02; // never under the bed
  controls.addEventListener('change', onChange);

  return { renderer, scene, camera, controls };
}

/**
 * The bed meshes, logo decal and dashed print-volume outline as one group, added to nothing yet.
 *
 * @returns {{group: object, tinted: {material: object, token: string}[], hasVolume: boolean}}
 *   `tinted` pairs each material with its colour token for {@link tintBed}; `hasVolume` is false
 *   when the printer has no usable volume (so no outline was drawn).
 */
export function buildBed(THREE, variant, objects, graphic, volume) {
  const group = new THREE.Group();
  const tinted = [];

  objects.forEach((object, i) => {
    const { tone } = variant.parts[i];
    const material = new THREE.MeshLambertMaterial({
      side: THREE.DoubleSide,
      // The sheet shares z = 0 with the decal and the frame's rim — push it back so they win.
      polygonOffset: tone === 'sheet',
      polygonOffsetFactor: 1,
      polygonOffsetUnits: 1,
    });
    tinted.push({ material, token: TONE_TOKEN[tone] });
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
    tinted.push({ material, token: '--text-3' });
    const outline = new THREE.LineSegments(geometry, material);
    outline.computeLineDistances();
    group.add(outline);
  }
  return { group, tinted, hasVolume: Boolean(box) };
}

/** Aims the orbit at the volume's floor centre and backs off to fit its bounding sphere. */
export function frameBed(THREE, camera, controls, volume) {
  const { centre, radius } = bedFocus(THREE, volume);
  const fit = fitDistance(THREE, camera, radius);
  // Front-left, above — the front of the bed is y = 0.
  camera.position.copy(
    new THREE.Vector3(-0.5, -1.1, 0.8).normalize().multiplyScalar(fit).add(centre),
  );
  camera.far = fit * 4;
  camera.updateProjectionMatrix();
  controls.target.copy(centre);
  controls.minDistance = fit * 0.4;
  controls.maxDistance = fit * 2;
  controls.update();
}

/** The point and bounding-sphere radius {@link frameBed} frames: the volume's floor centre, a third of the way up. */
export function bedFocus(THREE, volume) {
  const x = volume?.x ?? 210;
  const y = volume?.y ?? 150;
  const z = volume?.z ?? 100;
  return { centre: new THREE.Vector3(x / 2, y / 2, z / 3), radius: Math.hypot(x, y, z) / 2 };
}

/** How far back the camera must be for a sphere of `radius` to fit its field of view. */
function fitDistance(THREE, camera, radius) {
  return (radius / Math.sin(THREE.MathUtils.degToRad(camera.fov / 2))) * 1.2;
}

/**
 * Re-aims the orbit at `centre` and backs off to fit a sphere of `radius`, keeping the direction the
 * camera is already looking from (unlike {@link frameBed}, which resets it). The zoom limits stay
 * the bed's, apart from a minimum low enough to get as close as `radius` asks for.
 */
export function focusCamera(THREE, camera, controls, centre, radius, volume) {
  const fit = fitDistance(THREE, camera, radius);
  const bedFit = fitDistance(THREE, camera, bedFocus(THREE, volume).radius);
  const direction = camera.position.clone().sub(controls.target).normalize();
  camera.position.copy(direction.multiplyScalar(fit).add(centre));
  camera.far = bedFit * 4;
  camera.updateProjectionMatrix();
  controls.target.copy(centre);
  controls.minDistance = Math.min(fit, bedFit) * 0.4;
  controls.maxDistance = bedFit * 2;
  controls.update();
}

/** Re-reads each tinted material's design token from `style` (a computed style; also runs on a theme flip). */
export function tintBed(tinted, style) {
  for (const { material, token } of tinted) {
    const value = style.getPropertyValue(token).trim();
    if (value) material.color.set(value);
  }
}

/** Disposes every geometry, material and texture under `object`. */
export function disposeObject(object) {
  object.traverse((o) => {
    o.geometry?.dispose();
    const materials = Array.isArray(o.material) ? o.material : [o.material];
    for (const m of materials) {
      m?.map?.dispose();
      m?.dispose();
    }
  });
}
