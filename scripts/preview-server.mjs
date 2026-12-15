import fs from 'node:fs';
import http from 'node:http';
import path from 'node:path';

const root = process.cwd();
const port = Number(process.env.PORT || 3000);

function walk(dir, results = []) {
  if (!fs.existsSync(dir)) return results;
  for (const entry of fs.readdirSync(dir, { withFileTypes: true })) {
    const full = path.join(dir, entry.name);
    if (entry.isDirectory()) {
      walk(full, results);
    } else {
      results.push(path.relative(root, full));
    }
  }
  return results;
}

function getProjectSummary() {
  const ktFiles = walk(path.join(root, 'app/src')).filter((f) => f.endsWith('.kt')).sort();
  const resFiles = walk(path.join(root, 'app/src/main/res')).sort();
  const hasWorkflow = fs.existsSync(path.join(root, '.github/workflows/android-apk.yml'));
  const hasGradle = fs.existsSync(path.join(root, 'app/build.gradle.kts'));
  return { ktFiles, resFiles, hasWorkflow, hasGradle };
}

function escapeHtml(str) {
  return str
    .replaceAll('&', '&amp;')
    .replaceAll('<', '&lt;')
    .replaceAll('>', '&gt;')
    .replaceAll('"', '&quot;');
}

function renderHtml() {
  const { ktFiles, resFiles, hasWorkflow, hasGradle } = getProjectSummary();
  const fileRows = ktFiles
    .map((f) => `<li><code>${escapeHtml(f)}</code></li>`)
    .join('\n');

  return `<!doctype html>
<html lang="pt-BR">
<head>
  <meta charset="utf-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1" />
  <title>openage Android — Projeto Nativo Kotlin</title>
  <style>
    :root {
      color-scheme: dark;
      --bg: #14110d;
      --panel: #211a13;
      --card: #2c2218;
      --brass: #c99d44;
      --gold: #f0cb78;
      --text: #ede1c6;
      --muted: #a99a82;
      --ok: #56c271;
    }
    * { box-sizing: border-box; }
    body {
      margin: 0;
      font-family: system-ui, -apple-system, Segoe UI, Roboto, sans-serif;
      background: radial-gradient(circle at top, #231b13 0%, var(--bg) 70%);
      color: var(--text);
      min-height: 100vh;
      padding: 24px;
    }
    .wrap { max-width: 980px; margin: 0 auto; display: grid; gap: 18px; }
    .header {
      background: var(--panel);
      border: 1px solid rgba(201, 157, 68, 0.55);
      border-radius: 10px;
      padding: 20px 24px;
      display: flex;
      justify-content: space-between;
      align-items: center;
      flex-wrap: wrap;
      gap: 12px;
    }
    h1 { margin: 0; font-size: 22px; color: var(--gold); letter-spacing: 1px; }
    .sub { margin: 6px 0 0; color: var(--muted); font-size: 13px; }
    .badge {
      background: rgba(86, 194, 113, 0.14);
      border: 1px solid rgba(86, 194, 113, 0.5);
      color: var(--ok);
      padding: 6px 12px;
      border-radius: 6px;
      font-size: 12px;
      font-weight: 700;
    }
    .grid { display: grid; grid-template-columns: repeat(auto-fit, minmax(290px, 1fr)); gap: 16px; }
    .card {
      background: var(--panel);
      border: 1px solid rgba(201, 157, 68, 0.35);
      border-radius: 10px;
      padding: 18px;
    }
    h2 { margin: 0 0 12px; font-size: 15px; color: var(--gold); }
    .kv { display: flex; justify-content: space-between; padding: 6px 0; border-bottom: 1px solid rgba(255,255,255,0.06); font-size: 13px; }
    .kv span:first-child { color: var(--muted); }
    ul { margin: 0; padding-left: 18px; display: grid; gap: 6px; font-size: 12px; }
    code { color: #f3dba1; background: var(--card); padding: 2px 6px; border-radius: 4px; font-size: 11.5px; }
    .check-item { display: flex; align-items: flex-start; gap: 8px; padding: 5px 0; font-size: 12.5px; }
    .check-item input { margin-top: 3px; accent-color: var(--brass); }
    .note { color: var(--muted); font-size: 12px; line-height: 1.5; margin-top: 10px; }
  </style>
</head>
<body>
  <main class="wrap">
    <section class="header">
      <div>
        <h1>OPENAGE ANDROID (100% NATIVO)</h1>
        <p class="sub">Kotlin + Jetpack Compose + Gradle 8.11.1 • Sem WebView • Pronto para compilar no GitHub Actions ou Android Studio</p>
      </div>
      <div class="badge">${hasGradle && hasWorkflow ? 'APK CI PRONTO' : 'VERIFICAR GRADLE'}</div>
    </section>

    <section class="grid">
      <article class="card">
        <h2>Resumo do Projeto Android</h2>
        <div class="kv"><span>Application ID</span><span><code>com.openage.android</code></span></div>
        <div class="kv"><span>Min / Target SDK</span><span>Android 7.0 (24) / Android 15 (35)</span></div>
        <div class="kv"><span>Arquivos Kotlin</span><span>${ktFiles.length} arquivos</span></div>
        <div class="kv"><span>Recursos Android</span><span>${resFiles.length} arquivos</span></div>
        <div class="kv"><span>Workflow CI</span><span><code>.github/workflows/android-apk.yml</code></span></div>
        <p class="note">
          Este painel serve apenas para manter o servidor de preview do AI Studio ativo na porta 3000.
          O aplicativo em <code>app/</code> é 100% nativo Android e não inclui nenhum código web.
        </p>
      </article>

      <article class="card">
        <h2>Checklist de Assets Oficiais AoE2:DE (Steam)</h2>
        <label class="check-item"><input type="checkbox" /> <span><code>resources/_common/dat/empires2_x2_p1.dat</code></span></label>
        <label class="check-item"><input type="checkbox" /> <span><code>resources/_common/palettes/</code></span></label>
        <label class="check-item"><input type="checkbox" /> <span><code>resources/_common/drs/graphics/</code> (<code>_x1.smx</code>)</span></label>
        <label class="check-item"><input type="checkbox" /> <span><code>resources/_common/drs/gamedata_x2/</code></span></label>
        <label class="check-item"><input type="checkbox" /> <span><code>resources/_common/drs/interface/</code></span></label>
        <label class="check-item"><input type="checkbox" /> <span><code>resources/_common/terrain/textures/</code></span></label>
        <label class="check-item"><input type="checkbox" /> <span><code>resources/br/strings/key-value/key-value-strings-utf8.txt</code></span></label>
        <label class="check-item"><input type="checkbox" /> <span><code>wwise/</code> (opcional — áudio original)</span></label>
      </article>
    </section>

    <section class="card">
      <h2>Módulos Kotlin Nativos (${ktFiles.length})</h2>
      <ul>${fileRows}</ul>
    </section>
  </main>
</body>
</html>`;
}

const server = http.createServer((req, res) => {
  if (req.url === '/api/health') {
    const summary = getProjectSummary();
    res.writeHead(200, { 'Content-Type': 'application/json; charset=utf-8' });
    res.end(JSON.stringify({ status: 'ok', ...summary }));
    return;
  }

  res.writeHead(200, { 'Content-Type': 'text/html; charset=utf-8' });
  res.end(renderHtml());
});

server.listen(port, '0.0.0.0', () => {
  console.log(`openage Android preview bridge listening on http://0.0.0.0:${port}`);
});
