/**
 * Settings > Information page tests (Rule TE-1): the Libraries card names what ships with the app
 * and labels each repository link by where it is hosted, not a generic "Repository". The bridge is
 * mocked via window.javaCall (Rule TE-2).
 *
 * Run: cd ui && npm test
 */

import { html, fixture, expect, aTimeout } from '@open-wc/testing';
import '../src/components/settings-mode.js';

let calls;

beforeEach(() => {
  calls = [];
  window.javaCall = ({ request, onSuccess }) => {
    const msg = JSON.parse(request);
    calls.push(msg);
    onSuccess(msg.command === 'getLibraryPreferences' ? '[]' : '{}');
  };
});
afterEach(() => { delete window.javaCall; });

async function openInformation() {
  const el = await fixture(html`<settings-mode initialPage="information"></settings-mode>`);
  await aTimeout(20);
  await el.updateComplete;
  return el;
}

const links = (el) => [...el.shadowRoot.querySelectorAll('settings-section[title="Libraries"] a.link')];

describe('settings-mode — Information page libraries', () => {

  it('labels repository links by their host, never a generic "Repository"', async () => {
    const texts = links(await openInformation()).map((a) => a.textContent.trim());
    expect(texts).to.include('GitHub');
    expect(texts).to.not.include('Repository');
  });

  it('lists direct dependencies only, not what CuraEngine or JBR pull in', async () => {
    const el = await openInformation();
    const rows = [...el.shadowRoot.querySelectorAll('settings-section[title="Libraries"] settings-row')]
      .map((r) => r.getAttribute('label'));
    expect(rows).to.include.members(['CuraEngine', 'JetBrains Runtime (JBR)', 'JSch (mwiede fork)']);
    expect(rows).to.not.include.members(['libArcus', 'Clipper', 'oneTBB', 'JCEF (Java Chromium Embedded Framework)']);
  });
});

describe('settings-mode — Information page About card', () => {

  it('describes rbxslicer before the version and resource links', async () => {
    const el = await openInformation();
    const about = el.shadowRoot.querySelector('settings-section[title="About"]');
    const description = about.querySelector('.about-description');
    const version = about.querySelector('settings-row[label="Version"]');
    const resources = about.querySelector('settings-row[label="Resources"]');

    expect(description.textContent).to.contain('ground-up reimplementation');
    const before = (a, b) => Boolean(a.compareDocumentPosition(b) & Node.DOCUMENT_POSITION_FOLLOWING);
    expect(before(description, version)).to.equal(true);
    expect(before(description, resources)).to.equal(true);
  });

  it('opens each resource link in the system browser at its place on GitHub', async () => {
    const el = await openInformation();
    const resources = el.shadowRoot.querySelector('settings-row[label="Resources"]');
    for (const a of resources.querySelectorAll('a.link')) a.click();

    const repo = 'https://github.com/Ovopyriform/rbxslicer';
    expect(calls.filter((c) => c.command === 'openExternalUrl').map((c) => c.url))
      .to.deep.equal([`${repo}/blob/master/README.md`, repo, `${repo}/issues`]);
  });
});
