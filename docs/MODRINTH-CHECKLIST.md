# Modrinth checklist: OpenZiti MC 0.5.0

The pre-release audit. What the live page is set to now is in [MODRINTH-PAGE.md](MODRINTH-PAGE.md).

Audit of everything Modrinth needs, as of 2026-12-13. Status is **ready**, **missing**, or **wrong**, with the fix.
"Fixed" means this branch (`claude/usage-and-launch`) or `claude/usage-and-launch-modjson` already changed it.

The release is built from the 0.5.0 code line (`claude/zrok2-remake-reload`, `claude/router-pick-j17`,
`claude/f3-reconnect` and what merges with them). The docs, site and Modrinth text live on `main`. Both must be merged
before the release build, or the jars carry the 0.4-era `mod_description`.

**Do not merge this branch to `main` by itself.** `.github/workflows/pages.yml` deploys the site on every push to
`main`, so the 0.5.0 guide would go live while `gradle.properties` still says `mod_version=0.4.1` and no 0.5.0 jar
exists. Merge it together with the 0.5.0 release changes, when the jars are published.

## Top of the list (do these first)

1. **Merge the 0.5.0 code branches** (zrok2-remake-reload, router-pick-j17, f3-reconnect) into one release branch and
   build it. They merge cleanly with each other (checked). `main` is still `mod_version=0.4.1` and has no
   `common/src/main/resources/fabric.mod.json`.
2. **Replace the gallery**: the four `modrinth-gallery-*.png` show 0.3-era screens (no Network button, raw logs on
   1.20.1). Upload `assets/modrinth/gallery-0.5.0-*.webp` (real 0.5.0 screenshots, added on this branch) instead, and
   ideally an F3 shot and a Reconnect shot at 1920x1080.
3. **Check the icon's origin**: Modrinth rule 6.2 bans icons and gallery images made with generative AI. If
   `modrinth-logo.png` was generated, replace it before publishing.
4. **Changelog**: the release workflow sends a generic one-liner. Paste `docs/CHANGELOG.md`'s 0.5.0 section as the
   version changelog (or pass `-Changelog (Get-Content ...)` to `publish.ps1`).
5. **26.x jars**: 0.5.0 is one release with six jars, two for 1.x and four for 26.x. `mc-26.1` (`mc_band`
   26.1,26.1.1,26.1.2), `mc-26.2`, `mc-26.3` and `mc-26.4` are release modules, so `publish.ps1` uploads all six.
   Before tagging, confirm `scripts/compat-test.ps1` passed on every version of each 26.x band, 26.1.1 and 26.1.2
   with the 26.1 jar included. 0.5.1 cuts 26.x to one jar ([TODO.md](TODO.md)).

## Project page

