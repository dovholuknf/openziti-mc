// Builds the OpenZiti MC website from the repo's markdown into a static folder.
//
// Usage: node scripts/build-site.mjs [--out _site] [--base-url https://owner.github.io/repo/] [--repo owner/repo]
//
// Called by scripts/build-site.sh, which installs the one dependency (marked) first. README.md and the markdown
// files in docs/ are the source of every doc page; site/ holds the page template, the landing page, styles, script,
// and images.

import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";
import { createRequire } from "node:module";

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "..");
const siteSrc = path.join(root, "site");
const { Marked } = createRequire(path.join(siteSrc, "package.json"))("marked");

// ---- options ---------------------------------------------------------------------------------------------------

function parseArgs(argv) {
  const opts = { out: "_site", baseUrl: "", repo: "dovholuknf/openziti-mc", branch: "main" };
  for (let i = 0; i < argv.length; i++) {
    const a = argv[i];
    const next = () => {
      if (i + 1 >= argv.length) throw new Error(`${a} needs a value`);
      return argv[++i];
    };
    if (a === "--out") opts.out = next();
    else if (a === "--base-url") opts.baseUrl = next();
    else if (a === "--repo") opts.repo = next();
    else if (a === "--branch") opts.branch = next();
    else throw new Error(`unknown option ${a}`);
  }
  if (opts.baseUrl && !opts.baseUrl.endsWith("/")) opts.baseUrl += "/";
  return opts;
}

const opts = parseArgs(process.argv.slice(2));
const outDir = path.resolve(root, opts.out);
const repoUrl = `https://github.com/${opts.repo}`;

// ---- pages -----------------------------------------------------------------------------------------------------

// Every markdown file that becomes a page. Links to any other repo file go to GitHub.
const pages = [
  { src: "docs/QUICKSTART.md", out: "quickstart.html", nav: "Easy guide" },
  { src: "docs/INSTALL.md", out: "install.html", nav: "Install" },
  { src: "docs/USAGE.md", out: "usage.html", nav: "Guide" },
  { src: "docs/ZROK2.md", out: "zrok2.html", nav: "zrok" },
  { src: "docs/COMPARISON.md", out: "compare.html", nav: "Compare" },
  { src: "docs/HOSTING.md", out: "hosting.html", nav: "OpenZiti" },
  { src: "docs/SERVER-GUIDE.md", out: "server-guide.html", nav: "Server" },
  { src: "docs/SETUP.md", out: "setup.html" },
  { src: "docs/TROUBLESHOOTING.md", out: "troubleshooting.html", nav: "Help" },
  { src: "docs/FAQ.md", out: "faq.html", nav: "FAQ" },
  { src: "docs/GAMES.md", out: "games.html", nav: "Other games" },
  { src: "docs/DEVELOPING.md", out: "developing.html" },
  { src: "docs/DESIGN.md", out: "design.html" },
  { src: "docs/TODO.md", out: "roadmap.html" },
  { src: "docs/BLOG.md", out: "blog.html" },
  { src: "docs/CHANGELOG.md", out: "changelog.html" },
];
const pageBySrc = new Map(pages.map((p) => [p.src, p]));
pageBySrc.set("README.md", { src: "README.md", out: "index.html" });

// ---- helpers ---------------------------------------------------------------------------------------------------

const read = (rel) => fs.readFileSync(path.join(root, rel), "utf8").replace(/\r\n/g, "\n");

