/**
 * The Preview's toolpath playback, as pure functions — no three.js, no DOM — so the rules for
 * where the print head is at a given moment, and how the clock steps, are tested without a GL
 * context. `toolpath-viewport.js` draws what {@link locate} says; `preview-view.js` runs the clock
 * with {@link advance}.
 *
 * Time is the print clock of `SlicePreview` (seconds from the start of the print). A segment's
 * times in the timeline buffer are *relative to its layer's start* (`layers[i].timeStart`), so a
 * float32 stays precise however long the print is; the extrusion buffer's rows come first, then
 * the travel buffer's, two floats (start, end) per segment.
 */

import { EXTRUSION_STRIDE } from './toolpath-colours.js';

/** Floats per travel segment in `app://slice-preview/travels`. */
export const TRAVEL_STRIDE = 6;

/** The speed multipliers the playback offers. */
export const PLAYBACK_SPEEDS = [1, 2, 5, 10, 25, 50, 100];

/** Where playback starts out. */
export const DEFAULT_PLAYBACK_SPEED = 10;

/**
 * Index of the layer the print clock is in at `time`: the last layer that has started, so a time
 * on a boundary belongs to the layer it begins. Clamped into `layers`.
 *
 * @param {{timeStart: number}[]} layers
 * @param {number} time
 * @returns {number} `0` for no layers
 */
export function layerAt(layers, time) {
  let low = 0;
  let high = layers.length - 1;
  while (low < high) {
    const mid = (low + high + 1) >> 1;
    if (layers[mid].timeStart <= time) low = mid;
    else high = mid - 1;
  }
  return Math.max(low, 0);
}

/** First index in `[from, to)` whose `times[2 * i + offset]` is greater than `value`; `to` if none. */
function upperBound(times, offset, from, to, value) {
  let low = from;
  let high = to;
  while (low < high) {
    const mid = (low + high) >> 1;
    if (times[2 * mid + offset] > value) high = mid;
    else low = mid + 1;
  }
  return low;
}

/**
 * @typedef {Object} ToolpathBuffers
 * @property {import('../bridge/bridge-contract.js').SlicePreviewLayer[]} layers
 * @property {Float32Array} extrusions — {@link EXTRUSION_STRIDE} floats per segment
 * @property {Float32Array} travels — {@link TRAVEL_STRIDE} floats per segment
 * @property {Float32Array} timeline — start/end per segment, layer-relative; extrusions then travels
 */

/**
 * @typedef {Object} Located
 * @property {number} layer — the layer the clock is in
 * @property {number} extrusions — how many extrusions (from the very first) have finished
 * @property {number} travels — how many travels have finished
 * @property {?{index: number, fraction: number}} extrusion — the extrusion being laid down now, and how far along
 * @property {?{index: number, fraction: number}} travel — the travel under way now
 * @property {?number[]} head — `[x, y, z]` of the nozzle tip, `null` when the layer has no moves to place it
 */

/**
 * What the print looks like at `time`: how much of the toolpath has been laid, the move in
 * progress, and where the head is — mid-move along it, else wherever the last move ended (so it
 * rests in place through a tool change or a dwell).
 *
 * @param {ToolpathBuffers} buffers
 * @param {number} time — seconds on the print clock
 * @returns {Located}
 */
export function locate({ layers, extrusions, travels, timeline }, time) {
  const extrusionCount = extrusions.length / EXTRUSION_STRIDE;
  const layer = layerAt(layers, time);
  const local = time - (layers[layer]?.timeStart ?? 0);
  const extrusionFrom = layer > 0 ? layers[layer - 1].extrusionEnd : 0;
  const extrusionTo = layers[layer]?.extrusionEnd ?? 0;
  const travelFrom = layer > 0 ? layers[layer - 1].travelEnd : 0;
  const travelTo = layers[layer]?.travelEnd ?? 0;

  // segments are in time order within a layer, so everything that has ended is a prefix
  const extrusionTimes = timeline; // the travels' pairs follow the extrusions'
  const travelTimes = timeline.subarray(2 * extrusionCount);
  const finishedExtrusions = upperBound(extrusionTimes, 1, extrusionFrom, extrusionTo, local);
  const finishedTravels = upperBound(travelTimes, 1, travelFrom, travelTo, local);

  const active = (times, index, to) => {
    if (index >= to || local < times[2 * index]) return null;
    const start = times[2 * index];
    const end = times[2 * index + 1];
    return { index, fraction: end > start ? (local - start) / (end - start) : 1 };
  };
  const extrusion = active(extrusionTimes, finishedExtrusions, extrusionTo);
  const travel = active(travelTimes, finishedTravels, travelTo);

  return {
    layer,
    extrusions: finishedExtrusions,
    // the travel buffer is drawn from the layer's first travel; `travels` is the end of what has finished
    travels: finishedTravels,
    extrusion,
    travel,
    head: headAt({ extrusions, travels, extrusionTimes, travelTimes }, {
      extrusion, travel, finishedExtrusions, finishedTravels, extrusionFrom, travelFrom, extrusionTo, travelTo,
    }),
  };
}

