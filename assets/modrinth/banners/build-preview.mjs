// Builds assets/modrinth/preview.html: modrinth-description.md rendered roughly the way Modrinth shows it (dark theme,
// narrow description column), with the raw.githubusercontent image links pointed at the local PNGs so the preview
// works before anything is pushed to main. Needs the "marked" package:
//   NODE_PATH=/path/to/node_modules node assets/modrinth/banners/build-preview.mjs
import { createRequire } from "node:module";
import { fileURLToPath } from "node:url";
import fs from "node:fs";
import path from "node:path";

const { marked } = createRequire(import.meta.url)("marked");
const dir = path.dirname(fileURLToPath(import.meta.url));
const root = path.resolve(dir, "..");
const md = fs.readFileSync(path.join(root, "modrinth-description.md"), "utf8")
  .replaceAll("https://raw.githubusercontent.com/dovholuknf/openziti-mc/main/assets/modrinth/", "");
const body = marked.parse(md, { gfm: true });

const html = `<!doctype html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>OpenZiti MC Modrinth page preview</title>
<style>
  /* An approximation of Modrinth's dark project page, for reviewing the description before uploading it. */
  :root { --bg: #16181c; --raised: #26292f; --line: #33363d; --text: #b0bac5; --head: #ecf9fb; --brand: #1bd96a;
    --link: #4f9cff; }
  * { box-sizing: border-box; }
  body { margin: 0; background: var(--bg); color: var(--text);
    font: 16px/1.6 Inter, system-ui, -apple-system, "Segoe UI", Roboto, sans-serif; }
  .note { background: #3a2f12; color: #ffd98a; text-align: center; padding: 8px 16px; font-size: 14px; }
  .top { max-width: 1280px; margin: 0 auto; padding: 24px 24px 0; display: flex; gap: 20px; align-items: center; }
  .top img { width: 96px; height: 96px; border-radius: 16px; image-rendering: pixelated; }
  .top h1 { margin: 0; color: var(--head); font-size: 28px; }
  .top p { margin: 4px 0 0; }
  .tags span { display: inline-block; background: var(--raised); border-radius: 999px; padding: 2px 10px;
    font-size: 13px; margin: 8px 6px 0 0; }
  .dl { margin-left: auto; background: var(--brand); color: #000; font-weight: 700; border-radius: 12px;
    padding: 10px 20px; }
  .tabs { max-width: 1280px; margin: 16px auto 0; padding: 0 24px; display: flex; gap: 6px; }
  .tabs span { padding: 6px 14px; border-radius: 999px; font-weight: 600; }
  .tabs .on { background: var(--raised); color: var(--brand); }
  .page { max-width: 1280px; margin: 16px auto 48px; padding: 0 24px; display: grid;
    grid-template-columns: minmax(0, 1fr) 300px; gap: 24px; }
  .card { background: var(--raised); border-radius: 16px; padding: 24px; min-width: 0; }
  .side .card { margin-bottom: 16px; font-size: 14px; }
  .side h3 { margin: 0 0 8px; color: var(--head); font-size: 16px; }
  .md h1, .md h2, .md h3 { color: var(--head); line-height: 1.25; }
  .md h2 { font-size: 22px; margin: 32px 0 12px; padding-bottom: 6px; border-bottom: 1px solid var(--line); }
  .md a { color: var(--link); text-decoration: none; }
  .md a:hover { text-decoration: underline; }
  .md strong, .md b { color: var(--head); }
  .md img { max-width: 100%; height: auto; border-radius: 8px; }
  .md hr { border: 0; border-top: 1px solid var(--line); margin: 28px 0; }
  .md code { background: #1e2026; padding: 1px 6px; border-radius: 6px; font-size: .9em; }
  .md table { border-collapse: collapse; display: block; overflow-x: auto; font-size: 14px; }
  .md th, .md td { border: 1px solid var(--line); padding: 6px 10px; text-align: left; vertical-align: top; }
  .md details { background: #1e2026; border-radius: 12px; padding: 10px 16px; margin: 12px 0; }
  .md summary { cursor: pointer; color: var(--text); }
  @media (max-width: 900px) { .page { grid-template-columns: 1fr; } .dl { display: none; } }
</style>
</head>
<body>
<div class="note">Preview only: an approximation of how Modrinth shows modrinth-description.md. Built by
  banners/build-preview.mjs.</div>
<div class="top">
  <img src="modrinth-logo.png" alt="">
  <div>
    <h1>OpenZiti MC</h1>
    <p>Play with friends without port forwarding. Host and join worlds over OpenZiti or zrok.</p>
    <div class="tags"><span>Fabric</span><span>Social</span><span>Utility</span><span>Client and server</span></div>
  </div>
  <span class="dl">Download</span>
</div>
<div class="tabs"><span class="on">Description</span><span>Gallery</span><span>Changelog</span><span>Versions</span></div>
<div class="page">
  <main class="card md">
${body}
  </main>
  <aside class="side">
    <div class="card"><h3>Compatibility</h3>Minecraft: Java Edition<br>1.20 to 1.21.11, 26.1 to 26.4<br>
      Platforms: Fabric</div>
    <div class="card"><h3>Links</h3>Source &middot; Issues &middot; Website</div>
  </aside>
</div>
</body>
</html>
`;
fs.writeFileSync(path.join(root, "preview.html"), html);
console.log("wrote", path.join(root, "preview.html"));