function escapeHtml(s) {
  return String(s)
    .replace(/&/g, "&amp;")
    .replace(/</g, "&lt;")
    .replace(/>/g, "&gt;")
    .replace(/"/g, "&quot;");
}

// GitHub's heading anchor rule, so links like ZROK2.md#set-up keep working on the site.
function slugify(text) {
  return text
    .toLowerCase()
    .trim()
    .replace(/<[^>]+>/g, "")
    .replace(/[^\p{L}\p{N}\s_-]/gu, "")
    .replace(/\s/g, "-");
}

function stripTags(html) {
  return html.replace(/<[^>]+>/g, "").replace(/&amp;/g, "&").replace(/&lt;/g, "<").replace(/&gt;/g, ">")
    .replace(/&quot;/g, '"').replace(/&#39;/g, "'");
}

// A link in a markdown file, relative to that file, becomes a site page link or a GitHub link.
function rewriteHref(href, fromSrc) {
  if (/^([a-z]+:|#|\/\/)/i.test(href)) return href;
  const [p, hash = ""] = href.split("#");
  const target = path.posix.normalize(path.posix.join(path.posix.dirname(fromSrc), p));
  const page = pageBySrc.get(target);
  if (page) return page.out + (hash ? `#${hash}` : "");
  return `${repoUrl}/blob/${opts.branch}/${target}${hash ? `#${hash}` : ""}`;
}

// ---- markdown --------------------------------------------------------------------------------------------------

// <!-- issue-form --> ... <!-- /issue-form --> becomes a form that opens GitHub's new-issue page with the bug.yml
// fields filled in. It is a plain GET form, so it needs no script and no GitHub token. GitHub shows the link inside.
function issueForm(html) {
  return html.replace(/<!-- issue-form -->[\s\S]*?<!-- \/issue-form -->/g, () => `<section class="issue-box" aria-labelledby="issue-title">
<h2 id="issue-title" class="issue-title">Stuck? File a GitHub issue</h2>
<p>Fill this in and GitHub opens with it. You add the log there: drag in <code>logs/openziti-mc.log</code>.</p>
<form class="issue-form" action="${repoUrl}/issues/new" method="get" target="_blank" rel="noopener">
<input type="hidden" name="template" value="bug.yml">
<label class="wide">Title <input name="title" required placeholder="zrok join says Not allowed"></label>
<label>Minecraft version <input name="mc-version" placeholder="1.21.11"></label>
<label>Network <select name="network"><option>zrok, joining</option><option>zrok, hosting</option>
<option>OpenZiti, joining</option><option>OpenZiti, hosting</option><option>Internet / LAN</option></select></label>
<label class="wide">What happened <textarea name="what-happened" rows="4"
placeholder="What you did, what you expected, and what Minecraft said on screen"></textarea></label>
<button class="btn btn-primary" type="submit">Open the issue on GitHub</button>
</form>
</section>
`);
}

// Between <!-- mode-cards --> and <!-- /mode-cards -->, each "### Name (Tag)" section becomes a card styled like the
// landing page's "Two ways to play": zrok in blue, anything else in pink. GitHub shows the same markdown as headings.
function modeCards(html) {
  return html.replace(/<!-- mode-cards -->([\s\S]*?)<!-- \/mode-cards -->/g, (_, inner) => {
    const cards = inner.split(/(?=<h3 )/).map((c) => c.trim()).filter(Boolean).map((chunk) => {
      const m = chunk.match(/^<h3 id="([^"]+)">(?:<a class="anchor"[^>]*>#<\/a>)?([\s\S]*?)<\/h3>/);
      if (!m) throw new Error("mode-cards: each section must start with a ### heading");
      const [, id, heading] = m;
      const t = heading.match(/^([\s\S]*?)\s*\(([^)]+)\)$/);
      const name = t ? t[1] : heading;
      const zrok = /zrok/i.test(name);
      const tag = t ? `<p class="tag ${zrok ? "tag-blue" : "tag-pink"}">${t[2]}</p>` : "";
      const body = chunk.slice(m[0].length).replace(/<ul>/g, '<ul class="ticks">');
      return `<article class="card mode ${zrok ? "mode-zrok" : "mode-ziti"}" id="${id}">${tag}<h3>${name}</h3>${body}</article>`;
    });
    return `<div class="cards two">${cards.join("\n")}</div>\n`;
  });
}


function render(src) {
  const md = read(src);
  const headings = [];
  let title = "";
  let titleHtml = "";
  const used = new Map();
  const marked = new Marked({ gfm: true });
  marked.use({
    renderer: {
      heading({ tokens, depth }) {
        const inner = this.parser.parseInline(tokens);
        if (depth === 1 && !title) {
          title = stripTags(inner);
          titleHtml = inner.replace(/<a\b[^>]*>|<\/a>/g, "");
          return ""; // the template shows the title in the page header
        }
        let id = slugify(stripTags(inner));
        const n = used.get(id) || 0;
        used.set(id, n + 1);
        if (n) id = `${id}-${n}`;
        if (depth === 2) headings.push({ id, html: inner.replace(/<a\b[^>]*>|<\/a>/g, "") });
        return `<h${depth} id="${id}"><a class="anchor" href="#${id}" aria-hidden="true" tabindex="-1">#</a>${inner}</h${depth}>\n`;
      },
      link({ href, title: t, tokens }) {
        const text = this.parser.parseInline(tokens);
        const h = rewriteHref(href, src);
        const ext = /^https?:/.test(h) ? ' rel="noopener"' : "";
        return `<a href="${escapeHtml(h)}"${t ? ` title="${escapeHtml(t)}"` : ""}${ext}>${text}</a>`;
      },
      code({ text, lang }) {
        const label = lang ? `<span class="code-lang">${escapeHtml(lang)}</span>` : "";
        return `<div class="code">${label}<pre><code${lang ? ` class="language-${escapeHtml(lang)}"` : ""}>${escapeHtml(text)}</code></pre></div>\n`;
      },
      blockquote({ tokens }) {
        return `<aside class="note">${this.parser.parse(tokens)}</aside>\n`;
      },
    },
  });
  let html = marked.parse(md);
  html = modeCards(html);
  html = issueForm(html);
  html = html.replace(/<table>/g, '<div class="table-wrap" tabindex="0"><table>').replace(/<\/table>/g, "</table></div>");
  const firstPara = (md.split("\n\n").find((b) => b && !b.startsWith("#") && !b.startsWith(">") && !b.startsWith("|")
    && !b.startsWith("```")) || "").replace(/\s+/g, " ").replace(/\[([^\]]+)\]\([^)]+\)/g, "$1").replace(/[`*]/g, "");
  return { html, md, title, titleHtml, headings, description: firstPara.slice(0, 200) };
}

// ---- facts from the build files --------------------------------------------------------------------------------

// The Minecraft versions released: the union of every included module's release band (`mc_band` in its
// gradle.properties), or the included modules themselves when no module has a band.
function mcVersions() {
  const modules = [...read("settings.gradle").matchAll(/^include\s+"mc-([^"]+)"/gm)].map((m) => m[1]);
  const banded = new Set();
  for (const mc of modules) {
    const props = path.join(root, `mc-${mc}`, "gradle.properties");
    if (!fs.existsSync(props)) continue;
    const band = read(`mc-${mc}/gradle.properties`).match(/^mc_band=(.+)$/m);
    if (band) band[1].split(",").map((v) => v.trim()).filter(Boolean).forEach((v) => banded.add(v));
  }
  if (!banded.size) return modules;
  const key = (v) => v.split(".").map(Number);
  return [...banded].sort((a, b) => {
    const [x, y] = [key(a), key(b)];
    for (let i = 0; i < Math.max(x.length, y.length); i++) {
      if ((x[i] || 0) !== (y[i] || 0)) return (x[i] || 0) - (y[i] || 0);
    }
    return 0;
  });
}

function modVersion() {
  const m = read("gradle.properties").match(/^mod_version=(.+)$/m);
  return m ? m[1].trim() : "";
}

// The games table in docs/GAMES.md drives the landing page's game cards.
function games() {
  const rows = [];
  const lines = read("docs/GAMES.md").split("\n").filter((l) => l.startsWith("|"));
  for (const line of lines.slice(2)) {
    const cells = line.split("|").slice(1, -1).map((c) => c.trim().replace(/`/g, ""));
    const status = cells[1].replace(/\*/g, "");
    rows.push({ game: cells[0], status, how: cells[2], prefix: (cells[4] || "").split(" ")[0] });
  }
  return rows;
}

