import fs from 'node:fs';
import path from 'node:path';

const root = process.cwd();

function walk(dir, results = []) {
  if (!fs.existsSync(dir)) return results;
  for (const entry of fs.readdirSync(dir, { withFileTypes: true })) {
    const full = path.join(dir, entry.name);
    if (entry.isDirectory()) {
      walk(full, results);
    } else {
      results.push(full);
    }
  }
  return results;
}

const requiredFiles = [
  'settings.gradle.kts',
  'build.gradle.kts',
  'gradle.properties',
  'gradle/libs.versions.toml',
  'gradle/wrapper/gradle-wrapper.properties',
  'app/build.gradle.kts',
  'app/proguard-rules.pro',
  'app/src/main/AndroidManifest.xml',
  '.github/workflows/android-apk.yml',
];

const missing = requiredFiles.filter((f) => !fs.existsSync(path.join(root, f)));
if (missing.length > 0) {
  console.error('Missing required Android project files:', missing.join(', '));
  process.exit(1);
}

const ktFiles = walk(path.join(root, 'app/src')).filter((f) => f.endsWith('.kt'));
if (ktFiles.length < 10) {
  console.error(`Expected Android Kotlin sources under app/src, found only ${ktFiles.length}`);
  process.exit(1);
}

for (const file of ktFiles) {
  const src = fs.readFileSync(file, 'utf8');
  const pkgMatch = src.match(/^package\s+([\w.]+)/m);
  if (!pkgMatch) {
    console.error(`Missing package declaration in ${path.relative(root, file)}`);
    process.exit(1);
  }
  const expectedSubpath = pkgMatch[1].replace(/\./g, path.sep);
  if (!file.includes(expectedSubpath)) {
    console.error(`Package ${pkgMatch[1]} does not match directory path in ${path.relative(root, file)}`);
    process.exit(1);
  }
  const opens = (src.match(/\{/g) || []).length;
  const closes = (src.match(/\}/g) || []).length;
  if (opens !== closes) {
    console.error(`Unbalanced braces in ${path.relative(root, file)} (${opens} vs ${closes})`);
    process.exit(1);
  }
}

const xmlFiles = walk(path.join(root, 'app/src/main')).filter((f) => f.endsWith('.xml'));
for (const file of xmlFiles) {
  const xml = fs.readFileSync(file, 'utf8').trim();
  if (!xml.startsWith('<?xml') && !xml.startsWith('<')) {
    console.error(`Invalid XML header in ${path.relative(root, file)}`);
    process.exit(1);
  }
}

const pngFiles = walk(path.join(root, 'app/src/main/res')).filter((f) => f.endsWith('.png'));
for (const file of pngFiles) {
  const buf = fs.readFileSync(file);
  if (buf.length < 8 || buf[0] !== 0x89 || buf[1] !== 0x50 || buf[2] !== 0x4e || buf[3] !== 0x47) {
    console.error(`Invalid PNG signature in ${path.relative(root, file)}`);
    process.exit(1);
  }
}

console.log(
  `openage Android verification passed: ${ktFiles.length} Kotlin files, ${xmlFiles.length} XML resources, ${pngFiles.length} PNG launcher icons, GitHub Actions workflow ready.`
);
