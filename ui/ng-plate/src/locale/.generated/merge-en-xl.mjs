// Local helper (gitignored): rebuild src/locale/messages.en-US.xlf from the freshly
// extracted source catalog, reusing existing targets by message id and filling new ids.
import { readFileSync, writeFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const here = dirname(fileURLToPath(import.meta.url));
const generatedFile = join(here, 'messages.xlf');
const enFile = join(here, '..', 'messages.en-US.xlf');

const NEW_TARGETS = {
  headerUnreadCount: '{VAR_PLURAL, plural, =0 {No unread} one {# unread} other {# unread}}',
  localeSwitchLabel: 'Switch language',
  'route.dashboard.welcome': 'Welcome',
  error403: 'Sorry, you do not have permission to access this page',
  error404: 'Sorry, the page you were looking for was not found',
  error512: 'Sorry, your request was blocked by the server',
  error500: 'Sorry, the server encountered an internal error',
  errorTitle: 'Oops… You just found an error page',
  errorBackHome: 'Take me home',
  'route.error.403': '403 · Forbidden',
  'route.error.404': '404 · Not found',
  'route.error.500': '500 · Server error',
  'route.error.512': 'Request blocked',
  'route.examples.transfer': 'Transfer example',
  'route.examples.dataTable': 'Data table example',
  'route.examples.themes': 'Theme showcase',
  'route.examples.saas': 'Aether · Tech SaaS theme',
  'route.examples.commerce': 'Maison · Lifestyle commerce theme',
  'route.examples.studio': 'Atelier · Creative portfolio theme',
  'route.examples.finance': 'Meridian · Finance business theme',
  'route.passport.lock': 'Lock screen',
  'route.passport.login': 'Sign in',
  'route.platform': 'Platform management',
  'route.platform.welcome': 'Platform overview',
  'route.platform.users': 'User management',
  'route.platform.tenant': 'Tenant management',
  'route.platform.roles': 'Role management',
  'route.platform.menus': 'Menu management',
};

const UNIT = /<trans-unit id="([^"]+)"[\s\S]*?<\/trans-unit>/g;
const TARGET = /<target>([\s\S]*?)<\/target>/;

const escapeXml = (value) =>
  value.replaceAll('&', '&amp;').replaceAll('<', '&lt;').replaceAll('>', '&gt;');

const previous = readFileSync(enFile, 'utf8');
const previousTargets = new Map();
for (const match of previous.matchAll(UNIT)) {
  const target = TARGET.exec(match[0]);
  if (!target) continue;
  previousTargets.set(match[1], target[1]);
}

const generated = readFileSync(generatedFile, 'utf8');
const missing = [];
const used = new Set();
let unitCount = 0;

const body = generated.replace(UNIT, (unit) => {
  const id = /<trans-unit id="([^"]+)"/.exec(unit)[1];
  const target = previousTargets.get(id) ?? (NEW_TARGETS[id] && escapeXml(NEW_TARGETS[id]));
  if (!target) {
    missing.push(id);
    return unit;
  }
  used.add(id);
  unitCount += 1;
  return unit.replace('</source>', `</source>\n        <target>${target}</target>`);
});

const obsolete = [...previousTargets.keys()].filter((id) => !used.has(id));
const output = body.replace(
  '<file source-language="zh-Hans" datatype="plaintext" original="ng2.template">',
  '<file source-language="zh-Hans" target-language="en-US" datatype="plaintext" original="ng2.template">',
);

writeFileSync(enFile, output, 'utf8');

console.log(`units=${unitCount} missing=${missing.length} obsolete=${obsolete.length}`);
if (missing.length) console.log('MISSING', missing.join(', '));
if (obsolete.length) console.log('OBSOLETE', obsolete.join(', '));
if (missing.length) process.exitCode = 1;