// ---- template --------------------------------------------------------------------------------------------------

const template = fs.readFileSync(path.join(siteSrc, "template.html"), "utf8");

// The stylesheet is inlined into every page, so no request blocks the first paint. Comments and indentation go.
const css = fs.readFileSync(path.join(siteSrc, "style.css"), "utf8")
  .replace(/\/\*[\s\S]*?\*\//g, "").replace(/\n\s*/g, "\n").replace(/\n+/g, "\n").trim();

function nav(current) {
  const items = pages.filter((p) => p.nav)
    .map((p) => `<li><a href="${p.out}"${p.out === current ? ' aria-current="page"' : ""}>${p.nav}</a></li>`);
  return items.join("\n          ");
}

function fill(tpl, vars) {
  return tpl.replace(/\{\{(\w+)\}\}/g, (_, k) => {
    if (!(k in vars)) throw new Error(`template variable ${k} not set`);
    return vars[k];
  });
}

// ---- star strip -------------------------------------------------------------------------------------------------

// The one list of repos behind the star strip on every page and the "Leave a star" cards on the landing page.
const starRepos = [
  { repo: "openziti/ziti", name: "OpenZiti",
    blurb: "The private network that carries the game traffic. Only the people you allow get in." },
  { repo: "openziti/zrok", name: "zrok",
    blurb: "Runs the OpenZiti network for you and hands out the share names friends join with." },
  { repo: "dovholuknf/openziti-mc", name: "OpenZiti MC",
    blurb: "This mod: the Network button on Open to LAN and Add Server." },
];

// The one list of videos behind the landing page's Videos section. The thumbnails live in docs/img/videos/ and are
// copied to img/videos/ on the site, where the doc pages that embed them reach them by the same relative path.
const videos = [
  { url: "https://youtu.be/vYlTKOqJ4MA", thumb: "video-server.jpg", alt: "Video: hosting a server over zrok",
    title: "Host a Minecraft server over zrok, no open ports (OpenZiti MC)" },
  { url: "https://youtu.be/L9mlgkCLNAo", thumb: "video-zrok.jpg", alt: "Video: joining a world over zrok",
    title: "Join a friend's Minecraft world over zrok, no open ports (OpenZiti MC)" },
  { url: "https://youtu.be/G3fw_0wscF8", thumb: "video-openziti.jpg", alt: "Video: joining a server over OpenZiti",
    title: "Join a Minecraft server protected by OpenZiti (OpenZiti MC)" },
];

// The video cards on the landing page.
function videoCards() {
  return videos.map((v) => `
          <li class="card video-card">
            <a href="${v.url}" rel="noopener"><img src="img/videos/${v.thumb}" width="1280" height="720"
              alt="${escapeHtml(v.alt)}" loading="lazy"></a>
            <p>${escapeHtml(v.title)}</p>
          </li>`).join("");
}

// One repo's star count from GitHub, or null when the call fails, times out, or answers with anything unexpected.
// A failure never fails the build. GITHUB_TOKEN, when set, raises the rate limit; it is sent only to api.github.com.
async function fetchStars(repo) {
  const miss = (why) => {
    console.warn(`warning: star count for ${repo} not fetched (${why})`);
    return null;
  };
  try {
    const headers = { Accept: "application/vnd.github+json", "User-Agent": "openziti-mc-site-build" };
    if (process.env.GITHUB_TOKEN) headers.Authorization = `Bearer ${process.env.GITHUB_TOKEN}`;
    const res = await fetch(`https://api.github.com/repos/${repo}`, { headers, signal: AbortSignal.timeout(5000) });
    if (!res.ok) return miss(`HTTP ${res.status}`);
    let body;
    try {
      body = await res.json();
    } catch {
      return miss("bad JSON body");
    }
    const n = body?.stargazers_count;
    return Number.isSafeInteger(n) && n >= 0 ? n : miss("no valid stargazers_count");
  } catch (e) {
    return miss(e?.name === "TimeoutError" ? "timeout" : `${e?.name}: ${e?.cause?.code ?? e?.message}`);
  }
}

const fmtCount = (n) => n.toLocaleString("en-US");

// Fetched once per build, before any page is written.
const starCounts = new Map(await Promise.all(starRepos.map(async (r) => [r.repo, await fetchStars(r.repo)])));

function starCount(repo) {
  return starCounts.get(repo) ?? null;
}

// The strip above the top bar. A pill whose fetch failed has no count span.
function starbar() {
  const pills = starRepos.map((r) => {
    const n = starCount(r.repo);
    return `<a href="https://github.com/${r.repo}" rel="noopener" data-repo="${r.repo}"><span>${escapeHtml(r.name)}</span>`
      + (n === null ? "" : `<span class="count">${fmtCount(n)}</span>`) + "</a>";
  }).join("\n      ");
  return `<div class="starbar"><div class="wrap"><span>Like it? Star the open source behind it:</span>
      ${pills}
    </div></div>`;
}

// The "Leave a star" cards on the landing page.
function starCards() {
  return starRepos.map((r) => {
    const n = starCount(r.repo);
    return `
          <li class="card star-card">
            <h3>${escapeHtml(r.name)}</h3>
            <p>${escapeHtml(r.blurb)}</p>
            <a class="btn btn-star" href="https://github.com/${r.repo}" rel="noopener" data-repo="${r.repo}">
              <span aria-hidden="true">&#9733;</span> Star on GitHub<span class="star-count">${n === null ? "" : fmtCount(n)}</span></a>
            <p class="star-repo">${r.repo}</p>
          </li>`;
  }).join("");
}

function pageHtml({ out, title, description, body, bodyClass, jsonld = [] }) {
  return fill(template, {
    // The 404 page is served at any missing path, so it needs absolute links to find its styles.
    base: out === "404.html" && opts.baseUrl ? `<base href="${opts.baseUrl}">` : "",
    title: escapeHtml(out === "index.html" ? title : `${title} | OpenZiti MC`),
    description: escapeHtml(description),
    canonical: opts.baseUrl ? `<link rel="canonical" href="${opts.baseUrl}${out === "index.html" ? "" : out}">` : "",
    ogImage: opts.baseUrl ? `<meta property="og:image" content="${opts.baseUrl}img/og.jpg">` : "",
    ogUrl: opts.baseUrl ? `<meta property="og:url" content="${opts.baseUrl}${out === "index.html" ? "" : out}">` : "",
    starbar: starbar(),
    jsonld: jsonld.map((o) => `<script type="application/ld+json">${JSON.stringify(o).replace(/</g, "\\u003c")}</script>`)
      .join("\n  "),
    nav: nav(out),
    css,
    body,
    bodyClass,
    repoUrl,
    version: escapeHtml(modVersion()),
    year: String(new Date().getUTCFullYear()),
  });
}

function docBody(page, r) {
  const toc = r.headings.length > 2
    ? `<nav class="toc" aria-label="On this page"><p class="toc-title">On this page</p><ol>${r.headings
      .map((h) => `<li><a href="#${h.id}">${h.html}</a></li>`).join("")}</ol></nav>`
    : "";
  const edit = `${repoUrl}/blob/${opts.branch}/${page.src}`;
  return `
    <header class="page-head">
      <div class="wrap">
        <h1>${r.titleHtml || escapeHtml(r.title)}</h1>
      </div>
    </header>
    <div class="wrap doc-layout${toc ? "" : " no-toc"}">
      ${toc}
      <article class="prose">
        ${r.html}
        <p class="edit"><a href="${edit}" rel="noopener">Edit ${escapeHtml(page.src)} on GitHub</a></p>
      </article>
    </div>`;
}

// ---- landing page ----------------------------------------------------------------------------------------------

function versionRange(vs) {
  return vs.length ? `${vs[0]} to ${vs[vs.length - 1]}` : "";
}

const PUBLIC_URL = "https://dovholuknf.github.io/openziti-mc/";
const siteUrl = () => opts.baseUrl || PUBLIC_URL;

function softwareApplication(vs) {
  return {
    "@context": "https://schema.org",
    "@type": "SoftwareApplication",
    name: "OpenZiti MC",
    applicationCategory: "GameApplication",
    operatingSystem: "Windows, macOS, Linux (Minecraft Java Edition with Fabric)",
    softwareVersion: modVersion(),
    description: "A Fabric mod that lets you play Minecraft with friends without port forwarding or a public IP, "
      + `over OpenZiti or zrok. Minecraft Java ${versionRange(vs)}.`,
    url: siteUrl(),
    downloadUrl: "https://modrinth.com/mod/openziti-mc",
    license: "https://www.apache.org/licenses/LICENSE-2.0",
    isAccessibleForFree: true,
    offers: { "@type": "Offer", price: "0", priceCurrency: "USD" },
  };
}

// Each "## Question?" section of a page becomes a FAQPage entry: its first two plain paragraphs are the answer.
function faqPage(md) {
  const plain = (t) => t.replace(/\[([^\]]+)\]\([^)]+\)/g, "$1").replace(/[`*]/g, "").replace(/\s+/g, " ").trim();
  const entries = [];
  for (const sec of md.split(/^## /m).slice(1)) {
    const [head, ...rest] = sec.split("\n");
    const q = plain(head);
    if (!q.endsWith("?")) continue;
    const paras = rest.join("\n").split(/\n\n+/).map((b) => b.trim())
      .filter((b) => b && !/^(\||```|#|>|<)/.test(b)).slice(0, 2);
    if (paras.length) {
      entries.push({ "@type": "Question", name: q,
        acceptedAnswer: { "@type": "Answer", text: plain(paras.join(" ")) } });
    }
  }
  return { "@context": "https://schema.org", "@type": "FAQPage", mainEntity: entries };
}

