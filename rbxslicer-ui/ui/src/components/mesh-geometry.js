/**
 * Pure geometry helpers over the raw little-endian `Float32` buffer served by
 * `app://model-mesh/<libraryId>/<modelId>` (`ModelMeshResourceHandler` on the Java side) —
 * `rbxslicer-mesh`'s `TriangleMesh.vertices()` layout: three vertices per triangle, three floats
 * (x, y, z) per vertex, flat and interleaved (a triangle soup, not indexed).
 *
 * Deliberately has no `three` import and touches no DOM/canvas — kept separate from
 * `model-preview.js` so bounds/volume are unit-testable without a WebGL context (see
 * `mesh-geometry.test.js`).
 *
 * Axis frame matches `TriangleMesh`'s own documented convention (see
 * `rbxslicer-parent/COORDINATES.md`): right-handed, Z-up — X = bed width, Y = bed depth,
 * Z = height.
 */

/** @typedef {Object} MeshBounds
 *  @property {number} minX @property {number} minY @property {number} minZ
 *  @property {number} maxX @property {number} maxY @property {number} maxZ
 *  @property {number} width  — X extent
 *  @property {number} depth  — Y extent
 *  @property {number} height — Z extent
 */

/**
 * `app://model-mesh/<libraryId>/<modelId>` — `libraryId` is URL-encoded because it may be an
 * absolute filesystem path (a read-only user library whose archive carries no minted id falls
 * back to its path string — see `ModelJson`'s Java-side javadoc). `modelId` needs no encoding:
 * the Java side already constrains it to `^[A-Za-z0-9][A-Za-z0-9._-]{0,63}$`.
 *
 * @param {string} libraryId
 * @param {string} modelId
 * @returns {string}
 */
export function meshUrl(libraryId, modelId) {
  return `app://model-mesh/${encodeURIComponent(libraryId)}/${modelId}`;
}

/**
 * `app://model-thumbnail/<libraryId>/<modelId>` — a saved snapshot PNG
 * (`ModelThumbnailResourceHandler` on the Java side). Same `libraryId` encoding rationale as
 * {@link meshUrl}. Only resolves once a `ModelSummary`'s `hasThumbnail` is `true` — 404 otherwise.
 *
 * @param {string} libraryId
 * @param {string} modelId
 * @returns {string}
 */
export function thumbnailUrl(libraryId, modelId) {
  return `app://model-thumbnail/${encodeURIComponent(libraryId)}/${modelId}`;
}

/**
 * Axis-aligned bounding box over a triangle-soup vertex buffer.
 *
 * @param {Float32Array} vertices
 * @returns {MeshBounds}
 */
export function computeBounds(vertices) {
  let minX = Infinity, minY = Infinity, minZ = Infinity;
  let maxX = -Infinity, maxY = -Infinity, maxZ = -Infinity;

  for (let i = 0; i < vertices.length; i += 3) {
    const x = vertices[i], y = vertices[i + 1], z = vertices[i + 2];
    if (x < minX) minX = x; if (x > maxX) maxX = x;
    if (y < minY) minY = y; if (y > maxY) maxY = y;
    if (z < minZ) minZ = z; if (z > maxZ) maxZ = z;
  }

  return {
    minX, minY, minZ, maxX, maxY, maxZ,
    width: maxX - minX,
    depth: maxY - minY,
    height: maxZ - minZ,
  };
}

/**
 * Estimated enclosed volume (in the same cubed units as the vertex coordinates — mm³ here), via
 * the signed-tetrahedron-sum method (divergence theorem applied per triangle against the
 * origin), `Math.abs`'d.
 *
 * This assumes a closed, consistently-wound mesh. The bundled sample STLs aren't guaranteed to
 * be watertight — treat the result as an estimate, not an exact figure.
 *
 * @param {Float32Array} vertices
 * @returns {number}
 */
export function computeVolume(vertices) {
  let sixV = 0;
  for (let i = 0; i < vertices.length; i += 9) {
    const x0 = vertices[i], y0 = vertices[i + 1], z0 = vertices[i + 2];
    const x1 = vertices[i + 3], y1 = vertices[i + 4], z1 = vertices[i + 5];
    const x2 = vertices[i + 6], y2 = vertices[i + 7], z2 = vertices[i + 8];
    // v0 . (v1 x v2)
    sixV +=
      x0 * (y1 * z2 - z1 * y2) -
      y0 * (x1 * z2 - z1 * x2) +
      z0 * (x1 * y2 - y1 * x2);
  }
  return Math.abs(sixV) / 6;
}
