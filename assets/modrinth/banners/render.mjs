// Renders the banner HTML in this folder to the PNGs beside it with headless Chromium (Playwright).
// Run from the repo root: NODE_PATH=$(npm root -g) node assets/modrinth/banners/render.mjs
import { createRequire } from "node:module";
import { fileURLToPath, pathToFileURL } from "node:url";
import path from "node:path";

const dir = path.dirname(fileURLToPath(import.meta.url));
// NODE_PATH reaches require, not import, so a global Playwright install is found this way.
const { chromium } = createRequire(import.meta.url)("playwright");
const jobs = [
  ["hero.html", "hero.png", 1920, 860],
  ["noports.html", "no-open-ports.png", 1600, 900],
  ["steps.html", "three-steps.png", 1920, 680],
  ["feature.html#host", "feature-host.png", 1600, 900],
  ["feature.html#join", "feature-join.png", 1600, 900],
  ["feature.html#list", "feature-play.png", 1600, 900],
  ["feature.html#openziti", "feature-openziti.png", 1600, 900],
];
const browser = await chromium.launch();
for (const [src, out, w, h] of jobs) {
  const page = await browser.newPage({ viewport: { width: w, height: h } });
  const [file, hash] = src.split("#");
  await page.goto(pathToFileURL(path.join(dir, file)).href + (hash ? "#" + hash : ""));
  await page.evaluate(() => document.fonts.ready);
  await page.waitForLoadState("networkidle");
  await page.screenshot({ path: path.join(dir, out), clip: { x: 0, y: 0, width: w, height: h } });
  await page.close();
  console.log("wrote", out);
}
await browser.close();
