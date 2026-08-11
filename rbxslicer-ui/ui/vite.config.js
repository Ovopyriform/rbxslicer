import { defineConfig } from 'vite';

/**
 * Vite configuration.
 *
 * Rule D-4: base must be './' so all asset paths are relative.
 *   Absolute paths break when served from the custom app://ui/ scheme.
 *
 * Rule D-1: build output goes to src/main/resources/ui/ so Maven
 *   embeds the assets in the JAR at classpath /ui/.
 *
 * Dev: `npm run dev` starts the Vite dev server on http://localhost:5173
 *   Pass -Ddev.ui.url=http://localhost:5173 to the JVM to load from there
 *   instead of the JAR (Rule D-2 / Rule J-4).
 */
export default defineConfig({
  base: './',
  build: {
    outDir: '../src/main/resources/ui',
    emptyOutDir: true,
    sourcemap: true,
  },
  server: {
    port: 5173,
  },
});
