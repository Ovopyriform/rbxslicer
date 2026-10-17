import { playwrightLauncher } from '@web/test-runner-playwright';

export default {
  files: 'test/**/*.test.js',
  browsers: [playwrightLauncher({ product: 'chromium' })],
  nodeResolve: true,
  // Several suites run a real (software-rendered) WebGL scene. At the default of half the cores
  // they starve each other and the timing-sensitive ones (bed-viewport-drag) time out at mocha's
  // 2 s; four pages at a time was stable over repeated runs and costs about a second per run.
  concurrency: 4,
};
