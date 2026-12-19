#!/usr/bin/env node
/**
 * OverBolt Wrist — Amazfit Balance 2 `zeus preview` QR Code & Artifact Generator
 *
 * Fixes the "Download failed. (404)" error in the Zepp App 10.8+ Developer Mode scanner:
 * 1. Inspects all `.zpk` bundles inside the compiled `.zab` and selects the Amazfit Balance 2
 *    bundle (`deviceSources: 9568512, 9568513, 9568515`).
 * 2. Patches `device.zip -> app.json` so `packageInfo.mode = "preview"` (required by Zepp App 10.8+
 *    when installing via `zpkd1://` QR codes).
 * 3. Optionally publishes the patched `OverBoltWrist-Balance2-zpk.zip` to a direct unauthenticated
 *    HTTPS binary endpoint (`HTTP 200 OK`, `application/zip`, verified with `okhttp/4.12.0` for
 *    `PK\x03\x04` magic bytes) unless `SKIP_PUBLIC_MIRROR=1` is set.
 * 4. Generates a 100% Offline Local Phone Bridge QR
 *    (`zpkd1://127.0.0.1:8765/OverBoltWrist-Balance2-zpk.zip`) and copies the `.zpk.zip` directly
 *    into `../../app/src/main/assets/` so the OverBolt OS Android APK serves the package locally
 *    on the phone with zero internet dependency and zero 404 errors.
 */
const fs = require('fs');
const path = require('path');
const zlib = require('zlib');
const { execSync } = require('child_process');

function resolveFromZeusOrLocal(modPath) {
  const candidates = [
    modPath,
    path.resolve(__dirname, '../node_modules', modPath),
    path.resolve(__dirname, '../../node_modules', modPath),
  ];

  if (process.env.NODE_PATH) {
    for (const p of process.env.NODE_PATH.split(path.delimiter).filter(Boolean)) {
      candidates.push(path.join(p, modPath));
      candidates.push(path.join(p, '@zeppos/zeus-cli/node_modules', modPath));
    }
  }

  try {
    const globalRoot = execSync('npm root -g', {
      encoding: 'utf8',
      stdio: ['ignore', 'pipe', 'ignore'],
    }).trim();
    if (globalRoot) {
      candidates.push(path.join(globalRoot, modPath));
      candidates.push(path.join(globalRoot, '@zeppos/zeus-cli/node_modules', modPath));
    }
  } catch (_) {}

  const npmCacheRoot = path.join(process.env.HOME || '/root', '.npm/_npx');
  if (fs.existsSync(npmCacheRoot)) {
    for (const dir of fs.readdirSync(npmCacheRoot)) {
      candidates.push(path.join(npmCacheRoot, dir, 'node_modules', modPath));
      candidates.push(path.join(npmCacheRoot, dir, 'node_modules/@zeppos/zeus-cli/node_modules', modPath));
    }
  }

  for (const c of candidates) {
    try {
      return require(c);
    } catch (_) {}
  }
  throw new Error(`Cannot resolve module: ${modPath}. Run 'npm install' inside watch/amazfit-balance-2.`);
}

const QRCode = resolveFromZeusOrLocal('qrcode-terminal/vendor/QRCode');
const QRErrorCorrectLevel = resolveFromZeusOrLocal('qrcode-terminal/vendor/QRCode/QRErrorCorrectLevel');
const qrcodeTerminal = resolveFromZeusOrLocal('qrcode-terminal');
const JSZip = resolveFromZeusOrLocal('jszip');

