import { isProModel } from './printer-hardware.js';

/**
 * Pure helpers for `<bed-viewport>` — which bed assets a printer gets, and the print-volume box
 * outline. No `three` import and no DOM, so both are unit-testable without a WebGL context (the
 * same split `mesh-geometry.js` makes for `model-preview.js`).
 *
 * The bed OBJs (`ui/public/bed_models/`, see `BED_MODELS.md`) are authored in rbxslicer's own
 * right-handed Z-up frame with the print surface's top at z = 0 and the origin at the print
 * volume's front-left corner, so they and `printVolumeBox` share one frame with no remap.
 */

const BASE = './bed_models/';

/** @typedef {'frame'|'sheet'|'clips'} BedTone — picks the design token a part is coloured with */

/**
 * @typedef {Object} BedVariant
 * @property {{url: string, tone: BedTone}[]} parts — OBJ meshes, back to front
 * @property {string} graphicUrl — the logo decal laid over the sheet
 * @property {string} key — stable identity, so a caller can tell whether the variant changed
 */

const PRO = Object.freeze({
  key: 'pro',
  parts: [
    { url: `${BASE}bed_frame_210x300.obj`, tone: 'frame' },
    { url: `${BASE}bed_glass_210x300.obj`, tone: 'sheet' },
  ],
  graphicUrl: `${BASE}bed_graphic_robox_pro.png`,
});

const CLASSIC = Object.freeze({
  key: 'classic',
  parts: [
    { url: `${BASE}bed_base.obj`, tone: 'frame' },
    { url: `${BASE}pei.obj`, tone: 'sheet' },
    { url: `${BASE}clips.obj`, tone: 'clips' },
  ],
  graphicUrl: `${BASE}bed_graphic_robox.png`,
});

/**
 * The bed assets for a printer: RoboxPRO has its own frame/glass and no clips; every other model
 * (Robox, RoboxDual) shares the classic base/PEI/clips set — legacy `ThreeDViewManager#buildBed`'s
 * `brobox` branch, keyed here by the same `isProModel` the rest of the UI uses.
 *
 * @param {?{model?: ?string}} printer
 * @returns {?BedVariant} `null` with no printer
 */
export function bedVariant(printer) {
  if (!printer) return null;
  return isProModel(printer) ? PRO : CLASSIC;
}

/**
 * The 12 edges of the print volume's box, from the origin to `(x, y, z)`, as flat `x,y,z` pairs
 * for `THREE.LineSegments` (24 vertices).
 *
 * @param {?{x: number, y: number, z: number}} volume — `PrinterSummary.printVolume`, in mm
 * @returns {?Float32Array} `null` when there is no usable volume
 */
export function printVolumeBox(volume) {
  if (!volume || !(volume.x > 0) || !(volume.y > 0) || !(volume.z > 0)) return null;
  const { x, y, z } = volume;
  const c = [
    [0, 0, 0], [x, 0, 0], [x, y, 0], [0, y, 0],
    [0, 0, z], [x, 0, z], [x, y, z], [0, y, z],
  ];
  const edges = [
    [0, 1], [1, 2], [2, 3], [3, 0], // floor
    [4, 5], [5, 6], [6, 7], [7, 4], // ceiling
    [0, 4], [1, 5], [2, 6], [3, 7], // uprights
  ];
  return Float32Array.from(edges.flatMap(([a, b]) => [...c[a], ...c[b]]));
}

const DEG = Math.PI / 180;

/**
 * A project model's bed placement as three.js `Object3D` fields. `ModelTransformData` composes
 * scale, then lean (about X), then twist (about Y), then turn (about Z), then translate — see
 * `rbxslicer-mesh`'s `MeshTransform` and `COORDINATES.md`. three.js's Euler order `'ZYX'` builds
 * `Rz · Ry · Rx`, which applies X first and Z last, so `rotation` is `[lean, twist, turn]` in
 * radians. Missing fields mean identity.
 *
 * @param {?Object} t — `ProjectModel.transform`; angles in degrees
 * @returns {{position: number[], rotation: number[], order: 'ZYX', scale: number[]}}
 */
export function modelPlacement(t) {
  const n = (v, fallback) => (Number.isFinite(v) ? v : fallback);
  return {
    position: [n(t?.x, 0), n(t?.y, 0), n(t?.z, 0)],
    rotation: [n(t?.rotationLean, 0) * DEG, n(t?.rotationTwist, 0) * DEG, n(t?.rotationTurn, 0) * DEG],
    order: 'ZYX',
    scale: [n(t?.xScale, 1), n(t?.yScale, 1), n(t?.zScale, 1)],
  };
}

/**
 * Identity of a `ProjectModel`'s geometry, for telling "the same model" from "a different one that
 * now has its index": a leaf's `meshUrl`, or a group's part `meshUrl`s in order. `meshUrl` is
 * content-addressed, so this changes exactly when the model's meshes do.
 *
 * @param {{meshUrl?: string, parts?: {meshUrl: string}[]}} model
 * @returns {string}
 */
export function modelKey(model) {
  return model.parts ? model.parts.map((p) => p.meshUrl).join('|') : model.meshUrl;
}

/**
 * The viewport's selection value for a whole group: `{index, key}`, `key` being its
 * {@link modelKey}. (A leaf is `{index, meshUrl}`; a part of a group `{index, part, meshUrl}`.)
 *
 * @param {import('../bridge/bridge-contract.js').ProjectModel} group — a model with `parts`
 * @returns {{index: number, key: string}}
 */
export function groupSelection(group) {
  return { index: group.index, key: modelKey(group) };
}

/**
 * Everything selectable at the top level of `models`, in draw order, as selection values: a leaf is
 * `{index, meshUrl}`, a group `{index, key}` — a group counts as one.
 *
 * @param {import('../bridge/bridge-contract.js').ProjectModel[]} models
 * @returns {({index: number, meshUrl: string} | {index: number, key: string})[]}
 */
export function selectables(models) {
  return (models ?? []).map((m) => (m.parts ? groupSelection(m) : { index: m.index, meshUrl: m.meshUrl }));
}

/**
 * The parts of one group as selection values, `{index, part, meshUrl}`, in order.
 *
 * @param {import('../bridge/bridge-contract.js').ProjectModel} group
 * @returns {{index: number, part: number, meshUrl: string}[]}
 */
export function partSelectables(group) {
  return (group.parts ?? []).map((p) => ({ index: group.index, part: p.part, meshUrl: p.meshUrl }));
}

/** Whether two selection values (see {@link selectables}) name the same leaf, group or part. */
export function sameSelection(a, b) {
  return !!a && !!b && a.index === b.index && (a.part ?? null) === (b.part ?? null)
    && (a.meshUrl ?? null) === (b.meshUrl ?? null) && (a.key ?? null) === (b.key ?? null);
}
