/**
 * Move / rotate grab handles for the Prepare stage's selected model — the three.js half of the
 * design's `Model toolbar.dc.html` gizmo (the 2D mock's arrows and tilted rings, made real 3D).
 * No Lit here: `bed-viewport.js` owns the pointer flow and the scene, this file owns the handle
 * geometry, how it is laid out around a model, and the drag maths (pure, so unit-testable).
 *
 * **Translate** arrows (X/Y/Z) sit at the bottom corner of the model's world bounding box that is
 * furthest left on screen, pointing outward from the box. **Rotate** rings are circles around the
 * model, one per Euler component, oriented like gimbal rings (`ZYX`, the placement's order): the
 * Z ring spins about the world vertical, the Y ring about `Rz·ŷ`, the X ring about `Rz·Ry·x̂` — so
 * dragging a ring edits exactly one of turn/twist/lean. Every handle has a circular cross-section
 * (cylinder + cone arrows, torus rings) and is drawn in its own overlay scene, on top of the model.
 *
 * Sizes are screen-constant: arrows and tube thicknesses are specified in pixels and converted to
 * world units at the handle's distance from the camera on every layout.
 */

export const AXES = ['x', 'y', 'z'];
/** Which stored Euler angle each ring edits. */
export const RING_ANGLE = { x: 'lean', y: 'twist', z: 'turn' };

const DEG = Math.PI / 180;

const ARROW_SHAFT_PX = 56;
const ARROW_HEAD_PX = 14;
const ARROW_RADIUS_PX = 1.6;
const ARROW_HEAD_RADIUS_PX = 5.5;
const ARROW_HIT_RADIUS_PX = 9;
const RING_TUBE_PX = 1.5;
const RING_HIT_PX = 7;
const RING_MIN_RADIUS_PX = 36;
const ORIGIN_RADIUS_PX = 4;
const EMPHASIS = 1.6; // hovered/dragged handle thickness
const FADE = 0.25; // the other handles while one is dragged
/** Below this many pixels per mm an axis points (nearly) along the view ray — it can't be dragged. */
const MIN_PX_PER_MM = 0.2;

/** Rounds to one decimal, the resolution the readouts show and the bridge is sent. */
export const roundTenth = (v) => Math.round(v * 10) / 10;

/** An angle wrapped to [-180, 180), one decimal. */
export function wrapDegrees(v) {
  const r = roundTenth(v);
  return roundTenth((((r + 180) % 360) + 360) % 360 - 180);
}

/** A height clamped to the bed (no lower than 0), one decimal. */
export const clampZ = (z) => Math.max(0, roundTenth(z));

/** One axis of {@link fitToVolume}: the centre/min `v` of a `size`-long span kept inside `[0, limit]`. */
function fitAxis(v, size, limit, centred) {
  if (size > limit) return centred ? roundTenth(limit / 2) : 0; // can't fit: lock it centred / on the bed
  const lo = centred ? size / 2 : 0;
  const hi = centred ? limit - size / 2 : limit - size;
  return roundTenth(Math.min(Math.max(v, lo), hi));
}

/**
 * `placement` moved the least needed to keep the model's whole bounding box inside the print
 * volume `[0,x] × [0,y] × [0,z]` (mm). `x`/`y` are the box centre and `z` its floor, so the limits
 * come from `size = {w, d, h}`, the box extents at that placement. An axis the model is longer than
 * the volume can't be fitted: it's locked centred (x/y) or on the bed (z). The angles are untouched;
 * with no usable `volume` the placement is returned as is.
 */
export function fitToVolume(size, placement, volume) {
  if (!volume || !(volume.x > 0) || !(volume.y > 0) || !(volume.z > 0)) return placement;
  return {
    ...placement,
    x: fitAxis(placement.x, size.w, volume.x, true),
    y: fitAxis(placement.y, size.d, volume.y, true),
    z: fitAxis(placement.z, size.h, volume.z, false),
  };
}

/**
 * Poses `mesh` at `p`, then — if that leaves it outside `volume` (a rotate widens the box) — poses it
 * again at the fitted placement. Returns the placement the mesh ended up at.
 */
export function applyFittedPlacement(THREE, mesh, p, volume) {
  applyPlacement(THREE, mesh, p);
  const { box } = worldBounds(THREE, mesh);
  const fitted = fitToVolume({ w: box.max.x - box.min.x, d: box.max.y - box.min.y, h: box.max.z - box.min.z }, p, volume);
  if (fitted.x === p.x && fitted.y === p.y && fitted.z === p.z) return p;
  applyPlacement(THREE, mesh, fitted);
  return fitted;
}

