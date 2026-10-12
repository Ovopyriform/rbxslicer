/**
 * The out-of-volume tint (Rule TE-1): the part of a model past the print volume must be drawn in
 * the danger colour and the part inside must keep its own — decided per pixel on world position.
 *
 * Run: cd ui && npm test
 */

import { expect } from '@open-wc/testing';
import * as THREE from 'three';
import { markOutsideVolume } from '../src/components/bed-viewport.js';

describe('markOutsideVolume', () => {
  /** Renders a flat green plate spanning x 0..40 (volume is 20 wide) and reads one pixel per half. */
  function render(volumeX) {
    const canvas = document.createElement('canvas');
    canvas.width = 40;
    canvas.height = 4;
    const renderer = new THREE.WebGLRenderer({ canvas, preserveDrawingBuffer: true });
    renderer.setSize(40, 4, false);
    const uniforms = {
      uVolume: { value: new THREE.Vector3(volumeX, 100, 100) },
      uOutside: { value: new THREE.Color('#ff0000') },
    };
    const material = markOutsideVolume(new THREE.MeshBasicMaterial({ color: '#00ff00' }), uniforms);
    const plate = new THREE.Mesh(new THREE.PlaneGeometry(40, 4), material);
    plate.position.set(20, 0, 1);
    const scene = new THREE.Scene();
    scene.add(plate);
    const camera = new THREE.OrthographicCamera(0, 40, 2, -2, 0.1, 10);
    camera.position.z = 5;
    renderer.render(scene, camera);
    const pixel = (x) => {
      const out = new Uint8Array(4);
      renderer.getContext().readPixels(x, 2, 1, 1, renderer.getContext().RGBA, renderer.getContext().UNSIGNED_BYTE, out);
      return out;
    };
    const result = { inside: pixel(5), outside: pixel(35) };
    renderer.dispose();
    material.dispose();
    return result;
  }

  it('reddens only what is past the volume wall', () => {
    const { inside, outside } = render(20);
    expect(inside[1]).to.be.greaterThan(200); // still green
    expect(inside[0]).to.be.lessThan(60);
    expect(outside[0]).to.be.greaterThan(100); // pulled towards red
    expect(outside[1]).to.be.lessThan(inside[1]);
  });

  it('is off when the volume is unknown (all zero)', () => {
    const { outside } = render(0);
    expect(outside[0]).to.be.lessThan(60);
    expect(outside[1]).to.be.greaterThan(200);
  });
});
