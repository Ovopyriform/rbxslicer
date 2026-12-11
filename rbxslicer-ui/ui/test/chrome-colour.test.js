import { expect } from '@open-wc/testing';
import { watchChromeColour } from '../src/state/theme.js';

describe('watchChromeColour', () => {
  const style = document.createElement('style');
  style.textContent = `
    body {
      --surface-2: #F7F5EE; --surface-3: #ECEAE2; --surface-4: #E2E0D6;
      --border: rgba(0, 0, 0, 0.08);
      --text: #1A1A1A; --text-2: #5F5E5A; --text-3: #888780; --brand: #D85A30;
      --font-ui: "Segoe UI", system-ui, sans-serif;
    }
    body.dark {
      --surface-2: #2C2C29; --surface-3: #353532; --surface-4: #44443F;
      --border: rgba(255, 255, 255, 0.08);
      --text: #F0EEE8; --text-2: #B4B2A9; --text-3: #88857D; --brand: #E66A40;
    }`;

  before(() => document.head.append(style));
  after(() => {
    style.remove();
    document.body.classList.remove('dark');
  });

  it('reports the chrome colour at once and again when the theme changes, until stopped', async () => {
    const seen = [];
    const stop = watchChromeColour((colour) => seen.push(colour));
    document.body.classList.add('dark');
    await Promise.resolve();
    stop();
    document.body.classList.remove('dark');
    await Promise.resolve();
    expect(seen).to.deep.equal(['#ECEAE2', '#353532']);
  });

  it('reports every token the shell paints its menus with, as #RRGGBB, and the UI font', () => {
    let palette;
    watchChromeColour((_, p) => { palette = p; })();
    expect(palette).to.deep.equal({
      surface3: '#ECEAE2', surface4: '#E2E0D6', text: '#1A1A1A', text2: '#5F5E5A', brand: '#D85A30',
      surface2: '#F7F5EE',
      // rgba(0, 0, 0, 0.08) flattened over #F7F5EE
      border: '#E3E1DB',
      text3: '#888780',
      font: '"Segoe UI", system-ui, sans-serif',
    });
  });

  it('flattens the dark theme border over the dark panel', async () => {
    document.body.classList.add('dark');
    let palette;
    watchChromeColour((_, p) => { palette = p; })();
    document.body.classList.remove('dark');
    // rgba(255, 255, 255, 0.08) over #2C2C29
    expect(palette.border).to.equal('#3D3D3A');
    expect(palette.surface2).to.equal('#2C2C29');
  });
});
