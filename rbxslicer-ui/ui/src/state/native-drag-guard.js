/**
 * Stops the browser's own drag-and-drop, which a desktop app never wants: dragging an image, a link
 * or selected text would otherwise lift a ghost copy of it off the UI. rbxslicer's own drag gestures
 * (bed viewport, sliders, scrubbers, dials) use pointer events, which this does not touch.
 * `dragstart` is composed, so one document listener covers every shadow root.
 */
const cancel = (e) => e.preventDefault();

/** Safe to call more than once: the same listener is only ever registered once. */
export function installNativeDragGuard() {
  document.addEventListener('dragstart', cancel, true);
}
