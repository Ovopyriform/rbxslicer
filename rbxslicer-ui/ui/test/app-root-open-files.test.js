/**
 * app-root: files the OS asked the app to open (`window.__appBridge.onOpenFiles`, bridge v53) —
 * a double-click on an associated file, "Open with", a second launch. Projects and model libraries
 * open through the shell by type; the other associated types have no import path and must say so
 * rather than be silently ignored; and nothing pushed before the page is ready may be lost.
 *
 * The shell's open methods are stubbed on its prototype: their dialogs-versus-path behaviour is
 * covered in app-shell.test.js, so this is only the routing.
 *
 * Run: cd ui && npm test
 */

import { html, fixture, expect, waitUntil } from '@open-wc/testing';

window.javaCall = ({ request, onSuccess }) => {
  const { command } = JSON.parse(request);
  if (command === 'handshake') onSuccess(JSON.stringify({ ok: true, javaVersion: 53, platform: 'mac' }));
  else if (command === 'getTitleBar') onSuccess(JSON.stringify({ supported: false }));
  else onSuccess('{}');
};

import '../src/components/app-root.js';
import '../src/components/app-shell.js';

describe('app-root open files', () => {
  const shellProto = customElements.get('app-shell').prototype;
  const original = { openProject: shellProto.openProject, openLibrary: shellProto.openLibrary };
  let opened;

  beforeEach(() => {
    opened = [];
    shellProto.openProject = async function (action, path) { opened.push(['project', action, path]); };
    shellProto.openLibrary = async function (action, path) { opened.push(['library', action, path]); };
  });

  afterEach(() => {
    shellProto.openProject = original.openProject;
    shellProto.openLibrary = original.openLibrary;
  });

  const notice = (el) => el.shadowRoot.querySelector('file-notice-dialog').shadowRoot;

  it('opens a .rbxproj as a project and a .rbxmlib as a library, by the path it was given', async () => {
    await fixture(html`<app-root></app-root>`);

    window.__appBridge.onOpenFiles(['/home/me/bracket.rbxproj', '/home/me/mine.rbxmlib']);
    await waitUntil(() => opened.length === 2);

    expect(opened).to.deep.equal([
      ['project', 'open', '/home/me/bracket.rbxproj'],
      ['library', 'open', '/home/me/mine.rbxmlib'],
    ]);
  });

  it('matches the extension case-insensitively', async () => {
    await fixture(html`<app-root></app-root>`);

    window.__appBridge.onOpenFiles(['/home/me/BRACKET.RBXPROJ']);
    await waitUntil(() => opened.length === 1);

    expect(opened[0][0]).to.equal('project');
  });

  it('a file pushed straight after mount (before the handshake settles) is not lost', async () => {
    const el = document.createElement('app-root');
    document.body.append(el);
    try {
      window.__appBridge.onOpenFiles(['/home/me/early.rbxproj']);
      await waitUntil(() => opened.length === 1);
      expect(opened[0][2]).to.equal('/home/me/early.rbxproj');
    } finally {
      el.remove();
    }
  });

  it('says plainly that an associated definition file cannot be imported yet, naming it', async () => {
    const el = await fixture(html`<app-root></app-root>`);

    window.__appBridge.onOpenFiles(['/home/me/materials/PETG-red.rbxmaterial']);
    await waitUntil(() => el._fileNotices.length === 1);
    await el.updateComplete;

    const text = notice(el).textContent;
    expect(text).to.include("Can't open this file yet");
    expect(text).to.include('PETG-red.rbxmaterial');
    expect(text).to.include('material');
    expect(text).to.not.include('/home/me/materials'); // the name, not the whole path
    expect(opened).to.be.empty;
  });

  it('names the file by its last segment for a Windows path too', async () => {
    const el = await fixture(html`<app-root></app-root>`);

    window.__appBridge.onOpenFiles(['C:\\Users\\me\\heads\\dual.rbxprinthead']);
    await waitUntil(() => el._fileNotices.length === 1);

    expect(el._fileNotices[0].message).to.include('dual.rbxprinthead');
    expect(el._fileNotices[0].message).to.not.include('C:');
    expect(el._fileNotices[0].message).to.include('print head definition');
  });

  it('OK dismisses the notice', async () => {
    const el = await fixture(html`<app-root></app-root>`);
    window.__appBridge.onOpenFiles(['/home/me/x.rbxprinter']);
    await waitUntil(() => el._fileNotices.length === 1);
    await el.updateComplete;

    notice(el).querySelector('rbx-button').click();
    await el.updateComplete;

    expect(el._fileNotices).to.be.empty;
  });
});
