# Developing OpenZiti MC

## Repo layout

```
common/            all Java sources, Mixins, and resources, shared by every Minecraft version, and the
                   fabric.mod.json template
common/src/compat/ version-specific source dirs, where the Minecraft API changed (DESIGN.md)
gradle/            mc-module.gradle, the one build script every mc-* module uses
mc-<version>/      one module per Minecraft version: only gradle.properties (Minecraft, Java, Fabric API,
                   Cloth Config, Mod Menu, and OpenZiti SDK versions, the compat dirs, and for a release
                   module, its band)
compat/            the compatibility harness that runs one jar on other Minecraft versions
local-maven/       the patched OpenZiti SDK jars (DESIGN.md)
scripts/           install, build, release, compatibility, and website scripts
site/              the website's template, styles, script, font, and landing page (see "Website" below)
setup-ziti.ps1     OpenZiti network setup (SETUP.md)
```

Each `mc-<version>` module compiles `common/` against that version's Minecraft. `settings.gradle` lists the modules.
Only the band modules are released: `mc-1.20.1` (1.20 to 1.20.4), `mc-1.20.5` (1.20.5 to 1.21.11), `mc-26.1` (26.1
to 26.1.2), `mc-26.2`, `mc-26.3` and `mc-26.4`; `scripts/list-modules.ps1 -Release` lists them. The others compile in CI so an API change shows up early.

The OpenZiti SDK is [ziti-sdk-jvm](https://github.com/openziti/ziti-sdk-jvm) (`ziti` and `ziti-netty`), bundled into
each jar from `local-maven/`: 0.28.1-ozmc.2 for the Java 17 band, 0.36.1-ozmc.1 for the Java 21 band. The 26.x jars
bundle upstream 0.36.1. Netty is not bundled; the game's own is used.

## local-maven/

`local-maven/` is a Maven repository committed to the repo. It holds our patched builds of the OpenZiti Java SDK
([ziti-sdk-jvm](https://github.com/openziti/ziti-sdk-jvm)), the `ziti` and `edge-api` artifacts:

- `0.28.1-ozmc.1`, a fork of 0.28.1, the last release that runs on Java 17. The 1.20 to 1.20.4 jar uses it.
- `0.36.0-ozmc.2`, a fork of 0.36.0. The 1.20.5 to 1.21.11 jar uses it. The 26.x jars use upstream 0.36.0.

Why it exists: upstream binds and dials on whichever edge router answers first. The patch waits a short settle window,
then picks the router with the lowest measured latency, logs the pick, and exposes it through `org.openziti.ZitiRouters`
so the F3 screen can show the entry router. Details are in [DESIGN.md](DESIGN.md#patched-openziti-sdk).

`gradle/mc-module.gradle` adds the folder as a Maven repository and picks the `-ozmc` version for the 1.x modules. The
jars are bundled into the mod jar, so nobody needs the folder at run time, only to build. Pass `-PupstreamZiti` to build
against the upstream release instead, for example to check whether the patch still matters.

## Build

Gradle needs a Java 25 JDK (Loom 1.19), which the 26.x modules also compile with; Gradle's toolchain support
downloads the Java 17 and 21 JDKs the other modules compile with.

```
./gradlew --configure-on-demand :mc-1.20.1:build :mc-1.20.5:build   # the two 1.x release jars
./gradlew --configure-on-demand :mc-26.1:build :mc-26.2:build :mc-26.3:build :mc-26.4:build   # the four 26.x jars
./gradlew :mc-1.21.4:build                                           # one module
./gradlew build                                                      # every module
```

The release jars land in each band module's `build/libs`, named for the band:
`openziti-mc-<version>.mc1.20-1.20.4.jar`, `.mc1.20.5-1.21.11.jar`, `.mc26.1-26.1.2.jar`, `.mc26.2.jar`, `.mc26.3.jar`
and `.mc26.4.jar`; any other module's jar is named for its own version. Ignore the `-sources` and `-dev-shadow` jars next to them.

`scripts/build.sh` finds a JDK and runs Gradle with it, for shells where `JAVA_HOME` is not set.

## Test a jar on other Minecraft versions

`scripts/compat-test.ps1` runs a built jar in a production Fabric install of each target version, with that
version's own Fabric API, Cloth Config, and Mod Menu, and fails on any Mixin, linkage, or runtime error. It opens the
Network screens, and with `-ServerHost` or `-LanHost` it hosts a live zrok share from a dedicated server or an Open
to LAN world and joins it from a client. A version joins a band only after it passes. See `compat/README.md`; the
results that set today's bands are in `compat/BANDS.md`.

## Run a dev client and server

```
./gradlew :mc-1.21.4:runServer   # dedicated server, runs in run-server/
./gradlew :mc-1.21.4:runClient   # client, runs in run/
```

Every module shares the `run/` and `run-server/` folders at the repo root. The dev client hosts and joins through
the screens like a real one. For the dev server, put its identity at `config/openziti/identity.json` under
`run-server/` and set `serverEnabled` in its `config/openziti.json` ([HOSTING.md](HOSTING.md#a-dedicated-server)).
The dev client plays as an offline `Player###`, so on the dev server set `online-mode=false` in `server.properties`
and accept the EULA. An Open to LAN world checks Microsoft accounts the same way, so a dev client cannot join another
dev client's world:

```powershell
(Get-Content .\run-server\server.properties) -replace '^online-mode=true','online-mode=false' |
    Set-Content -Encoding UTF8 .\run-server\server.properties
"eula=true" | Set-Content -Encoding UTF8 .\run-server\eula.txt
```

Leave `online-mode=true` on any server real players use.

## Release

Pushing a tag `v<version>` runs `.github/workflows/release.yml`: one build per release module, then
`scripts/publish.ps1` creates the GitHub Release and one Modrinth version per jar, tagged with every Minecraft version
in its band. `publish.ps1` also runs locally: it builds the release modules, or takes prebuilt jars with
`-ArtifactsDir`. The tag must match `mod_version` in
`gradle.properties`.

## Website

The website is built from the markdown files in this repo by `scripts/build-site.sh` and published to GitHub Pages by
`.github/workflows/pages.yml`, which only calls the script. Edit the markdown, not the HTML.

Preview it locally (needs Node.js 18 or later, and bash; on Windows use Git Bash):

```
./scripts/build-site.sh            # writes _site/
./scripts/build-site.sh --serve    # writes _site/ and serves it at http://localhost:8000
```

`--base-url` sets the site's address for links and social previews; the workflow passes the GitHub Pages URL.
`--help` lists the other options. The workflow needs **Settings, Pages, Source: GitHub Actions** in the repo.

The doc pages come from the markdown files listed in `scripts/build-site.mjs`. The landing page is
`site/index.html`; it fills in the Minecraft version range and count from the release bands (`mc_band` in
`mc-*/gradle.properties`, or `settings.gradle` when no module has one), the mod version from
`gradle.properties`, and the game cards from the table in `GAMES.md`. `site/style.css` is inlined into every page,
so no request blocks the first paint. Headings use Russo One (SIL OFL 1.1, `site/fonts/OFL.txt`), served from the
site itself. `site/site.js` prefetches a page when the pointer rests on its link or a finger touches it, and
`@view-transition` in the CSS cross-fades page changes.
