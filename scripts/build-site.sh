#!/usr/bin/env bash
# Builds the OpenZiti MC website from the repo's markdown into _site/ (or --out), ready for GitHub Pages.
#
# Usage:
#   ./scripts/build-site.sh                       # build into _site/
#   ./scripts/build-site.sh --serve               # build, then serve _site/ at http://localhost:8000
#   ./scripts/build-site.sh --base-url https://owner.github.io/repo/ --repo owner/repo
#
# Options:
#   --out DIR         output folder, relative to the repo root (default _site)
#   --base-url URL    the site's public address, for canonical links and social previews (default: none)
#   --repo OWNER/NAME GitHub repo for "Edit on GitHub" and release links (default dovholuknf/openziti-mc)
#   --branch NAME     branch those GitHub links point at (default main)
#   --serve           serve the output folder after building
#   --port N          port for --serve (default 8000)
#
# Needs Node.js 18 or later. The one dependency (marked) is installed into site/node_modules.
set -euo pipefail

root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
out="_site"
serve=0
port=8000
args=()

while [ $# -gt 0 ]; do
  case "$1" in
    --out) out="$2"; args+=("--out" "$2"); shift 2 ;;
    --base-url|--repo|--branch) args+=("$1" "$2"); shift 2 ;;
    --serve) serve=1; shift ;;
    --port) port="$2"; shift 2 ;;
    -h|--help) sed -n '2,17p' "${BASH_SOURCE[0]}" | sed 's/^# \{0,1\}//'; exit 0 ;;
    *) echo "unknown option: $1 (try --help)" >&2; exit 2 ;;
  esac
done

if ! command -v node >/dev/null 2>&1; then
  echo "Node.js 18 or later is needed: https://nodejs.org" >&2
  exit 1
fi

# Install the dependency only when it is missing or the lock file changed.
if [ ! -d "$root/site/node_modules/marked" ] || [ "$root/site/package-lock.json" -nt "$root/site/node_modules" ]; then
  (cd "$root/site" && npm ci --no-audit --no-fund)
fi

node "$root/scripts/build-site.mjs" ${args[@]+"${args[@]}"}

if [ "$serve" = 1 ]; then
  echo "Serving $out at http://localhost:$port (Ctrl+C to stop)"
  node -e '
    const http = require("http"), fs = require("fs"), path = require("path");
    const dir = path.resolve(process.argv[1]), port = Number(process.argv[2]);
    const types = { ".html": "text/html; charset=utf-8", ".css": "text/css", ".js": "text/javascript",
      ".png": "image/png", ".webp": "image/webp", ".jpg": "image/jpeg", ".svg": "image/svg+xml" };
    http.createServer((req, res) => {
      let p = decodeURIComponent(new URL(req.url, "http://x").pathname);
      if (p.endsWith("/")) p += "index.html";
      const f = path.join(dir, path.normalize(p));
      const ok = f.startsWith(dir) && fs.existsSync(f) && fs.statSync(f).isFile();
      const file = ok ? f : path.join(dir, "404.html");
      res.writeHead(ok ? 200 : 404, { "Content-Type": types[path.extname(file)] || "application/octet-stream" });
      fs.createReadStream(file).pipe(res);
    }).listen(port, "127.0.0.1");
  ' "$root/$out" "$port"
fi
