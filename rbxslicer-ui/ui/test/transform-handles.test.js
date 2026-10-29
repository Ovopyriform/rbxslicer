/**
 * transform-handles maths (Rule TE-1): the pure drag/layout helpers behind the Prepare stage's
 * move/rotate grab handles. They encode why a drag feels right — the pointer should follow the
 * handle's on-screen direction, a ring should turn the way the pointer circles it, and what the
 * bridge is sent must be the same bottom-centre the backend anchors on.
 *
 * Run: cd ui && npm test
 */

import { expect } from '@open-wc/testing';
import * as THREE from 'three';
import {
  applyFittedPlacement, applyPlacement, clampZ, createHandles, fitToVolume, groundPoint, placementOf, ringAxes, ringSweepDegrees,
  translateAlongAxis, worldBounds, wrapDegrees,
} from '../src/components/transform-handles.js';

describe('translateAlongAxis', () => {
  it('moves by the pointer travel projected on the axis, in mm', () => {
    // 2 px per mm along screen-x
    expect(translateAlongAxis({ x: 0, y: 0 }, { x: 10, y: 5 }, { x: 2, y: 0 })).to.be.closeTo(5, 1e-9);
  });

  it('goes negative when dragged against the axis', () => {
    expect(translateAlongAxis({ x: 0, y: 0 }, { x: -6, y: 0 }, { x: 3, y: 0 })).to.be.closeTo(-2, 1e-9);
  });

  it('follows a foreshortened, slanted axis', () => {
    // one mm spans (1, -1) px: moving (4, -4) px is 4 mm
    expect(translateAlongAxis({ x: 0, y: 0 }, { x: 4, y: -4 }, { x: 1, y: -1 })).to.be.closeTo(4, 1e-9);
  });

  it('refuses to amplify an axis pointing down the view ray', () => {
    expect(translateAlongAxis({ x: 0, y: 0 }, { x: 100, y: 100 }, { x: 0.01, y: 0 })).to.equal(0);
  });
});

describe('ringSweepDegrees', () => {
  const centre = { x: 100, y: 100 };

  it('reads a clockwise pointer sweep as a negative rotation when the axis faces the viewer', () => {
    // right of centre → below centre (y is down): a clockwise quarter turn on screen
    expect(ringSweepDegrees(centre, { x: 200, y: 100 }, { x: 100, y: 200 }, true)).to.be.closeTo(-90, 1e-6);
  });

  it('flips for an axis facing away', () => {
    expect(ringSweepDegrees(centre, { x: 200, y: 100 }, { x: 100, y: 200 }, false)).to.be.closeTo(90, 1e-6);
  });

  it('takes the short way round the ±180° seam', () => {
    const d = ringSweepDegrees(centre, { x: 0, y: 99 }, { x: 0, y: 101 }, false);
    expect(Math.abs(d)).to.be.lessThan(5);
  });

  it('is 0 when the drag began on the centre', () => {
    expect(ringSweepDegrees(centre, { x: 101, y: 100 }, { x: 150, y: 150 }, true)).to.equal(0);
  });
});

describe('value normalisation', () => {
  it('wraps angles into -180…180', () => {
    expect(wrapDegrees(190)).to.equal(-170);
    expect(wrapDegrees(-190)).to.equal(170);
    expect(wrapDegrees(540)).to.equal(-180);
    expect(wrapDegrees(12.34)).to.equal(12.3);
  });

  it('never lets a model sink below the bed', () => {
    expect(clampZ(-3)).to.equal(0);
    expect(clampZ(2.26)).to.equal(2.3);
  });
});

describe('ringAxes', () => {
  const close = (a, b) => a.forEach((v, i) => expect(v).to.be.closeTo(b[i], 1e-9));

  it('is the world axes with no rotation', () => {
    const a = ringAxes(0, 0, 0);
    close(a.x, [1, 0, 0]);
    close(a.y, [0, 1, 0]);
    close(a.z, [0, 0, 1]);
  });

  it('carries the Y and X rings round with the turn, like gimbal rings', () => {
    const a = ringAxes(90, 0, 0);
    close(a.y, [-1, 0, 0]);
    close(a.x, [0, 1, 0]);
    close(a.z, [0, 0, 1]);
  });

  it('tips the X ring with the twist', () => {
    close(ringAxes(0, 0, 90).x, [0, 0, -1]);
  });
});