function landing() {
  const vs = mcVersions();
  const gameCards = games().map((g) => `
          <li class="game">
            ${g.status ? `<p class="tag tag-amber">${escapeHtml(g.status)}</p>` : ""}
            <h3>${escapeHtml(g.game)}</h3>
            <p>${escapeHtml(g.how)}</p>
            ${g.prefix ? `<p class="token">${escapeHtml(g.prefix)}my-world</p>` : ""}
          </li>`).join("");
  const body = fill(fs.readFileSync(path.join(siteSrc, "index.html"), "utf8"), {
    mcRange: escapeHtml(versionRange(vs)),
    mcCount: String(vs.length),
    games: gameCards,
    starCards: starCards(),
    videoCards: videoCards(),
    version: escapeHtml(modVersion()),
    repoUrl,
  });
  return pageHtml({
    out: "index.html",
    title: "OpenZiti MC: play Minecraft with friends, open no ports",
    description: "A Fabric mod that carries Minecraft over OpenZiti. No port forwarding, no public IP. "
      + "Friends join your world by name, and only the people you allow get in.",
    body,
    bodyClass: "home",
    jsonld: [softwareApplication(vs)],
  });
}

// ---- build -----------------------------------------------------------------------------------------------------

function copyDir(from, to) {
  fs.mkdirSync(to, { recursive: true });
  for (const e of fs.readdirSync(from, { withFileTypes: true })) {
    const s = path.join(from, e.name);
    const d = path.join(to, e.name);
    if (e.isDirectory()) copyDir(s, d);
    else fs.copyFileSync(s, d);
  }
}

