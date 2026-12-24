// Runs the script that types a scan into the focused field (ScanScripts.kt) in a real Chrome: number and email fields
// do not tell their selection, and neither the unit tests nor a DOM imitation would notice what that leads to.
//
//   node tools/scan-scripts/test.mjs
//
// Needs Chrome, Chromium or Edge; CHROME=<path> names one that is not found by itself.
import assert from 'node:assert/strict';
import { spawnSync } from 'node:child_process';
import { existsSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { pathToFileURL } from 'node:url';

const source = readFileSync(new URL('../../app/src/main/java/de/ictbaden/industrialkioskbrowser/web/ScanScripts.kt', import.meta.url), 'utf8');
const start = source.indexOf('"""(function (scan, inject, dispatch, mark)');
const end = source.indexOf('})(${scanPayload(scan)}', start);
assert.ok(start > 0 && end > start, 'the script is where this test looks for it');
const constant = (name) => source.match(new RegExp(`const val ${name} = "([^"]+)"`))[1];
const script = `${source.slice(start + 3, end)}})`
  .replaceAll(/\$(SCAN_EVENT|BUSY_FLAG|LAST_INSERT)/g, (_, name) => constant(name));
assert.ok(!/\$[A-Z{]/.test(script), 'no placeholder is left');

/** Runs in the page: every step returns the result word and the value of the field. */
function page(deliver) {
  const root = document.getElementById('fields');
  const field = (type, value, parent = root) => {
    const input = parent.ownerDocument.createElement('input');
    input.type = type;
    parent.append(input);
    input.value = value;
    input.focus();
    return input;
  };
  const scan = (data) => deliver({ data }, true, true, true);
  const out = { language: navigator.language };
  // [type, content, scan]: everything selected, then only the caret in the field.
  for (const [type, content, data] of [
    ['text', '12345', '67890'],
    ['number', '12345', '67890'],
    ['number', '12.5', '7'],
    ['number', '5', '12.5'],
    ['number', '5', 'LOC-12'],
    ['email', 'a@b.de', 'c@d.de'],
    ['number', '', '67890'],
  ]) {
    const key = `${type} ${content || '(empty)'} + ${data}`;
    const selected = field(type, content);
    selected.select();
    const events = [];
    for (const name of ['input', 'change']) selected.addEventListener(name, () => events.push(`${name}:${selected.value}`));
    out[`${key}, selected`] = [scan(data), selected.value, events.join(' ')];
    selected.remove();
    out[`${key}, caret`] = ((input) => [scan(data), input.value])(field(type, content));
  }
  // The page keeps the value and selects it after sending: the next scan replaces it. Without the selection it waits.
  for (const [type, first, second] of [['text', '111', '222'], ['number', '111', '222'], ['number', '1.5', '2.5'], ['email', 'a@b.de', 'c@d.de']]) {
    const input = field(type, '');
    const steps = [scan(first), scan(second)];
    input.select();
    out[`${type} ${first} then ${second}`] = [...steps, scan(second), input.value];
  }
  const shadow = document.createElement('div');
  root.append(shadow);
  const inShadow = field('number', '12345', shadow.attachShadow({ mode: 'open' }));
  inShadow.select();
  out['number in a shadow root'] = [scan('67890'), inShadow.value];
  const frame = document.createElement('iframe');
  root.append(frame);
  const inFrame = field('number', '12345', frame.contentDocument.body);
  inFrame.select();
  out['number in a frame'] = [scan('67890'), inFrame.value];
  document.getElementById('result').textContent = JSON.stringify(out);
}

const chrome = [
  process.env.CHROME,
  ...(process.platform === 'win32'
    ? [process.env.ProgramFiles, process.env['ProgramFiles(x86)']].flatMap((dir) => [`${dir}\\Google\\Chrome\\Application\\chrome.exe`, `${dir}\\Microsoft\\Edge\\Application\\msedge.exe`])
    : ['/usr/bin/google-chrome', '/usr/bin/chromium', '/usr/bin/chromium-browser', '/Applications/Google Chrome.app/Contents/MacOS/Google Chrome']),
].find((path) => path && existsSync(path));
assert.ok(chrome, 'Chrome not found, set CHROME=<path>');

const dir = mkdtempSync(join(tmpdir(), 'scan-scripts-'));
try {
  const file = join(dir, 'test.html');
  writeFileSync(file, `<!doctype html><meta charset="utf-8"><body><div id="fields"></div><pre id="result"></pre><script>(${page})(${script})</script>`);
  // A number field shows its value in the language of the browser: 12,5 in German.
  for (const language of ['en-US', 'de-DE']) {
    const run = spawnSync(chrome, [
      '--headless=new', '--disable-gpu', '--no-first-run', `--lang=${language}`, `--accept-lang=${language}`,
      `--user-data-dir=${join(dir, language)}`, ...(process.env.CI ? ['--no-sandbox'] : []), '--dump-dom', pathToFileURL(file).href,
    ], { encoding: 'utf8', timeout: 60_000, env: { ...process.env, LANGUAGE: language.replace('-', '_') } });
    const text = run.stdout?.match(/<pre id="result">(.+?)<\/pre>/s)?.[1];
    assert.ok(text, `no result from Chrome: ${run.error ?? ''} ${run.stderr}`);
    const { language: shown, ...results } = JSON.parse(text.replaceAll('&gt;', '>').replaceAll('&lt;', '<').replaceAll('&amp;', '&'));
    assert.deepEqual(results, {
      'text 12345 + 67890, selected': ['inserted', '67890', 'input:67890 change:67890'],
      'text 12345 + 67890, caret': ['inserted', '1234567890'],
      'number 12345 + 67890, selected': ['inserted', '67890', 'input:67890 change:67890'],
      'number 12345 + 67890, caret': ['inserted', '1234567890'],
      'number 12.5 + 7, selected': ['inserted', '7', 'input:7 change:7'],
      'number 12.5 + 7, caret': ['inserted', '12.57'],
      'number 5 + 12.5, selected': ['inserted', '12.5', 'input:12.5 change:12.5'],
      'number 5 + 12.5, caret': ['inserted', '512.5'],
      // No number: the field ends up empty, never with the digits that happen to be in the code.
      'number 5 + LOC-12, selected': ['inserted', '', 'input: change:'],
      'number 5 + LOC-12, caret': ['inserted', ''],
      'email a@b.de + c@d.de, selected': ['inserted', 'c@d.de', 'input:c@d.de change:c@d.de'],
      'email a@b.de + c@d.de, caret': ['inserted', 'a@b.dec@d.de'],
      'number (empty) + 67890, selected': ['inserted', '67890', 'input:67890 change:67890'],
      'number (empty) + 67890, caret': ['inserted', '67890'],
      'text 111 then 222': ['inserted', 'pending', 'inserted', '222'],
      'number 111 then 222': ['inserted', 'pending', 'inserted', '222'],
      'number 1.5 then 2.5': ['inserted', 'pending', 'inserted', '2.5'],
      'email a@b.de then c@d.de': ['inserted', 'pending', 'inserted', 'c@d.de'],
      'number in a shadow root': ['inserted', '67890'],
      'number in a frame': ['inserted', '67890'],
    }, `browser language ${shown}`);
    console.log(`Scan script (${shown}): a scan replaces selected text in text, number and email fields`);
  }
} finally {
  rmSync(dir, { recursive: true, force: true, maxRetries: 10, retryDelay: 200 });
}