async function extractAndPatchBalance2PreviewZpk(zabBuffer) {
  const zabZip = await JSZip.loadAsync(zabBuffer);
  const zpkNames = Object.keys(zabZip.files).filter((f) => !f.endsWith('/') && f.endsWith('.zpk'));
  if (zpkNames.length === 0) {
    throw new Error('No .zpk device package found inside .zab');
  }

  let selectedZpkName = zpkNames[0];
  let selectedZpkZip = null;
  let selectedAppJson = null;
  const allTargetsSummary = [];

  for (const name of zpkNames) {
    const rawZpkBuf = await zabZip.file(name).async('nodebuffer');
    const zpkZip = await JSZip.loadAsync(rawZpkBuf);
    const deviceZipEntry = zpkZip.file('device.zip');
    if (!deviceZipEntry) continue;
    const deviceZip = await JSZip.loadAsync(await deviceZipEntry.async('nodebuffer'));
    const appJsonEntry = deviceZip.file('app.json');
    if (!appJsonEntry) continue;
    const appJson = JSON.parse(await appJsonEntry.async('string'));
    const sources = (appJson.platforms || []).map((p) => Number(p.deviceSource));
    allTargetsSummary.push({
      fileName: name,
      designWidth: appJson.designWidth || 480,
      deviceSources: sources,
    });

    // Prefer the .zpk that explicitly contains Amazfit Balance 2 (9568512 / 9568513 / 9568515)
    if (sources.includes(9568512) || sources.includes(9568513) || sources.includes(9568515) || !selectedZpkZip) {
      selectedZpkName = name;
      selectedZpkZip = zpkZip;
      selectedAppJson = appJson;
    }
  }

  if (!selectedZpkZip || !selectedAppJson) {
    throw new Error('Could not find a valid device.zip/app.json inside compiled .zpk');
  }

  // Patch device.zip -> app.json to packageInfo.mode = "preview" so Zepp App 10.8+ accepts QR install
  const deviceZipBuf = await selectedZpkZip.file('device.zip').async('nodebuffer');
  const deviceZip = await JSZip.loadAsync(deviceZipBuf);
  selectedAppJson.packageInfo = {
    ...(selectedAppJson.packageInfo || {}),
    mode: 'preview',
    timeStamp: Math.floor(Date.now() / 1000),
    expiredTime: 604800,
  };
  deviceZip.file('app.json', JSON.stringify(selectedAppJson));

  const patchedDeviceZipBuf = await deviceZip.generateAsync({
    type: 'nodebuffer',
    compression: 'DEFLATE',
    compressionOptions: { level: 6 },
  });
  selectedZpkZip.file('device.zip', patchedDeviceZipBuf);

  const patchedZpkBuffer = await selectedZpkZip.generateAsync({
    type: 'nodebuffer',
    compression: 'DEFLATE',
    compressionOptions: { level: 6 },
  });

  return {
    fileName: selectedZpkName,
    content: patchedZpkBuffer,
    platforms: selectedAppJson.platforms || [],
    packageInfo: selectedAppJson.packageInfo,
    allTargetsSummary,
  };
}

function verifyDownloadableZipWithOkHttp(urlStr, expectedMinBytes = 4096) {
  const tmpOut = path.join('/tmp', `verify_overbolt_zpk_${process.pid}_${Date.now()}.zip`);
  try {
    const code = execSync(
      `curl -s -L -A "okhttp/4.12.0" -o "${tmpOut}" -w "%{http_code}" --max-time 25 "${urlStr}"`,
      { encoding: 'utf8', stdio: ['ignore', 'pipe', 'ignore'] }
    ).trim();
    if (code !== '200' || !fs.existsSync(tmpOut)) return false;
    const buf = fs.readFileSync(tmpOut);
    // Must be a genuine binary ZIP archive (PK\x03\x04 magic header), never an HTML interstitial page
    return (
      buf.length >= expectedMinBytes &&
      buf[0] === 0x50 &&
      buf[1] === 0x4b &&
      buf[2] === 0x03 &&
      buf[3] === 0x04
    );
  } catch (_) {
    return false;
  } finally {
    try {
      if (fs.existsSync(tmpOut)) fs.unlinkSync(tmpOut);
    } catch (_) {}
  }
}