| Item | Status | Notes / fix |
| --- | --- | --- |
| Title "OpenZiti MC" | ready | Matches `mod_name`. |
| Summary | ready | "Play with friends without port forwarding. Host and join worlds over OpenZiti or zrok." Short, plain, does not repeat the title (rule 5.3). |
| Description (`assets/modrinth/modrinth-description.md`) | fixed | Already 0.5.0 on `main`. Added: link to USAGE.md, a **Network use and privacy** section (rule 1.11: the mod contacts the zrok API and OpenZiti controllers; disclosed now), Cloth Config needed on a dedicated server too. |
| Description: purpose, why, what you need before downloading (rule 2) | ready | "Two ways to play", "How to use it", "Requirements", "Limitations". |
| Description: headers only as headers (rule 2.2) | ready | |
| Description: English | ready | |
| Description: no false affiliation (rules 1.8, 1.9) | ready | Credits name the SDK and e4mc as sources, not endorsers. The site footer has the "not associated with Mojang or Microsoft" line; consider adding it to the description too. |
| Description: links public and relevant (rule 5.4) | ready | All GitHub/website/zrok/openziti links. They point at `main`: merge the docs before publishing, or USAGE.md 404s. |
| Icon (`modrinth-logo.png`, 256x256) | check | Size fine. See item 3 above. |
| Gallery | wrong | See item 2 above. |
| Categories | missing | Not in the repo. Pick on the page: **Utility**, **Social**, plus **Management** or **Technology**. |
| Client side / server side | missing | Not in the repo. Set **client: required**, **server: optional** (a dedicated server needs it only to host over OpenZiti or zrok). `fabric.mod.json` has `"environment": "*"`, which matches. |
| License | ready | Apache-2.0: `LICENSE` file, `fabric.mod.json` `"license": "Apache-2.0"`, description footer. Set the same SPDX id on the page (rule 5.1). |
| Source link | ready | https://github.com/dovholuknf/openziti-mc |
| Issues link | ready | https://github.com/dovholuknf/openziti-mc/issues (there is a `bug.yml` issue form). |
| Wiki link | missing | Set to https://dovholuknf.github.io/openziti-mc/usage.html (the guide), or the site root. |
| Discord link | n/a | None. |
| Content disclosures (rule 5.9) | missing | Fill in on the page if asked: network access to user-chosen services (zrok API, OpenZiti controller) at game start, on saving a zrok token, on join/host/ping, and at exit; no telemetry, no ads. The description's "Network use and privacy" lists each. |
| Rule 1.12 (bypassing Mojang join restrictions) | ready | The mod keeps Minecraft's account check as it is: an Open to LAN world checks accounts, and a dedicated server does while `online-mode=true`. Say so if asked. |
| Rule 4 (rights to bundled code) | ready | Bundles the OpenZiti Java SDK (Apache-2.0) and our patched fork of it (`local-maven/`, `*-ozmc.*`). Credited in the description. Consider a line naming the patched SDK in the description's credits. |

## Versions (one per jar)

`scripts/publish.ps1` uploads one Modrinth version per jar, named `0.5.0.mc<band>`, with the game versions read from
the jar's `fabric.mod.json` (`custom.openziti:game_versions`).

| Jar | Status | Game versions | Loader | Java | Notes |
| --- | --- | --- | --- | --- | --- |
| `openziti-mc-0.5.0.mc1.20-1.20.4.jar` (module `mc-1.20.1`) | ready | 1.20, 1.20.1, 1.20.2, 1.20.3, 1.20.4 | fabric | 17 | Patched SDK `0.28.1-ozmc.1` (router pick + F3 router lines). `depends.minecraft` `>=1.20 <=1.20.4`. |
| `openziti-mc-0.5.0.mc1.20.5-1.21.11.jar` (module `mc-1.20.5`) | ready | 1.20.5 through 1.21.11 | fabric | 21 | Patched SDK `0.36.0-ozmc.2`. |
| `openziti-mc-0.5.0.mc26.1-26.1.2.jar` (module `mc-26.1`) | check | 26.1, 26.1.1, 26.1.2 | fabric | 25 | Upstream SDK `0.36.0`. Cloth Config 26.1.x. See item 5. |
| `openziti-mc-0.5.0.mc26.2.jar` (module `mc-26.2`) | check | 26.2 | fabric | 25 | Upstream SDK `0.36.0`. Cloth Config 26.2.x. |
| `openziti-mc-0.5.0.mc26.3.jar` (module `mc-26.3`) | check | 26.3 | fabric | 25 | Upstream SDK `0.36.0`. Cloth Config 26.3.x. |
| `openziti-mc-0.5.0.mc26.4.jar` (module `mc-26.4`) | check | 26.4 | fabric | 25 | Upstream SDK `0.36.0`. Cloth Config 26.4.173+ (26.3.x crashes on 26.4); Mod Menu 26.4 is beta only (`22.0.0-beta.2`). |

Per version: **version type** `release`; **featured** off (publish.ps1 sets `false`; tick the 1.20.5-1.21.11 one as
featured by hand if you like).

## Dependencies