fs.rmSync(outDir, { recursive: true, force: true });
fs.mkdirSync(outDir, { recursive: true });
copyDir(path.join(siteSrc, "img"), path.join(outDir, "img"));
copyDir(path.join(root, "docs", "img", "videos"), path.join(outDir, "img", "videos"));
copyDir(path.join(root, "docs", "images"), path.join(outDir, "images"));
copyDir(path.join(root, "docs", "img"), path.join(outDir, "img")); // quickstart.html's screenshots, at img/quickstart/
copyDir(path.join(siteSrc, "fonts"), path.join(outDir, "fonts"));
fs.copyFileSync(path.join(siteSrc, "site.js"), path.join(outDir, "site.js"));
fs.writeFileSync(path.join(outDir, ".nojekyll"), "");

// The server slide decks, at slides/zrok/ and slides/openziti/. In the repo they reach the site's images and fonts
// as ../../../../site/; on the site those sit two levels up.
for (const deck of ["zrok", "openziti"]) {
  const from = path.join(root, "docs", "slides", "server", deck);
  const to = path.join(outDir, "slides", deck);
  copyDir(path.join(from, "engine"), path.join(to, "engine"));
  for (const f of ["index.html", "theme.css", "notes.html", "slides.html"]) {
    const text = fs.readFileSync(path.join(from, f), "utf8");
    fs.writeFileSync(path.join(to, f), text.replaceAll("../../../../site/", "../../"));
  }
}