async function uploadPublicZpkMirror(zpkZipPath, zpkBuffer) {
  if (process.env.SKIP_PUBLIC_MIRROR === '1') {
    return null;
  }

  // 1. Primary direct binary ZIP host (put.icu): returns HTTP 200 OK + application/zip
  //    directly to Android OkHttp/Dalvik with zero HTML interstitials.
  try {
    const putJsonRaw = execSync(
      `curl -s --max-time 30 -X PUT -H "Accept: application/json" -H "Linx-Expiry: 0" --data-binary @"${zpkZipPath}" "https://put.icu/upload/"`,
      { encoding: 'utf8', stdio: ['ignore', 'pipe', 'ignore'] }
    ).trim();
    if (putJsonRaw.startsWith('{')) {
      const parsed = JSON.parse(putJsonRaw);
      const directUrl = parsed.direct_url || (parsed.filename ? `https://put.icu/s/${parsed.filename}` : null);
      if (directUrl && verifyDownloadableZipWithOkHttp(directUrl, zpkBuffer.length)) {
        return directUrl.replace(/^https?:\/\//i, 'zpkd1://');
      }
    }
  } catch (_) {}

  // 2. Fallback: Filebin direct binary check
  try {
    const binId = `overboltwrist${Date.now().toString(36)}${Math.random().toString(36).slice(2, 6)}`;
    const targetUrl = `https://filebin.net/${binId}/OverBoltWrist-Balance2-zpk.zip`;
    const status = execSync(
      `curl -s -o /dev/null -w "%{http_code}" --max-time 30 -X POST -H "Content-Type: application/octet-stream" --data-binary @"${zpkZipPath}" "${targetUrl}"`,
      { encoding: 'utf8', stdio: ['ignore', 'pipe', 'ignore'] }
    ).trim();
    if (status === '201' || status === '200') {
      if (verifyDownloadableZipWithOkHttp(targetUrl, zpkBuffer.length)) {
        return `zpkd1://filebin.net/${binId}/OverBoltWrist-Balance2-zpk.zip`;
      }
    }
  } catch (_) {}

  return null;
}

function buildQrMatrix(text) {
  const qr = new QRCode(-1, QRErrorCorrectLevel.M);
  qr.addData(text);
  qr.make();
  return qr.modules;
}

function renderQrSvg(modules, quietZone = 4, scale = 12) {
  const count = modules.length;
  const total = (count + quietZone * 2) * scale;
  let paths = '';
  for (let r = 0; r < count; r++) {
    for (let c = 0; c < count; c++) {
      if (modules[r][c]) {
        const x = (c + quietZone) * scale;
        const y = (r + quietZone) * scale;
        paths += `M${x},${y}h${scale}v${scale}h-${scale}z`;
      }
    }
  }
  return [
    `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 ${total} ${total}" width="${total}" height="${total}" shape-rendering="crispEdges">`,
    `<rect width="100%" height="100%" fill="#ffffff"/>`,
    `<path d="${paths}" fill="#090d16"/>`,
    `</svg>`,
  ].join('');
}

function crc32(buf) {
  let c = 0xffffffff;
  for (let i = 0; i < buf.length; i++) {
    c ^= buf[i];
    for (let k = 0; k < 8; k++) {
      c = c & 1 ? 0xedb88320 ^ (c >>> 1) : c >>> 1;
    }
  }
  return (c ^ 0xffffffff) >>> 0;
}

function pngChunk(type, data) {
  const len = Buffer.alloc(4);
  len.writeUInt32BE(data.length, 0);
  const typeBuf = Buffer.from(type, 'ascii');
  const crcBuf = Buffer.alloc(4);
  crcBuf.writeUInt32BE(crc32(Buffer.concat([typeBuf, data])), 0);
  return Buffer.concat([len, typeBuf, data, crcBuf]);
}

function renderQrPngBuffer(modules, quietZone = 4, scale = 14) {
  const count = modules.length;
  const size = (count + quietZone * 2) * scale;

  const ihdr = Buffer.alloc(13);
  ihdr.writeUInt32BE(size, 0);
  ihdr.writeUInt32BE(size, 4);
  ihdr[8] = 8;
  ihdr[9] = 2;
  ihdr[10] = 0;
  ihdr[11] = 0;
  ihdr[12] = 0;

  const rowStride = 1 + size * 3;
  const raw = Buffer.alloc(size * rowStride);

  for (let y = 0; y < size; y++) {
    const rowStart = y * rowStride;
    raw[rowStart] = 0;
    const qrRow = Math.floor(y / scale) - quietZone;
    for (let x = 0; x < size; x++) {
      const qrCol = Math.floor(x / scale) - quietZone;
      const isDark =
        qrRow >= 0 && qrRow < count && qrCol >= 0 && qrCol < count && Boolean(modules[qrRow][qrCol]);
      const px = rowStart + 1 + x * 3;
      if (isDark) {
        raw[px] = 9;
        raw[px + 1] = 13;
        raw[px + 2] = 22;
      } else {
        raw[px] = 255;
        raw[px + 1] = 255;
        raw[px + 2] = 255;
      }
    }
  }

  const compressed = zlib.deflateSync(raw, { level: 9 });
  return Buffer.concat([
    Buffer.from([137, 80, 78, 71, 13, 10, 26, 10]),
    pngChunk('IHDR', ihdr),
    pngChunk('IDAT', compressed),
    pngChunk('IEND', Buffer.alloc(0)),
  ]);
}

async function main() {
  const zeppDir = path.resolve(__dirname, '..');
  const distDir = path.join(zeppDir, 'dist');
  if (!fs.existsSync(distDir)) {
    throw new Error(`dist directory not found at ${distDir}. Run 'zeus build' first.`);
  }

  const zabFiles = fs
    .readdirSync(distDir)
    .filter((f) => f.endsWith('.zab') && !f.startsWith('OverBoltWrist-'));
  const primaryZabName =
    zabFiles.sort().pop() || fs.readdirSync(distDir).find((f) => f.endsWith('.zab'));

  if (!primaryZabName) {
    throw new Error('No compiled .zab file found in dist/');
  }

  const zabPath = path.join(distDir, primaryZabName);
  const canonicalZabPath = path.join(distDir, 'OverBoltWrist-Amazfit-Balance2.zab');
  if (zabPath !== canonicalZabPath) {
    fs.copyFileSync(zabPath, canonicalZabPath);
  }

  const zabBuf = fs.readFileSync(zabPath);
  const {
    fileName: innerZpkName,
    content: zpkBuffer,
    platforms,
    packageInfo,
    allTargetsSummary,
  } = await extractAndPatchBalance2PreviewZpk(zabBuf);

  const zpkZipPath = path.join(distDir, 'OverBoltWrist-Balance2-zpk.zip');
  fs.writeFileSync(zpkZipPath, zpkBuffer);

  const pkgAppJson = JSON.parse(fs.readFileSync(path.join(zeppDir, 'app.json'), 'utf8'));
  const watchVersionCode = Number(pkgAppJson.app?.version?.code || process.env.OVERBOLT_WATCH_VERSION_CODE || 2000);
  const watchVersionName = String(pkgAppJson.app?.version?.name || process.env.OVERBOLT_WATCH_VERSION_NAME || '2.2.0');
  const watchDisplayName = String(process.env.OVERBOLT_WATCH_DISPLAY_NAME || watchVersionName);
  const watchBuiltAtUtc = String(process.env.OVERBOLT_BUILD_UTC || new Date().toISOString());

  const githubRepo =
    process.env.GITHUB_REPOSITORY ||
    'RogueTK26/Overbolt-OS-Bolt-EV-Telemetry-Sentry-Tax-Arbitrage-Platform';
  const uploadedMirrorUri = await uploadPublicZpkMirror(zpkZipPath, zpkBuffer);

  const githubReleaseZpkUrl = `zpkd1://github.com/${githubRepo}/releases/latest/download/OverBoltWrist-Balance2-zpk.zip`;
  const localPhoneBridgeUrl = `zpkd1://127.0.0.1:8765/OverBoltWrist-Balance2-zpk.zip`;

  const primaryPreviewUrl =
    process.env.ZEUS_PREVIEW_URL || uploadedMirrorUri || githubReleaseZpkUrl || localPhoneBridgeUrl;

  const matrix = buildQrMatrix(primaryPreviewUrl);
  const svgPath = path.join(distDir, 'balance2-zeus-preview-qr.svg');
  const pngPath = path.join(distDir, 'balance2-zeus-preview-qr.png');
  fs.writeFileSync(svgPath, renderQrSvg(matrix), 'utf8');
  fs.writeFileSync(pngPath, renderQrPngBuffer(matrix));

  // 100% Offline Local Phone Bridge QR (served by OverBolt OS Android APK at 127.0.0.1:8765)
  const localMatrix = buildQrMatrix(localPhoneBridgeUrl);
  const localSvgPath = path.join(distDir, 'balance2-local-phone-qr.svg');
  const localPngPath = path.join(distDir, 'balance2-local-phone-qr.png');
  fs.writeFileSync(localSvgPath, renderQrSvg(localMatrix), 'utf8');
  fs.writeFileSync(localPngPath, renderQrPngBuffer(localMatrix));

  // Public GitHub Release QR PNG
  const ghMatrix = buildQrMatrix(githubReleaseZpkUrl);
  fs.writeFileSync(
    path.join(distDir, 'balance2-github-release-qr.png'),
    renderQrPngBuffer(ghMatrix)
  );

  let asciiQr = '';
  qrcodeTerminal.generate(primaryPreviewUrl, { small: true }, (str) => {
    asciiQr = str;
  });

  const deviceSourceList = platforms.map((p) => p.deviceSource).join(', ');
  const summaryTxt = [
    '================================================================',
    '  OverBolt Wrist — Zepp OS 3.0-5.0 Preview Package & QR Codes',
    '================================================================',
    `App Name & Version : OverBolt Wrist ${watchDisplayName} (code: ${watchVersionCode}, App ID: 2021026)`,
    `Package Mode       : ${packageInfo.mode} (Zepp App 10.8+ QR compatible)`,
    `Balance 2 Sources  : ${deviceSourceList}`,
    `Inner ZPK Package  : ${innerZpkName} (${zpkBuffer.length} bytes)`,
    `Primary QR URI     : ${primaryPreviewUrl}`,
    `Offline Phone URI  : ${localPhoneBridgeUrl}`,
    `GitHub Release URI : ${githubReleaseZpkUrl}`,
    '----------------------------------------------------------------',
    'How to install on Amazfit Balance 2 (Zero 404 Errors):',
    'Option 1 (100% Offline via OverBolt OS Phone App):',
    '  1. Open OverBolt OS on your Android phone (keeps 127.0.0.1:8765 active)',
    '  2. Open Zepp App -> Profile -> Amazfit Balance 2 -> Developer Mode',
    '  3. Tap Mini Program -> Scan QR -> scan balance2-local-phone-qr.png',
    '',
    'Option 2 (Direct GitHub Release / Public Mirror QR):',
    '  Scan balance2-github-release-qr.png or balance2-zeus-preview-qr.png:',
    '',
    asciiQr,
    '================================================================',
  ].join('\n');

  fs.writeFileSync(path.join(distDir, 'zeus-preview-output.txt'), summaryTxt, 'utf8');
  console.log(summaryTxt);

  const buildInfoPayload = JSON.stringify(
    {
      versionCode: watchVersionCode,
      versionName: watchVersionName,
      displayName: watchDisplayName,
      builtAtUtc: watchBuiltAtUtc,
      innerZpkName,
      zpkSizeBytes: zpkBuffer.length,
      localQrUri: localPhoneBridgeUrl,
      githubReleaseQrUri: githubReleaseZpkUrl,
    },
    null,
    2
  ) + '\n';
  fs.writeFileSync(path.join(distDir, 'watch_build_info.json'), buildInfoPayload, 'utf8');

  // Copy OverBoltWrist-Balance2-zpk.zip + build metadata into Android app/src/main/assets/
  // so OverBoltWatchBridgeServer serves it offline at http://127.0.0.1:8765/OverBoltWrist-Balance2-zpk.zip
  const androidMainDir = path.resolve(zeppDir, '../../app/src/main');
  if (fs.existsSync(androidMainDir)) {
    const androidAssetsDir = path.join(androidMainDir, 'assets');
    fs.mkdirSync(androidAssetsDir, { recursive: true });
    fs.copyFileSync(zpkZipPath, path.join(androidAssetsDir, 'OverBoltWrist-Balance2-zpk.zip'));
    fs.copyFileSync(localPngPath, path.join(androidAssetsDir, 'balance2-local-phone-qr.png'));
    fs.writeFileSync(path.join(androidAssetsDir, 'watch_build_info.json'), buildInfoPayload, 'utf8');
    console.log(`Bundled offline ZPK + watch_build_info.json into ${androidAssetsDir}`);
  }
}

main().catch((err) => {
  console.error(err);
  process.exit(1);
});