describe('groundPoint', () => {
  const rayFrom = (origin, target) => {
    const raycaster = new THREE.Raycaster();
    raycaster.ray.origin.set(...origin);
    raycaster.ray.direction.set(target[0] - origin[0], target[1] - origin[1], target[2] - origin[2]).normalize();
    return raycaster;
  };

  it('finds where a straight-down ray meets the plane', () => {
    expect(groundPoint(THREE, rayFrom([30, 40, 100], [30, 40, 0]), 12)).to.deep.equal({ x: 30, y: 40 });
  });

  it('follows a slanted ray out to the plane height, not the floor', () => {
    const p = groundPoint(THREE, rayFrom([0, 0, 100], [50, 0, 0]), 50);
    expect(p.x).to.be.closeTo(25, 1e-9);
    expect(p.y).to.be.closeTo(0, 1e-9);
  });

  it('is null for a ray running parallel to the plane', () => {
    expect(groundPoint(THREE, rayFrom([0, 0, 10], [50, 0, 10]), 0)).to.equal(null);
  });

  it('is null when the plane is behind the ray', () => {
    expect(groundPoint(THREE, rayFrom([0, 0, 10], [0, 0, 20]), 0)).to.equal(null);
  });
});

describe('createHandles layout', () => {
  const WIDTH = 800;
  const HEIGHT = 600;
  const screenOf = (camera, p) => {
    const v = p.clone().project(camera);
    return { x: ((v.x + 1) / 2) * WIDTH, y: ((1 - v.y) / 2) * HEIGHT };
  };

  /** A 40 × 20 × 60 box standing on the bed at (100, 100), seen from a level camera at `azimuth`. */
  function laidOut(azimuth) {
    const mesh = new THREE.Mesh(new THREE.BoxGeometry(40, 20, 60));
    mesh.position.set(100, 100, 30);
    mesh.updateWorldMatrix(true, false);
    const camera = new THREE.PerspectiveCamera(40, WIDTH / HEIGHT, 1, 2000);
    camera.up.set(0, 0, 1);
    camera.position.set(100 + 400 * Math.cos(azimuth), 100 + 400 * Math.sin(azimuth), 200);
    camera.lookAt(100, 100, 30);
    camera.updateMatrixWorld();
    const handles = createHandles(THREE);
    handles.layout({ camera, height: HEIGHT, mesh });
    return { handles, camera, mesh };
  }

  /** Every handle id reachable on screen, with the screen px it is reachable at. */
  function sweep({ handles, camera }) {
    const hits = {};
    const raycaster = new THREE.Raycaster();
    for (let x = 0; x < WIDTH; x += 4)
      for (let y = 0; y < HEIGHT; y += 4) {
        raycaster.setFromCamera(new THREE.Vector2((x / WIDTH) * 2 - 1, -(y / HEIGHT) * 2 + 1), camera);
        const id = handles.pick(raycaster);
        if (id) (hits[id] ??= []).push({ x, y });
      }
    return hits;
  }

  it('poses its depth-only model stand-ins where the models are, after the scene matrices update', () => {
    const mesh = new THREE.Mesh(new THREE.BoxGeometry(40, 20, 60));
    mesh.position.set(100, 100, 30);
    const camera = new THREE.PerspectiveCamera(40, WIDTH / HEIGHT, 1, 2000);
    camera.position.set(100, -300, 200);
    camera.lookAt(100, 100, 30);
    camera.updateMatrixWorld();
    const handles = createHandles(THREE);
    handles.layout({ camera, height: HEIGHT, mesh, occluders: [mesh] });
    const standIn = handles.scene.children.find((c) => c.isMesh && c.material.colorWrite === false && c.visible && c.geometry === mesh.geometry);
    expect(standIn, 'stand-in mesh').to.exist;
    expect(new THREE.Vector3().setFromMatrixPosition(standIn.matrixWorld).toArray()).to.deep.equal([100, 100, 30]);
    handles.dispose();
  });

  it('lets the model win a press where it is nearer than the handle (a ring\'s far half is behind it)', () => {
    const scene = laidOut(0);
    const hits = sweep(scene);
    const spot = hits['rotate:z'][0];
    const raycaster = new THREE.Raycaster();
    raycaster.setFromCamera(new THREE.Vector2((spot.x / WIDTH) * 2 - 1, -(spot.y / HEIGHT) * 2 + 1), scene.camera);
    expect(scene.handles.pick(raycaster)).to.be.a('string');
    expect(scene.handles.pick(raycaster, 1)).to.equal(null);
    scene.handles.dispose();
  });

  for (const azimuth of [-Math.PI / 2, 0, Math.PI / 4, Math.PI]) {
    it(`puts one Z arrow left of every ring at mid-height (camera azimuth ${Math.round(azimuth * 180 / Math.PI)}°)`, () => {
      const scene = laidOut(azimuth);
      const hits = sweep(scene);
      expect(Object.keys(hits).sort()).to.deep.equal(['move:z', 'rotate:x', 'rotate:y', 'rotate:z']);

      const arrow = hits['move:z'];
      const ringsLeftEdge = Math.min(...['x', 'y', 'z'].flatMap((a) => hits[`rotate:${a}`].map((p) => p.x)));
      expect(Math.max(...arrow.map((p) => p.x))).to.be.below(ringsLeftEdge);

      const middle = screenOf(scene.camera, new THREE.Vector3(100, 100, 30)).y;
      const arrowMiddle = (Math.min(...arrow.map((p) => p.y)) + Math.max(...arrow.map((p) => p.y))) / 2;
      expect(arrowMiddle).to.be.closeTo(middle, 25);
      scene.handles.dispose();
    });
  }
});