| Dependency | `fabric.mod.json` | Modrinth upload (`publish.ps1`) | Status |
| --- | --- | --- | --- |
| Fabric Loader | `depends` `>=0.16.0` (1.x bands); 26.x: `>=0.18.4` (26.1, 26.2), `>=0.19.3` (26.3), `>=0.20.0` (26.4) | loader `fabric` | ready |
| Fabric API | `depends` `*` | required (`P7dR8mSH`) | ready. The mod's own code uses no Fabric API classes, but every doc and the installer expect it. Keep it required: dropping it is a change to test, not to make the night before. |
| Cloth Config | `depends` `>=<per version>` | required (`9s6osm5g`) | ready. Needed on servers too (the config loads in the main entrypoint). |
| Mod Menu | `recommends` | optional (`mOgUt4GM`) | ready |
| Java | `depends` `>=17` / `>=21` / `>=25` (26.x) | — | ready |

Rule 5.6 (all dependencies listed): met.

**Check after the upload, on every jar:** Fabric API and Cloth Config are listed as **required** dependencies, and Mod
Menu as **optional**. The Modrinth App installs a mod's required dependencies with it, and nothing else, and
[QUICKSTART.md](QUICKSTART.md) counts on that. Tried in the Modrinth App 0.24.2: the listed 0.4.1 brought only Fabric
API, so a 0.5.0 jar listed the same way would leave out Cloth Config and the game would not start.

## Mod metadata (`fabric.mod.json` template, 0.5.0 code line)

| Field | Status | Fix |
| --- | --- | --- |
| `id` `openziti`, `name` `OpenZiti MC`, `version` `0.5.0` | ready | |
| `description` | fixed on `claude/usage-and-launch-modjson` | Was "No firewall changes necessary when using OpenZiti instead of public TCP." (code line's `gradle.properties`); now the Modrinth summary, same as `main`. |
| `authors` | ready | "Clint (OpenZiti maintainer)". |
| `contact.homepage` | fixed on `claude/usage-and-launch-modjson` | Was the GitHub repo; now https://dovholuknf.github.io/openziti-mc/. Mod Menu shows it as Website. |
| `contact.sources`, `contact.issues` | ready | |
| `license` | ready | |
| `icon` `assets/openziti/icon.png` | ready | Present. Same art as the Modrinth icon, so item 3 applies. |
| `environment` `*` | ready | |
| `entrypoints.modmenu` | ready | |

## Release pipeline

| Item | Status | Fix |
| --- | --- | --- |
| `MODRINTH_TOKEN`, `MODRINTH_PROJECT_ID` secrets | check | `release.yml` needs both. Confirm they are set in GitHub before tagging. |
| Changelog | wrong | Generic text pointing at README and SETUP. Use `docs/CHANGELOG.md`. |
| Version names | ready | `0.5.0.mc1.20-1.20.4`, `0.5.0.mc1.20.5-1.21.11`, `0.5.0.mc26.1-26.1.2`, `0.5.0.mc26.2`, `0.5.0.mc26.3`, `0.5.0.mc26.4`, matching the GitHub asset names. |
| No version in two jars | ready | `publish.ps1` refuses to upload if a game version is in two jars. |
| Compat tests | check | `gradle/mc-module.gradle` says every band version is tested with `scripts/compat-test.ps1`. Rerun on the merged build before tagging. |
| `scripts/install-mods.ps1` | check | Follows the bands on the code line; confirm it downloads the 0.5.0 jars once they are on Modrinth. |

## Docs the description links to

| Page | Status |
| --- | --- |
| `docs/USAGE.md` (new) | ready on this branch; linked from README, the site nav (**Guide**), the site footer, the landing page and the Modrinth description. |
| `docs/CHANGELOG.md` (new) | ready on this branch; site page `changelog.html`. |
| `docs/INSTALL.md`, `ZROK2.md`, `SETUP.md`, `TROUBLESHOOTING.md` | on `main`. |

## Still open (not fixed here)

- Gallery upload and AI-origin check of the icon (items 2, 3).
- Categories, side settings, wiki link and disclosures on the Modrinth page (web form only).
- Merging the code line and building the jars; rerunning compat tests.
- `claude/website-docs-0.5.0` is 19 commits ahead of a docs layout older than `main` (docs at the repo root). Decide
  whether any of it is still needed; this branch builds on `main`.
- Videos ([VIDEO-PLAN.md](VIDEO-PLAN.md)): not needed to publish, but the overview is worth adding to the page later.
