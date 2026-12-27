// Collect a conservative superset of notices from the pinned source lockfile.
// Registry archives are verified before reading; no archive paths are extracted.
import fs from 'node:fs/promises';
import path from 'node:path';
import { createHash } from 'node:crypto';
import { gunzipSync } from 'node:zlib';
const upstream = path.resolve(process.argv[2] || '../usque-engine-v0.4.1');
const cache = path.resolve('build/usque-license-cache');
const output = path.resolve('app/src/main/assets/licenses');
await fs.mkdir(cache, { recursive: true });
await fs.mkdir(output, { recursive: true });
const lock = await fs.readFile(path.join(upstream, 'Cargo.lock'), 'utf8');
const value = (text, key) => text.match(new RegExp(`^${key}\\s*=\\s*"([^"\\r\\n]*)"`, 'm'))?.[1];
const crates = lock.split('[[package]]').slice(1).map(text => ({ name: value(text, 'name'), version: value(text, 'version'), source: value(text, 'source'), checksum: value(text, 'checksum') })).filter(p => p.source?.startsWith('registry+'));
const noticeName = name => /^(licen[cs]e|copying|notice|copyright|authors)([-_.]|$)/i.test(path.posix.basename(name));
function tarFiles(buffer) {
  const files = [];
  for (let offset = 0; offset + 512 <= buffer.length;) {
    const header = buffer.subarray(offset, offset + 512);
    if (header.every(v => v === 0)) break;
    const name = header.subarray(0, 100).toString().replace(/\0.*$/s, '');
    const size = parseInt(header.subarray(124, 136).toString().replace(/\0.*$/s, '').trim(), 8);
    if (!Number.isSafeInteger(size) || size < 0 || offset + 512 + size > buffer.length) throw Error('Invalid registry tar');
    if ([0, 48].includes(header[156]) && (noticeName(name) || /\/(Cargo.toml|.cargo_vcs_info.json)$/.test(name))) files.push({ name, content: buffer.subarray(offset + 512, offset + 512 + size).toString('utf8') });
    offset += 512 + Math.ceil(size / 512) * 512;
  }
  return files;
}
const manifest = new Array(crates.length);
const sections = new Array(crates.length);
let index = 0;
await Promise.all(Array.from({ length: 5 }, async () => {
  for (;;) {
    const i = index++;
    if (i >= crates.length) return;
    const p = crates[i];
    const archive = path.join(cache, `${p.name}-${p.version}.crate`);
    let bytes = await fs.readFile(archive).catch(() => null);
    if (!bytes || createHash('sha256').update(bytes).digest('hex') !== p.checksum) {
      const response = await fetch(`https://static.crates.io/crates/${p.name}/${p.name}-${p.version}.crate`, { signal: AbortSignal.timeout(60000) });
      if (!response.ok) throw Error(`Registry download ${p.name}: ${response.status}`);
      bytes = Buffer.from(await response.arrayBuffer());
      if (createHash('sha256').update(bytes).digest('hex') !== p.checksum) throw Error(`Registry checksum ${p.name}`);
      await fs.writeFile(archive, bytes);
    }
    const files = tarFiles(gunzipSync(bytes, { maxOutputLength: 256 * 1024 * 1024 }));
    const metadata = files.find(f => f.name === `${p.name}-${p.version}/Cargo.toml`)?.content || '';
    const license = value(metadata, 'license') || value(metadata, 'license-file') || 'REVIEW_REQUIRED';
    const notices = files.filter(f => noticeName(f.name));
    if (!notices.length) {
      const vcs = JSON.parse(files.find(f => f.name.endsWith('/.cargo_vcs_info.json'))?.content || '{}');
      const repository = value(metadata, 'repository')?.replace(/\.git$/, '').match(/^https:\/\/github.com\/([^/]+\/[^/]+)\/?$/)?.[1];
      const commit = vcs.git?.sha1;
      if (repository && /^[a-f0-9]{40}$/.test(commit || '')) {
        // Use the source commit recorded by crates.io, never an unpinned main branch.
        for (const name of ['LICENSE', 'LICENSE-MIT', 'LICENSE-APACHE', 'LICENSE.md', 'LICENSE.txt', 'COPYING', 'AUTHORS']) {
          const url = `https://raw.githubusercontent.com/${repository}/${commit}/${name}`;
          const local = path.join(cache, `${p.name}-${p.version}-${name}`);
          let text = await fs.readFile(local, 'utf8').catch(() => null);
          if (!text) {
            const response = await fetch(url, { signal: AbortSignal.timeout(30000) });
            if (response.ok) { text = await response.text(); await fs.writeFile(local, text); }
          }
          if (text) notices.push({ name: url, content: text });
        }
      }
    }
    const excludedReason = /^winapi-(i686|x86_64)-pc-windows-gnu$/.test(p.name) ? 'Windows import libraries, not linked into the Android engine' : undefined;
    manifest[i] = { ...p, license, noticeFiles: notices.map(f => f.name), excludedReason };
    sections[i] = `\n${'='.repeat(72)}\n${p.name} ${p.version}\nLicense: ${license}\nSource: https://crates.io/crates/${p.name}/${p.version}\n${notices.map(f => `\n--- ${f.name} ---\n${f.content}`).join('\n')}`;
    if ((i + 1) % 40 === 0) console.log(`Collected ${i + 1}/${crates.length}`);
  }
}));
const vendored = [];
async function walk(directory) {
  for (const entry of (await fs.readdir(directory, { withFileTypes: true })).sort((a,b) => a.name.localeCompare(b.name))) {
    if (entry.name === '.git') continue;
    const file = path.join(directory, entry.name);
    if (entry.isDirectory()) await walk(file);
    else if (noticeName(entry.name) || path.basename(directory) === 'LICENSES') vendored.push(`\n--- ${path.relative(upstream, file).replaceAll('\\', '/')} ---\n${await fs.readFile(file, 'utf8')}`);
  }
}
await walk(path.join(upstream, 'third_party'));
const header = `Amin Player — Usque engine third-party notices\n\nUnmodified libusque_android.so from Usque v0.4.1\nCommit: 229ba9f7a3028d03c20029c1b717eb1f65a942d0\nSource: https://github.com/GeorgeXie2333/usque-app/tree/229ba9f7a3028d03c20029c1b717eb1f65a942d0\nCorresponding source archive: https://github.com/GeorgeXie2333/usque-app/archive/refs/tags/v0.4.1.zip\nOpenVPN 3 is used under its offered Mozilla Public License 2.0 option.\nThe full upstream source, including the MPL-covered OpenVPN files, is available at the source links above. No engine source modifications are made by Amin Player.\n\nThis conservative notice bundle includes the entire pinned Cargo.lock and vendored source notices, including components not enabled in Amin Player. Inclusion here does not expose their functionality in Amin Player.\n\n--- Usque LICENSE ---\n${await fs.readFile(path.join(upstream, 'LICENSE.md'), 'utf8')}\n`;
await fs.writeFile(path.join(output, 'usque-0.4.1.txt'), header + vendored.join('\n') + sections.join('\n'));
await fs.writeFile(path.join(output, 'usque-0.4.1-manifest.json'), JSON.stringify(manifest, null, 2) + '\n');
const missing = manifest.filter(p => (!p.noticeFiles.length && !p.excludedReason) || p.license === 'REVIEW_REQUIRED');
console.log(JSON.stringify({ crates: crates.length, vendoredNotices: vendored.length, licenses: [...new Set(manifest.map(p => p.license))].sort(), missing }, null, 2));
if (missing.length) process.exitCode = 1;
