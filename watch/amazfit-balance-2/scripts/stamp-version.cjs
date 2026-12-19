#!/usr/bin/env node
/**
 * Stamps OverBolt Wrist (`watch/amazfit-balance-2/`) version metadata consistently across:
 *   - app.json (`app.version.code` integer & strict X.Y.Z semver `app.version.name`)
 *   - package.json (`version`)
 *   - shared/constants.js (`WATCH_BUILD` export)
 *
 * Uses monotonic environment variables supplied by CI (`OVERBOLT_WATCH_VERSION_CODE`,
 * `OVERBOLT_WATCH_VERSION_NAME`, `OVERBOLT_WATCH_DISPLAY_NAME`, `OVERBOLT_BUILD_UTC`) so
 * every push produces a newer Zepp OS `.zpk`/`.zab` that Amazfit Balance 2 & OverBolt OS
 * recognize immediately.
 */
const fs = require('fs');
const path = require('path');

const zeppDir = path.resolve(__dirname, '..');
const appJsonPath = path.join(zeppDir, 'app.json');
const pkgJsonPath = path.join(zeppDir, 'package.json');
const constantsPath = path.join(zeppDir, 'shared/constants.js');

const appJson = JSON.parse(fs.readFileSync(appJsonPath, 'utf8'));
const pkgJson = JSON.parse(fs.readFileSync(pkgJsonPath, 'utf8'));

const envCode = Number.parseInt(process.env.OVERBOLT_WATCH_VERSION_CODE || '', 10);
const envSemverRaw = (process.env.OVERBOLT_WATCH_VERSION_NAME || '').trim();
const envDisplayRaw = (process.env.OVERBOLT_WATCH_DISPLAY_NAME || '').trim();
const envBuiltUtc = (process.env.OVERBOLT_BUILD_UTC || '').trim();

const semverMatch = envSemverRaw.match(/(\d+\.\d+\.\d+)/);
const targetCode = Number.isFinite(envCode) && envCode > 0 ? envCode : Number(appJson.app?.version?.code || 2000);
const targetSemver = semverMatch ? semverMatch[1] : String(appJson.app?.version?.name || '2.2.0');
const targetDisplay = envDisplayRaw || targetSemver;
const targetBuiltUtc = envBuiltUtc || 'local';

appJson.app = appJson.app || {};
appJson.app.version = {
  code: targetCode,
  name: targetSemver,
};
fs.writeFileSync(appJsonPath, JSON.stringify(appJson, null, 2) + '\n', 'utf8');

pkgJson.version = targetSemver;
fs.writeFileSync(pkgJsonPath, JSON.stringify(pkgJson, null, 2) + '\n', 'utf8');

const esc = (s) => String(s).replace(/\\/g, '\\\\').replace(/'/g, "\\'");
const watchBuildBlock = [
  'export const WATCH_BUILD = {',
  `  VERSION_CODE: ${targetCode},`,
  `  VERSION_NAME: '${esc(targetSemver)}',`,
  `  DISPLAY_NAME: '${esc(targetDisplay)}',`,
  `  BUILT_AT_UTC: '${esc(targetBuiltUtc)}'`,
  '}',
].join('\n');

let constantsSrc = fs.readFileSync(constantsPath, 'utf8');
const blockRegex = /export const WATCH_BUILD = \{[\s\S]*?\n\}/m;
if (blockRegex.test(constantsSrc)) {
  constantsSrc = constantsSrc.replace(blockRegex, watchBuildBlock);
} else {
  constantsSrc = constantsSrc.trimEnd() + '\n\n' + watchBuildBlock + '\n';
}
fs.writeFileSync(constantsPath, constantsSrc, 'utf8');

console.log(
  `Stamped OverBolt Wrist version: code=${targetCode}, semver=${targetSemver}, display=${targetDisplay}, utc=${targetBuiltUtc}`
);
