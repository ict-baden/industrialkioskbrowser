// Runs the injection script of the app (InjectionScripts.kt) in a minimal browser-like sandbox: an injection that
// fails must not take the ones after it along.
//
//   node tools/injections/test.mjs
//
// InjectionScriptsTest keeps the script identical to what the app builds.
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import vm from 'node:vm';

const styles = [];
const errors = [];
const sandbox = {
  window: null,
  location: { href: 'https://wms.example.com/pick/1' },
  console: { error: (...args) => errors.push(args.join(' ')) },
  document: {
    readyState: 'loading',
    head: { appendChild: (element) => styles.push(element.textContent) },
    createElement: () => ({ setAttribute: () => {} }),
    addEventListener: () => {},
  },
};
sandbox.window = sandbox;
sandbox.top = sandbox;
vm.createContext(sandbox);
vm.runInContext(readFileSync(new URL('../../app/src/test/resources/injections/broken-and-good.js', import.meta.url), 'utf8'), sandbox);

assert.deepEqual(styles, ['good{}'], 'the good injection applies, with (?i) as the flag i');
assert.equal(sandbox.lastBlock, true, 'the last injection runs as well');
assert.equal(errors.length, 2, 'both broken ones are reported in the console');
assert.match(errors[0], /SyntaxError/);
assert.match(errors[1], /broken script/);
console.log('Injections: a broken one does not stop the others');