/**
 * mm moved along an axis by dragging the pointer from `start` to `now`, given the axis's screen
 * footprint `step` — the px vector one mm along it projects to. Foreshortening is thereby built in.
 * Returns 0 for an axis almost parallel to the view ray rather than amplifying noise.
 */
export function translateAlongAxis(start, now, step) {
  const len2 = step.x * step.x + step.y * step.y;
  if (len2 < MIN_PX_PER_MM * MIN_PX_PER_MM) return 0;
  return ((now.x - start.x) * step.x + (now.y - start.y) * step.y) / len2;
}

/**
 * Degrees swept around a ring by dragging from `start` to `now` (screen px, y down) around the
 * ring's projected `centre`. A right-handed rotation about an axis pointing at the viewer reads as
 * counter-clockwise on screen, hence the flip. 0 when the drag began on the centre.
 */
export function ringSweepDegrees(centre, start, now, axisFacesCamera) {
  if (Math.hypot(start.x - centre.x, start.y - centre.y) < 4) return 0;
  let d = Math.atan2(now.y - centre.y, now.x - centre.x) - Math.atan2(start.y - centre.y, start.x - centre.x);
  d = Math.atan2(Math.sin(d), Math.cos(d)); // shortest way round, in (-π, π]
  const deg = d / DEG;
  return axisFacesCamera ? -deg : deg;
}

/** World-space axes the three rings rotate about, for a placement's turn/lean/twist (degrees). */
export function ringAxes(turn, lean, twist) {
  const a = turn * DEG;
  const t = twist * DEG;
  return {
    x: [Math.cos(t) * Math.cos(a), Math.cos(t) * Math.sin(a), -Math.sin(t)], // Rz·Ry·x̂
    y: [-Math.sin(a), Math.cos(a), 0], // Rz·ŷ
    z: [0, 0, 1],
  };
}

/**
 * The bottom corner of the box `{min, max}` furthest left on screen (ties → lower on screen).
 * `project` maps a world `{x,y,z}` to screen px `{x,y}`, y down.
 */
export function bottomLeftCorner(min, max, project) {
  let best = null;
  for (const [x, y] of [[min.x, min.y], [max.x, min.y], [min.x, max.y], [max.x, max.y]]) {
    const screen = project({ x, y, z: min.z });
    if (!best || screen.x < best.sx - 0.5 || (Math.abs(screen.x - best.sx) <= 0.5 && screen.y > best.sy))
      best = { x, y, z: min.z, sx: screen.x, sy: screen.y };
  }
  return { x: best.x, y: best.y, z: best.z };
}

/**
 * The exact world bounding box of `mesh` (every vertex, not three's loose transformed-AABB), and the
 * bottom-centre the backend anchors placement on. Cached on the mesh until its transform changes.
 */
export function worldBounds(THREE, mesh) {
  const key = `${mesh.position.toArray()}|${mesh.rotation.toArray().slice(0, 3)}|${mesh.scale.toArray()}`;
  if (mesh.userData.boundsKey === key) return mesh.userData.bounds;
  mesh.updateWorldMatrix(true, false);
  const box = new THREE.Box3().setFromObject(mesh, true);
  const bounds = {
    box,
    bottomCentre: { x: (box.min.x + box.max.x) / 2, y: (box.min.y + box.max.y) / 2, z: box.min.z },
  };
  mesh.userData.boundsKey = key;
  mesh.userData.bounds = bounds;
  return bounds;
}

/** The placement `{x, y, z, turn, lean, twist}` a mesh is currently at (x/y/z = bottom-centre). */
export function placementOf(THREE, mesh) {
  const { bottomCentre: c } = worldBounds(THREE, mesh);
  return {
    x: roundTenth(c.x), y: roundTenth(c.y), z: roundTenth(c.z),
    turn: roundTenth(mesh.rotation.z / DEG), lean: roundTenth(mesh.rotation.x / DEG), twist: roundTenth(mesh.rotation.y / DEG),
  };
}

