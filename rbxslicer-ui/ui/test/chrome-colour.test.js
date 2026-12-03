import { expect } from '@open-wc/testing';
import { watchChromeColour } from '../src/state/theme.js';

describe('watchChromeColour', () => {
  const style = document.createElement('style');
  style.textContent = 'body { --surface-3: #ECEAE2; } body.dark { --surface-3: #353532; }';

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
});