/** The nozzle tip: along the move in progress, else at the end of the latest finished one, else where the layer starts. */
function headAt({ extrusions, travels, extrusionTimes, travelTimes }, s) {
  const along = (data, stride, index, fraction) => {
    const o = index * stride;
    return [0, 1, 2].map((axis) => data[o + axis] + (data[o + 3 + axis] - data[o + axis]) * fraction);
  };
  if (s.extrusion) return along(extrusions, EXTRUSION_STRIDE, s.extrusion.index, s.extrusion.fraction);
  if (s.travel) return along(travels, TRAVEL_STRIDE, s.travel.index, s.travel.fraction);

  const lastExtrusion = s.finishedExtrusions > s.extrusionFrom ? s.finishedExtrusions - 1 : -1;
  const lastTravel = s.finishedTravels > s.travelFrom ? s.finishedTravels - 1 : -1;
  if (lastExtrusion >= 0 || lastTravel >= 0) {
    const extrusionEnd = lastExtrusion >= 0 ? extrusionTimes[2 * lastExtrusion + 1] : -Infinity;
    const travelEnd = lastTravel >= 0 ? travelTimes[2 * lastTravel + 1] : -Infinity;
    return extrusionEnd >= travelEnd ? along(extrusions, EXTRUSION_STRIDE, lastExtrusion, 1) : along(travels, TRAVEL_STRIDE, lastTravel, 1);
  }

  // the layer has not moved yet: the head waits where its first move starts
  const firstExtrusion = s.extrusionFrom < s.extrusionTo ? s.extrusionFrom : -1;
  const firstTravel = s.travelFrom < s.travelTo ? s.travelFrom : -1;
  if (firstExtrusion < 0 && firstTravel < 0) return null;
  const extrusionStart = firstExtrusion >= 0 ? extrusionTimes[2 * firstExtrusion] : Infinity;
  const travelStart = firstTravel >= 0 ? travelTimes[2 * firstTravel] : Infinity;
  return extrusionStart <= travelStart ? along(extrusions, EXTRUSION_STRIDE, firstExtrusion, 0) : along(travels, TRAVEL_STRIDE, firstTravel, 0);
}

/**
 * The stops playback can jump over: `waits` without the zero-length ones (a heat wait the
 * estimate does not time has nothing to skip).
 *
 * @param {import('../bridge/bridge-contract.js').SlicePreviewWait[]} waits — in time order
 */
export function skippableWaits(waits) {
  return waits.filter((w) => w.end > w.start);
}

/**
 * Steps the print clock.
 *
 * @param {number} time — where the clock is
 * @param {number} seconds — real seconds elapsed
 * @param {number} speed — multiplier
 * @param {{start: number, end: number}[]} stops — what to jump over, from {@link skippableWaits}; pass `[]` to play every stop out in full
 * @param {number} end — the end of the print; the clock stops there
 * @returns {number}
 */
export function advance(time, seconds, speed, stops, end) {
  let position = time;
  let remaining = seconds * speed;
  let index = firstEndingAfter(stops, position);
  while (remaining > 0 && index < stops.length) {
    const stop = stops[index];
    if (stop.start <= position) {
      position = stop.end; // inside a stop: it takes no time
      index++;
      continue;
    }
    const gap = stop.start - position;
    if (remaining <= gap) {
      position += remaining;
      remaining = 0;
      break;
    }
    remaining -= gap;
    position = stop.end;
    index++;
  }
  return Math.min(position + remaining, end);
}

function firstEndingAfter(stops, time) {
  let low = 0;
  let high = stops.length;
  while (low < high) {
    const mid = (low + high) >> 1;
    if (stops[mid].end > time) high = mid;
    else low = mid + 1;
  }
  return low;
}

/** `m:ss`, or `h:mm:ss` from an hour up — the playback clock's readout. */
export function formatClock(seconds) {
  const total = Math.max(0, Math.floor(seconds));
  const s = String(total % 60).padStart(2, '0');
  if (total >= 3600) return `${Math.floor(total / 3600)}:${String(Math.floor((total % 3600) / 60)).padStart(2, '0')}:${s}`;
  return `${Math.floor(total / 60)}:${s}`;
}