describe('placement on a mesh', () => {
  /** A 10 × 20 × 30 box mesh, its geometry centred on the origin. */
  const boxMesh = () => {
    const mesh = new THREE.Mesh(new THREE.BoxGeometry(10, 20, 30));
    mesh.rotation.order = 'ZYX';
    return mesh;
  };

  it('reads the world bottom-centre, not the mesh origin', () => {
    const mesh = boxMesh();
    mesh.position.set(100, 50, 15);
    const p = placementOf(THREE, mesh);
    expect(p).to.include({ x: 100, y: 50, z: 0, turn: 0, lean: 0, twist: 0 });
  });

  it('puts the bottom-centre where asked, whatever the rotation', () => {
    const mesh = boxMesh();
    applyPlacement(THREE, mesh, { x: 80, y: 60, z: 2, turn: 35, lean: 20, twist: -10 });
    const p = placementOf(THREE, mesh);
    expect(p).to.include({ x: 80, y: 60, z: 2, turn: 35, lean: 20, twist: -10 });
  });

  it('keeps the bottom-centre put when only the angle changes', () => {
    const mesh = boxMesh();
    mesh.position.set(100, 50, 15);
    const before = placementOf(THREE, mesh);
    applyPlacement(THREE, mesh, { ...before, turn: 90 });
    const after = placementOf(THREE, mesh);
    expect(after.x).to.equal(before.x);
    expect(after.y).to.equal(before.y);
    expect(after.z).to.equal(before.z);
    expect(after.turn).to.equal(90);
  });
});

describe('fitToVolume', () => {
  const volume = { x: 200, y: 150, z: 100 };
  const size = { w: 20, d: 40, h: 30 };
  const at = (x, y, z) => ({ x, y, z, turn: 15, lean: 0, twist: 0 });

  it('leaves a placement that is already inside the volume alone', () => {
    expect(fitToVolume(size, at(100, 75, 10), volume)).to.deep.equal(at(100, 75, 10));
  });

  it('stops the whole bounding box at each wall, not just its centre', () => {
    // x/y are the box centre, so the limit is half the box away from the wall; z is the box floor.
    expect(fitToVolume(size, at(-50, 75, 0), volume).x).to.equal(10);
    expect(fitToVolume(size, at(999, 75, 0), volume).x).to.equal(190);
    expect(fitToVolume(size, at(100, -50, 0), volume).y).to.equal(20);
    expect(fitToVolume(size, at(100, 999, 0), volume).y).to.equal(130);
    expect(fitToVolume(size, at(100, 75, -5), volume).z).to.equal(0);
    expect(fitToVolume(size, at(100, 75, 999), volume).z).to.equal(70);
  });

  it('keeps the angles', () => {
    expect(fitToVolume(size, at(999, 999, 999), volume)).to.include({ turn: 15, lean: 0, twist: 0 });
  });

  it('locks an axis the model is longer than the volume on — centred in x/y, on the bed in z', () => {
    const big = { w: 250, d: 40, h: 120 };
    const fitted = fitToVolume(big, at(30, 75, 40), volume);
    expect(fitted.x).to.equal(100);
    expect(fitted.z).to.equal(0);
    expect(fitted.y).to.equal(75); // the axis that does fit still moves freely
  });

  it('does nothing without a usable volume', () => {
    expect(fitToVolume(size, at(999, 999, 999), null)).to.deep.equal(at(999, 999, 999));
    expect(fitToVolume(size, at(999, 999, 999), { x: 0, y: 0, z: 0 })).to.deep.equal(at(999, 999, 999));
  });
});

describe('applyFittedPlacement', () => {
  const volume = { x: 200, y: 150, z: 100 };
  const boxMesh = () => {
    const mesh = new THREE.Mesh(new THREE.BoxGeometry(10, 20, 30)); // 10 × 20 × 30
    mesh.rotation.order = 'ZYX';
    return mesh;
  };

  it('poses a move past the wall at the wall', () => {
    const mesh = boxMesh();
    const placed = applyFittedPlacement(THREE, mesh, { x: 999, y: 75, z: 0, turn: 0, lean: 0, twist: 0 }, volume);
    expect(placed.x).to.equal(195);
    expect(placementOf(THREE, mesh).x).to.equal(195);
  });

  it('shifts a model back inside when a rotation widens it against a wall', () => {
    const mesh = boxMesh();
    // flush with the right wall (box 10 wide); a quarter turn makes it 20 wide
    const placed = applyFittedPlacement(THREE, mesh, { x: 195, y: 75, z: 0, turn: 90, lean: 0, twist: 0 }, volume);
    expect(placed.x).to.equal(190);
    const { box } = worldBounds(THREE, mesh);
    expect(box.max.x).to.be.closeTo(200, 1e-6);
  });
});