/** Poses `mesh` at `p`, keeping its scale — the same anchoring `ProjectCoordinator#setModelPlacement` does. */
export function applyPlacement(THREE, mesh, p) {
  mesh.rotation.set(p.lean * DEG, p.twist * DEG, p.turn * DEG, 'ZYX');
  mesh.updateWorldMatrix(true, false);
  mesh.userData.boundsKey = null;
  const { bottomCentre: c } = worldBounds(THREE, mesh);
  mesh.position.set(mesh.position.x + p.x - c.x, mesh.position.y + p.y - c.y, mesh.position.z + p.z - c.z);
  mesh.updateWorldMatrix(true, false);
  mesh.userData.boundsKey = null;
}

/** Builds the overlay scene and handle meshes; see the file Javadoc. */
export function createHandles(THREE) {
  const scene = new THREE.Scene();
  scene.add(new THREE.HemisphereLight(0xffffff, 0x888780, 1.6));
  const key = new THREE.DirectionalLight(0xffffff, 1.2);
  key.position.set(-1, -1.2, 1.6);
  scene.add(key);

  const hidden = new THREE.MeshBasicMaterial({ visible: false });
  const materials = {};
  for (const axis of AXES)
    materials[axis] = new THREE.MeshLambertMaterial({ depthTest: false, transparent: true });
  const originMaterial = new THREE.MeshBasicMaterial({ depthTest: false, transparent: true });

  const pickables = [];
  const arrows = {};
  const rings = {};
  const geometries = [];
  const track = (g) => { geometries.push(g); return g; };
  const up = new THREE.Vector3(0, 1, 0);
  const zAxis = new THREE.Vector3(0, 0, 1);

  // Arrows are built in pixel units along +Y and scaled/oriented per layout.
  const arrowGroup = new THREE.Group();
  scene.add(arrowGroup);
  for (const axis of AXES) {
    const group = new THREE.Group();
    const shaft = new THREE.Mesh(track(new THREE.CylinderGeometry(ARROW_RADIUS_PX, ARROW_RADIUS_PX, ARROW_SHAFT_PX, 12)), materials[axis]);
    shaft.position.y = ARROW_SHAFT_PX / 2;
    const head = new THREE.Mesh(track(new THREE.ConeGeometry(ARROW_HEAD_RADIUS_PX, ARROW_HEAD_PX, 16)), materials[axis]);
    head.position.y = ARROW_SHAFT_PX + ARROW_HEAD_PX / 2;
    const length = ARROW_SHAFT_PX + ARROW_HEAD_PX;
    const hit = new THREE.Mesh(track(new THREE.CylinderGeometry(ARROW_HIT_RADIUS_PX, ARROW_HIT_RADIUS_PX, length, 8)), hidden);
    hit.position.y = length / 2;
    hit.userData.handle = `move:${axis}`;
    for (const m of [shaft, head]) m.renderOrder = 10;
    group.add(shaft, head, hit);
    arrowGroup.add(group);
    pickables.push(hit);
    arrows[axis] = { group, shaft, head };
  }
  const origin = new THREE.Mesh(track(new THREE.SphereGeometry(ORIGIN_RADIUS_PX, 16, 12)), originMaterial);
  origin.renderOrder = 11;
  arrowGroup.add(origin);

  for (const axis of AXES) {
    const mesh = new THREE.Mesh(undefined, materials[axis]);
    mesh.renderOrder = 10;
    const hit = new THREE.Mesh(undefined, hidden);
    hit.userData.handle = `rotate:${axis}`;
    scene.add(mesh, hit);
    pickables.push(hit);
    rings[axis] = { mesh, hit, key: null };
  }

  const state = { signs: { x: 1, y: 1, z: 1 }, visible: false };

  /** Rebuilds a ring's torus geometry when its (radius, tube) pair changes. */
  function shapeRing(ring, radius, tube, hitTube) {
    const key = `${radius.toFixed(2)}|${tube.toFixed(3)}`;
    if (ring.key === key) return;
    ring.key = key;
    ring.mesh.geometry.dispose();
    ring.hit.geometry.dispose();
    ring.mesh.geometry = new THREE.TorusGeometry(radius, tube, 12, 72);
    ring.hit.geometry = new THREE.TorusGeometry(radius, hitTube, 8, 72);
  }

  return {
    scene,
    /** The drawn direction sign of each translate arrow (+1 = along the axis, −1 = against). */
    get signs() { return state.signs; },

    /**
     * Places everything for the selected `mesh`. `hover`/`active` are handle ids (`move:x`…) or
     * null; with an `active` drag every other handle fades.
     */
    layout({ camera, width, height, mesh, hover = null, active = null }) {
      const { box } = worldBounds(THREE, mesh);
      const centre = box.getCenter(new THREE.Vector3());
      const project = (p) => {
        const v = new THREE.Vector3(p.x, p.y, p.z).project(camera);
        return { x: ((v.x + 1) / 2) * width, y: ((1 - v.y) / 2) * height };
      };
      const unitsPerPx = (point) =>
        (2 * camera.position.distanceTo(point) * Math.tan((camera.fov * DEG) / 2)) / height;

      // Translate arrows — at the bottom-left corner, drawn outward from the box.
      const corner = bottomLeftCorner(box.min, box.max, project);
      const cornerV = new THREE.Vector3(corner.x, corner.y, corner.z);
      const u = unitsPerPx(cornerV);
      arrowGroup.position.copy(cornerV);
      arrowGroup.scale.setScalar(u);
      state.signs = { x: corner.x >= box.max.x ? 1 : -1, y: corner.y >= box.max.y ? 1 : -1, z: 1 };
      for (const axis of AXES) {
        const dir = new THREE.Vector3(axis === 'x' ? 1 : 0, axis === 'y' ? 1 : 0, axis === 'z' ? 1 : 0)
          .multiplyScalar(state.signs[axis]);
        arrows[axis].group.quaternion.setFromUnitVectors(up, dir);
        const id = `move:${axis}`;
        const bold = id === active || (!active && id === hover) ? EMPHASIS : 1;
        arrows[axis].shaft.scale.set(bold, 1, bold);
        arrows[axis].head.scale.set(bold, 1, bold);
      }

      // Rotate rings — circles around the box, gimbal-oriented.
      const cu = unitsPerPx(centre);
      const radius = Math.max(box.min.distanceTo(box.max) / 2 * 1.08, RING_MIN_RADIUS_PX * cu);
      const axes = ringAxes(mesh.rotation.z / DEG, mesh.rotation.x / DEG, mesh.rotation.y / DEG);
      for (const axis of AXES) {
        const id = `rotate:${axis}`;
        const bold = id === active || (!active && id === hover) ? EMPHASIS : 1;
        const ring = rings[axis];
        shapeRing(ring, radius, RING_TUBE_PX * cu * bold, RING_HIT_PX * cu);
        const q = new THREE.Quaternion().setFromUnitVectors(zAxis, new THREE.Vector3(...axes[axis]));
        for (const m of [ring.mesh, ring.hit]) {
          m.position.copy(centre);
          m.quaternion.copy(q);
        }
      }
      // An axis's arrow and ring share a material: while dragging, fade it unless one of them is the drag.
      for (const axis of AXES)
        materials[axis].opacity = !active || active.endsWith(`:${axis}`) ? 1 : FADE;
      originMaterial.opacity = active ? FADE : 1;
      scene.updateMatrixWorld(true);
      state.visible = true;
    },

    /** The handle id under `raycaster` (its ray already set from the pointer), or null. */
    pick(raycaster) {
      if (!state.visible) return null;
      return raycaster.intersectObjects(pickables, false)[0]?.object.userData.handle ?? null;
    },

    /** Re-reads the `--axis-*` tokens (and the origin dot's `--text-2`) from `style`. */
    tint(style) {
      for (const axis of AXES) {
        const value = style.getPropertyValue(`--axis-${axis}`).trim();
        if (value) materials[axis].color.set(value);
      }
      const dot = style.getPropertyValue('--text-2').trim();
      if (dot) originMaterial.color.set(dot);
    },

    /** The anchor (world) the arrows currently sit at, and the screen px one mm along `axis` spans. */
    arrowStep(axis, camera, width, height) {
      const origin3 = arrowGroup.position.clone();
      const dir = new THREE.Vector3(axis === 'x' ? 1 : 0, axis === 'y' ? 1 : 0, axis === 'z' ? 1 : 0)
        .multiplyScalar(state.signs[axis]);
      const toScreen = (p) => {
        const v = p.clone().project(camera);
        return { x: ((v.x + 1) / 2) * width, y: ((1 - v.y) / 2) * height };
      };
      const a = toScreen(origin3);
      const b = toScreen(origin3.clone().add(dir));
      return { x: b.x - a.x, y: b.y - a.y };
    },

    hide() { state.visible = false; },

    dispose() {
      for (const g of geometries) g.dispose();
      for (const ring of Object.values(rings)) {
        ring.mesh.geometry.dispose();
        ring.hit.geometry.dispose();
      }
      for (const m of [...Object.values(materials), originMaterial, hidden]) m.dispose();
      scene.clear();
    },
  };
}
