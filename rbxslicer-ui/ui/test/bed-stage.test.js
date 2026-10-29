/**
 * bed-stage behavioural tests (Rule TE-1): the shared print-bed scene both 3D stages build — which
 * design token colours each part, whether the print volume is outlined, where the camera looks, and
 * when two printers share a scene. Uses real three.js objects but no renderer.
 *
 * Run: cd ui && npm test
 */

import { expect } from '@open-wc/testing';
import * as THREE from 'three';
import { bedVariant } from '../src/components/bed-scene.js';
import { bedKey, buildBed, disposeObject, focusCamera, frameBed, tintBed } from '../src/components/bed-stage.js';

const CLASSIC = { identity: '1', model: 'Robox', buildVolume: { x: 210, y: 150, z: 100 } };
const PRO = { identity: '2', model: 'RoboxPRO', buildVolume: { x: 210, y: 300, z: 100 } };

const decal = () => ({ image: { width: 100, height: 50 }, dispose() {}, colorSpace: '' });
const parts = (variant) => variant.parts.map(() => new THREE.Group());

describe('buildBed', () => {
  it('tints each bed part from its own tone token, and the volume outline from --text-3', () => {
    const variant = bedVariant(CLASSIC);
    const { tinted, hasVolume } = buildBed(THREE, variant, parts(variant), decal(), CLASSIC.buildVolume);
    expect(hasVolume).to.equal(true);
    expect(tinted.map((t) => t.token)).to.have.members(['--model-edge', '--model-base', '--model-light', '--text-3']);
  });

  it('draws no outline for a printer with no usable volume', () => {
    const variant = bedVariant(CLASSIC);
    const { tinted, hasVolume, group } = buildBed(THREE, variant, parts(variant), decal(), null);
    expect(hasVolume).to.equal(false);
    expect(tinted.map((t) => t.token)).to.not.include('--text-3');
    expect(group.children.some((c) => c.isLineSegments)).to.equal(false);
  });

  it('lays the logo decal from the bed origin at a tenth of a millimetre per pixel', () => {
    const variant = bedVariant(CLASSIC);
    const { group } = buildBed(THREE, variant, parts(variant), decal(), CLASSIC.buildVolume);
    const mesh = group.children.find((c) => c.isMesh && c.geometry.type === 'PlaneGeometry');
    expect(mesh.geometry.parameters).to.include({ width: 10, height: 5 });
    expect([mesh.position.x, mesh.position.y]).to.deep.equal([5, 2.5]);
  });
});

describe('tintBed', () => {
  it('reads each token from the given style and leaves a token it cannot resolve alone', () => {
    const variant = bedVariant(CLASSIC);
    const { tinted } = buildBed(THREE, variant, parts(variant), decal(), CLASSIC.buildVolume);
    const known = { '--model-edge': '#ff0000' };
    tintBed(tinted, { getPropertyValue: (token) => known[token] ?? '' });
    const frame = tinted.find((t) => t.token === '--model-edge').material;
    const sheet = tinted.find((t) => t.token === '--model-base').material;
    expect(frame.color.r).to.be.greaterThan(0.9);
    expect(frame.color.g).to.equal(0);
    expect([sheet.color.r, sheet.color.g, sheet.color.b], 'untouched default').to.deep.equal([1, 1, 1]);
  });
});

describe('frameBed', () => {
  it('aims the orbit at the volume\'s floor centre, a third of the way up, in front of the bed', () => {
    const camera = new THREE.PerspectiveCamera(35, 1, 1, 5000);
    const controls = { target: new THREE.Vector3(), update() {} };
    frameBed(THREE, camera, controls, { x: 210, y: 150, z: 90 });
    expect(controls.target.toArray()).to.deep.equal([105, 75, 30]);
    expect(camera.position.y, 'in front: the front of the bed is y = 0').to.be.lessThan(0);
    expect(camera.position.z, 'above').to.be.greaterThan(30);
    expect(controls.minDistance).to.be.lessThan(controls.maxDistance);
  });
});

describe('focusCamera', () => {
  const VOLUME = { x: 210, y: 150, z: 90 };
  const framed = () => {
    const camera = new THREE.PerspectiveCamera(35, 1, 1, 5000);
    const controls = { target: new THREE.Vector3(), update() {} };
    frameBed(THREE, camera, controls, VOLUME);
    return { camera, controls };
  };

  it('re-aims the orbit at the point and closer in, from the angle the camera already has', () => {
    const { camera, controls } = framed();
    const before = camera.position.clone().sub(controls.target);
    const bedDistance = before.length();
    focusCamera(THREE, camera, controls, new THREE.Vector3(40, 30, 10), 20, VOLUME);
    const after = camera.position.clone().sub(controls.target);
    expect(controls.target.toArray()).to.deep.equal([40, 30, 10]);
    expect(after.length(), 'a small model is closer than the whole bed').to.be.lessThan(bedDistance);
    expect(after.clone().normalize().distanceTo(before.clone().normalize()), 'same viewing angle').to.be.lessThan(1e-6);
  });

  it('lets the camera zoom in as far as the model asks, but never out past the bed', () => {
    const { camera, controls } = framed();
    const bedMin = controls.minDistance;
    const bedMax = controls.maxDistance;
    focusCamera(THREE, camera, controls, new THREE.Vector3(40, 30, 10), 20, VOLUME);
    expect(controls.minDistance).to.be.lessThan(bedMin);
    expect(controls.maxDistance).to.equal(bedMax);
  });

  it('round-trips with the bed: focusing the bed\'s own point and radius restores its framing', () => {
    const { camera, controls } = framed();
    const bedPosition = camera.position.clone();
    focusCamera(THREE, camera, controls, new THREE.Vector3(40, 30, 10), 20, VOLUME);
    focusCamera(THREE, camera, controls, new THREE.Vector3(105, 75, 30), Math.hypot(210, 150, 90) / 2, VOLUME);
    expect(camera.position.distanceTo(bedPosition)).to.be.lessThan(1e-6);
    expect(controls.target.toArray()).to.deep.equal([105, 75, 30]);
  });
});

describe('bedKey', () => {
  it('is the same for printers with the same bed and volume, and differs by bed variant or volume', () => {
    expect(bedKey(CLASSIC)).to.equal(bedKey({ ...CLASSIC, identity: 'other', name: 'renamed' }));
    expect(bedKey(CLASSIC)).to.not.equal(bedKey(PRO));
    expect(bedKey(CLASSIC)).to.not.equal(bedKey({ ...CLASSIC, buildVolume: { x: 210, y: 150, z: 96 } }));
  });

  it('is null with nothing to draw', () => {
    expect(bedKey(null)).to.equal(null);
  });
});

describe('disposeObject', () => {
  it('disposes geometry, materials and textures under an object', () => {
    const disposed = [];
    const mesh = new THREE.Mesh(new THREE.BufferGeometry(), new THREE.MeshBasicMaterial());
    mesh.geometry.addEventListener('dispose', () => disposed.push('geometry'));
    mesh.material.addEventListener('dispose', () => disposed.push('material'));
    disposeObject(new THREE.Group().add(mesh));
    expect(disposed).to.have.members(['geometry', 'material']);
  });
});