fs.writeFileSync(path.join(outDir, "index.html"), landing());
for (const page of pages) {
  const r = render(page.src);
  fs.writeFileSync(path.join(outDir, page.out), pageHtml({
    out: page.out, title: r.title, description: r.description, body: docBody(page, r), bodyClass: "doc",
    jsonld: page.src === "docs/FAQ.md" ? [faqPage(r.md)] : [],
  }));
}
fs.writeFileSync(path.join(outDir, "404.html"), pageHtml({
  out: "404.html",
  title: "Page not found",
  description: "This page does not exist.",
  body: `<header class="page-head"><div class="wrap"><h1>Page not found</h1></div></header>
    <div class="wrap prose"><p>That page does not exist. Try the <a href="./">home page</a> or the
    <a href="install.html">install guide</a>.</p></div>`,
  bodyClass: "doc",
}));

// Search and answer-engine files. The page list is the source, so a new page lands in all three.
const urls = ["", ...pages.map((p) => p.out)];
const lastmod = new Date().toISOString().slice(0, 10);
fs.writeFileSync(path.join(outDir, "sitemap.xml"), `<?xml version="1.0" encoding="UTF-8"?>
<urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">
${urls.map((u) => `  <url><loc>${siteUrl()}${u}</loc><lastmod>${lastmod}</lastmod></url>`).join("\n")}
</urlset>
`);
fs.writeFileSync(path.join(outDir, "robots.txt"), `User-agent: *\nAllow: /\n\nSitemap: ${siteUrl()}sitemap.xml\n`);
const llmsPages = pages.map((p) => ({ p, title: render(p.src).title }));
fs.writeFileSync(path.join(outDir, "llms.txt"), `# OpenZiti MC

> A Fabric mod for Minecraft Java Edition. Play with friends without port forwarding or a public IP: the game
> connects out to an OpenZiti or zrok network, and only the people you allow can join. Version ${modVersion()}.

## Docs

${llmsPages.map(({ p, title }) => `- [${title}](${siteUrl()}${p.out})`).join("\n")}

## Links

- [Modrinth](https://modrinth.com/mod/openziti-mc)
- [Source](${repoUrl})
`);

console.log(`Built ${pages.length + 2} pages into ${path.relative(root, outDir) || "."}`);
