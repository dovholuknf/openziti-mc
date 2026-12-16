# OpenZiti MC 0.5.1: manual test plan

For a human with Minecraft and a zrok account. One section per fix. Each has: how to see the problem on **0.5.0**, how
to check it is gone on **0.5.1**, and what you should see. Fix ids (G1, F2, ...) are labels for this plan only.

Conventions: "0.5.0 jar" is the released `openziti-mc` 0.5.0 build, "0.5.1 jar" the 0.5.1 build, both for the same
Minecraft version. Swap only the jar in `mods/`. Logs are `logs/latest.log`. Close every client and server you start
as soon as its check ends.

Run it on release-candidate 0.5.1 jars, before 0.5.1 is published. Each jar covers a range of Minecraft versions
(for example the 1.20.5 jar runs 1.20.5 to 1.21.11); use the one for the version you test.

## Needed once

- Minecraft 1.21.4 (any version up to 1.21.11 for the Open to LAN screen) and a 26.x install (26.1 or newer) for G1.
- For the SDK checks: also a Minecraft 1.20.1 install (the Java 17 jar).
- A zrok account token and one enrolled OpenZiti identity.
- A dedicated server folder for 1.21.4 with Fabric, Cloth Config and the mod (see `docs/SERVER-GUIDE.md`).

## Behavior change in 0.5.1 (read first)

**A dedicated server now refuses to start when the OpenZiti controller is not Active within 15 s (F1).** On 0.5.0 it
started, with a warning, and a context that never became Active was kept. On 0.5.1 the start fails with
`the OpenZiti controller did not answer within 15s (status ...). Check the identity and the network`. This is
deliberate (fail closed). Expect it if your controller is down or the identity is wrong; do not read it as a regression.
Section F1 shows how to see it.

---

## Correctness

### G1. 26.x Host World no longer freezes the game

Where: Minecraft 26.x, single player world, **Host on OpenZiti / zrok...** screen (Host World).

0.5.0 (problem):
1. Start the 26.x client with the 0.5.0 jar. Open a world, Esc, open the host screen, pick network **zrok**, a share
   name that does not exist yet (a fresh name, so zrok must reserve it), and press **Start**.
2. Watch the window and the F3 frame counter, or drag the window.

0.5.1 (check):
1. Same steps with the 0.5.1 jar and another fresh share name.

What you should see:
- 0.5.0: the game freezes (no redraw, window "Not responding") for the whole reserve and context load, up to 30 s plus
  15 s. A cold context that is not Active in time fails the start.
- 0.5.1: the **Start** button turns grey and reads `Preparing zrok...` (the network's label) while the screen keeps
  drawing and the window stays responsive. When it finishes the world opens and hosts.
- Press Esc during `Preparing ...`: the screen closes, the world does not open to the network, nothing is saved to
  zrok2 or the settings, and `logs/latest.log` has `Host start on ... dropped: ...` at INFO, no error toast.
- Open to LAN on 1.21.4 behaves the same as before (it already prepared off-thread); check it still works, including
  the `Preparing ...` button.

### F2. Voice fail-closed fallback follows the play connection

Needs a voice mod that uses the mod's voice hook (Simple Voice Chat) on both ends, over a Ziti server.

0.5.0 (problem):
1. Join a Ziti server with 0.5.0 and voice working. In the multiplayer list, make a server-list ping to another Ziti
   server (open the list, wait for a refresh) and let that ping's connection close, so the last dial is a closed ping.
2. Reconnect voice (or leave and rejoin the server while the list is refreshing).

0.5.1 (check): same, with the 0.5.1 jar.

What you should see:
- 0.5.0: voice can fall back to plain UDP (a direct connection to the server's real address) because "the last Ziti
  channel" is the closed ping. That is the case voice is meant to refuse.
- 0.5.1: voice still goes over Ziti or does not connect; it never sends plain UDP while the play connection is Ziti.
  Confirm with a packet capture or by blocking the server's plain UDP port: voice must still work on Ziti or stay
  off, never use the open port.
- No player-visible change otherwise: join a Ziti server, voice works, leave, rejoin. Check that still works. This
  fix is timing dependent and hard to show by eye; the unit test `VoiceAddressTest` covers the logic.

### F1. A controller that is not Active is refused, not cached

BEHAVIOR CHANGE (see top): the dedicated server does not start.

0.5.0 (problem):
1. Take an identity file and point the controller at nothing: stop the controller, or block it in the firewall, or
   use an identity whose `ztAPI` is a host that does not answer.
2. Start a dedicated server with the 0.5.0 jar and `identityPath` set to that identity.
3. After 15 s read `logs/latest.log`.

0.5.1 (check): same, with the 0.5.1 jar.

What you should see:
- 0.5.0: `Ziti context did not reach Active within 15s; current status=..., dials may fail`, the server then starts,
  and the dead context stays cached. Restoring the controller does not help until you restart the game.
- 0.5.1: after 15 s the start fails with
  `the OpenZiti controller did not answer within 15s (status ...). Check the identity and the network`, and the server
  does not come up. The log number comes from the real timeout, not a fixed string.
- Fix the controller (or the identity) and start again with no game restart: it connects, because nothing dead was
  cached.
- On a client: Add Server on an unreachable controller shows the same message in the failure screen instead of a
  later vague dial failure.

### F3. A replaced host start stays quiet; no `catch (Throwable)`

0.5.0 (problem):
1. 1.21.4 Open to LAN, network zrok. Press **Start**. While it still says `Preparing ...`, press Esc and open the
   screen again and press **Start** again (a later start replaces the first).

0.5.1 (check): same, with the 0.5.1 jar.

What you should see:
- 0.5.0: an error to the player, `zrok hosting failed: a later host start replaced this one`.
- 0.5.1: no error shown; the log has the INFO line `Host start on ... dropped: ...`; the second start finishes and
  hosts normally.
- Real errors still show: hosting on zrok with a wrong account token shows `zrok hosting failed: ...` with the true
  cause (no `java.` text sniffing).

### R7. A refused zrok share remake does not crash a dedicated server

0.5.0 (problem):
1. Dedicated server, network zrok. In the zrok console (or with `zrok2 create share`) make a share with the server's
   share name yourself, not through the mod, so the mod has no record of it.
2. In `config/openziti.json` flip `zrok2ShareOpen` (true to false or the reverse) and set `zrok2RemakeShare` to
   `true`.
3. Start the server with the 0.5.0 jar.

0.5.1 (check): same files, 0.5.1 jar.

What you should see:
- 0.5.0: crash report, `Failed to initialize server`, with `zrok2 share '...' was made outside this game, so the mod
  ...`.
- 0.5.1: the server stays up as a normal server with nothing listening on zrok. The log has one line,
  `Not hosting on <label>: zrok2 share '...' was made outside this game ... Delete it with zrok2 delete share`. No
  crash report. Delete the share with `zrok2 delete share <token>`, restart: it hosts again.
- On a client (Open to LAN, not a dedicated server) the same refusal still shows as an error to the player.

### G4. The compat harness fails, not passes, when reflection breaks

Only for people who run `scripts/compat-test.ps1`.

0.5.0 (problem): temporarily rename the `hostedShare` target method the harness calls (or run the harness against a
jar where `ZitiMc.zrok2Error` is renamed), then run the compat test.

0.5.1 (check): same, with the 0.5.1 harness.

What you should see:
- 0.5.0: `zrok-host` / `lan-host` PASS with detail `hosting error: java.lang.NoSuchMethodException...`.
- 0.5.1: a FAIL named `harness-reflection` with `harness cannot reach ZitiMc.<method>(): ...`, and `zrok-host` /
  `lan-host` do not pass.
- Unrenamed, a normal run still passes, and `neg-controller-down` now passes only on a refusal (it fails if the dead
  controller returns a context).
- No player-visible change; check that a normal `compat-test.ps1` run on one version is green.

---

## Cleanup

Mostly invisible. Each line: "no player-visible change; check X still works". One item is visible (the installer text).

- **Dead code and pre-release migration removed** (J1-J3, R4-R6, R9, R10, D8 parts): the `serversDat: pending` finish in
  `Upgrade`, ledger reads of pre-release rows (bare-token grants, plain-string runs and pending shares, `accessRows`),
  unused accessors. No player-visible change on a 0.5.0 install or a fresh one. Check that a 0.5.0 install still starts,
  hosts on zrok, and that `config/openziti/zrok2-ledger.json` keeps its rows (it is read, not rewritten differently).
  Edge: a ledger written by a **0.5.0 pre-release** is no longer migrated. Nobody should have one; do not test it.
- **Upgrade from 0.4.x still works.** This is the one worth a real check, because the cleanup touched `Upgrade`:
  1. Fresh Minecraft folder with the 0.4.x jar, one OpenZiti server in the list, `config/openziti.json` with
     `identityPath`, `serverEnabled`, `serviceName`. Start and quit.
  2. Swap in the 0.5.1 jar and start. Expect the upgrade toast, a backup folder named in it, the server entry tagged
     OpenZiti, and `config/openziti.json` in the 0.5.x shape.
- **Installer and setup text** (`scripts/install-mods.ps1`, `setup-ziti.ps1`; visible, Windows PowerShell):
  - 0.5.0: the installer says "the four required Fabric dependencies", ends with "all five jars", and tells you to go to
    `Mods -> OpenZiti MC -> Configure` and to set a service name.
  - 0.5.1: it says "OpenZiti MC, Fabric API, Cloth Config and Mod Menu", "all four jars", marks the identity step
    "(optional)" and says zrok needs no identity file, and ends with Add Server / Open to LAN steps. It also picks the
    newest **release** build of each dependency, not a beta that sorts first. `setup-ziti.ps1` step 3 now says to write
    `config/openziti.json` on a dedicated server.
  - Run `install-mods.ps1` against a scratch mods folder (a throw-away `-ModsDir` or a copy of your profile); say no
    at the download prompt if you only want to read the text.
- **Docs removed**: `VIDEO-PLAN.md`, `blog-plan.md`, `blog-zrok2-control-plane.md` and `MODRINTH-CHECKLIST.md`
  are gone. Check the links in `docs/` you use still open.
- **CHANGELOG**: 0.5.1 text for clearer zrok messages. Read it once for accuracy against what you saw in the sections
  above.
- **Gradle `gradle.properties` for 1.20 to 1.20.4**: a version bump only. Check that the 1.20.1 jar still loads
  (title screen, Multiplayer opens) if you have that version; the full compat run covers the rest.

## Release process (R1, R3)

DRY RUN ONLY. `scripts/publish.ps1` has no dry-run switch and talks to Modrinth and GitHub, so never run it with real
tokens for this test. Do not publish, upload or tag anything. Everything below runs locally with no credentials.

### R1. `publish.ps1` is resumable; the GitHub release stays a draft until every jar is up

0.5.0 (problem, by reading, not by running): in 0.5.0 `publish.ps1` created the GitHub release with `draft = false`
before uploading, and a second run after a partial failure failed on the Modrinth duplicate `version_number` or on a
second release for the same tag. Do not try to reproduce this against real services. To see it, read the 0.5.0
`scripts/publish.ps1` step 5: `draft = $false` is in the create body.

0.5.1 (check), from a checkout of the 0.5.1 source, PowerShell 7:
1. Run `pwsh scripts/test/publish-resume.test.ps1`. It replaces `Invoke-RestMethod` with a stub (no network, no tokens),
   builds three fake jars in a scratch folder, and runs `publish.ps1` against the stub.
2. Read the output lines.

What you should see:
- Every line starts with `ok`, and the last line is `ALL PASS`; exit code 0. Any `FAIL ...` line is a defect.
- The lines cover: a clean run (3 Modrinth versions, 3 assets, release published); a failure at each Modrinth upload
  then a re-run that finishes without a duplicate; a failure at each asset upload that leaves the release a draft, then
  a re-run that reuses the draft and does not create a second release; a failure at publish that leaves a draft with all
  assets, then a re-run that uploads nothing and publishes; a wrong-size asset that is deleted and re-uploaded; and a
  re-run of a finished release that writes nothing.
- In `scripts/publish.ps1` step 5 the create body now has `draft = $true`, and the release is
  flipped to `draft = $false`
  with a PATCH only after the last asset. While it is a draft, `releases/latest` (which `scripts/install-mods.ps1`
  reads) does not see it, so users never get a half-attached release.
- On a real run (the maintainer's call, not part of this plan), the log lines to expect are `Modrinth: <version>
  already exists ..., skipping.`, `reusing release id ... (draft=True)`, `GitHub: <jar> already attached, skipping.`,
  `GitHub: replacing incomplete or different <jar> ...`, and `Every asset is up; publishing release <tag> ...`.

### R3. The relocation smoke test runs in the release workflow

0.5.0 (problem): `scripts/ShadowKotlinSmoke.java` existed but nothing ran it,
  so a class missed by relocation could ship.
`.github/workflows/release.yml` had no such step.

0.5.1 (check):
1. Build one release jar, for example `./gradlew :mc-1.21.4:build` (a normal build, not a publish), then run what the
   workflow runs, on the jar in `mc-1.21.4/build/libs` (not the `-dev`, `-dev-shadow` or `-sources` jar):
   `java -cp mc-1.21.4/build/libs/openziti-mc-<version>.mc1.21.4.jar scripts/ShadowKotlinSmoke.java`
2. Open `.github/workflows/release.yml` and find the step `Smoke-test relocation on the release jar` in the build job
   (after the build, per matrix entry).

What you should see:
- The smoke prints its checks (jackson-kotlin, coroutines, jjwt, BouncyCastle, okhttp,
  libsodium; libsodium is skipped on a
  26.x jar) and exits 0. If a third-party class is left at its own name it lists it and exits non-zero.
- The workflow step loops over every release jar of that matrix entry, prints `Smoke test: <jar>`, and throws
  `Relocation smoke test failed on <jar>` on a non-zero exit, so a bad jar fails the build job before anything is
  published. Do not trigger the workflow to check this; reading the step is enough, and its first real run is the next
  tag build.

## Locks, rendering and test harness (F4, F5, G3, G5)

### F4. Locks: one slow identity no longer blocks the others; `LAN_HOST` is atomic

0.5.0 (problem): `ZitiMc` held `synchronized (OPENZITI)` across a `.jwt` enrollment and the 15 s warm-up, and
`synchronized (ZitiMc.class)` across zrok REST calls, so one slow load stalled every other dial and the host plan.
1. Have two servers in the Multiplayer list on two different OpenZiti identities (set per server in Edit Server), one
   identity pointed at a dead controller (it takes 15 s to give up).
2. With the 0.5.0 jar, press the join button on the dead-controller server and, at once, on the healthy one.

0.5.1 (check): same with the 0.5.1 jar.

What you should see:
- 0.5.0: the healthy server's join waits until the dead one has given up (about 15 s) before it connects.
- 0.5.1: the healthy server connects at normal speed while the dead one is still trying; the dead one then fails with
  `the OpenZiti controller did not answer within 15s ...` (see F1).
- Also try joining the same dead identity twice at once: the second waits for the first (same key), it does not start a
  second load.
- The zrok side (one shared environment) still serializes on purpose; Open to LAN on zrok still works.
- The lock order is now written once in the `ZROK_LOCK` comment in `ZitiMc.java`, and `LAN_HOST` is an
  `AtomicReference`. Otherwise no player-visible change; check that join, Open to LAN and a dedicated server start still
  work. Unit tests `KeyedLocksTest` and `LockingTest` cover the logic.

### F5. `afterPublish` gives up after 120 s

0.5.0 (problem): a listener's late result waited forever on a daemon thread if its publish call never reported. Not
reproducible by a player without a debugger.

0.5.1 (check): no player-visible change; check that hosting still works: Open to LAN on zrok (1.21.4) and a dedicated
server both host and accept a join.

What you should see:
- Normal hosting is unchanged. Only in a stuck case the log gets, after 120 s,
  `The publish for listener attempt <n> did not report within 120s; giving up on it`. Do not try to force it.

### G3. The Start button no longer does file I/O every frame

Where: Open to LAN (1.21.4) and Host World (26.x), network **OpenZiti**.

0.5.0 (problem): the Start button state was recomputed every frame, with several file checks and a new tooltip each
time. Visible only as wasted work (a profiler, or a slow disk). Nothing to see by eye.

0.5.1 (check): the button must still enable, disable and relabel when its inputs change. On each screen:
1. Choose network **OpenZiti** with no identity chosen: **Start** is disabled with its tooltip.
2. Pick an identity file with the identity picker: **Start** enables.
3. Pick a file that is not an identity, or one that does not exist: **Start** disables and the picker shows its error.
4. Delete the identity file on disk while the screen is open, then click in the picker: the state updates.
5. Switch network to **zrok** and back; type in the service or share name and token fields.
6. Press **Start**: label becomes `Preparing ...` and the button is grey until it finishes (see G1).

What you should see:
- Every change above updates the button at once (within a frame or two of the change). The risk of this fix is a
  stale button: a Start that stays grey after you fixed the input, or stays enabled after you broke it. Report any.
- Not covered by the gate: a file changed on disk with no click in the screen may not refresh until you touch a field.
  That is expected.

### G5. Harness tests now assert one outcome

Only for people who run `scripts/compat-test.ps1` (run it on one version, for example 1.21.4).

0.5.0 (problem): `neg-identity-utf16` and `neg-controller-down` passed on either outcome (accepted or refused).

0.5.1 (check):
1. Run `scripts/compat-test.ps1` for one version and read the `neg-identity-utf16` and `neg-controller-down` lines.

What you should see:
- `neg-identity-utf16` passes with `1.4 read the file; stopped at the dead controller: ...`. It FAILS with
  `1.4 refused a UTF-16 identity the mod is meant to read` if the mod rejects a UTF-16 identity file.
- `neg-controller-down` passes with `2.1 refused: ... after <ms>ms, nothing cached`, in about 15 s. It FAILS if the
  refusal does not name the controller, takes over 25 s, or a second `openZitiContextOrNull` returns a cached context.
- No player-visible change. Note: the harness was not run in game by the author; if either check fails on a good jar,
  the check is wrong, not the mod: say so.

## Log and error text

### Stale "Add Server" text in zrok errors

0.5.0 (problem): get zrok into the "not set up" state: move `~/.zrok2` aside, clear `zrok2AccountToken` in
`config/openziti.json`, then join a zrok share (or host on zrok). The disconnect screen says
`Enter your zrok enable token on Add Server or Open to LAN, or run zrok2 enable.`

0.5.1 (check): same steps. What you should see: the text names the screens that exist in the version you run:
`Enter your zrok enable token in the game (Add Server, Open to LAN, or Host on OpenZiti / zrok... on 26.x), or run
zrok2 enable.` The "environment no longer exists" message (delete the environment in the zrok web console, then host)
carries the same wording.

### Leftover access that is already gone logs at INFO, not WARN

0.5.0 (problem): join a zrok share, kill the game (no clean quit), delete that share in zrok, start again and join the
same name. `logs/latest.log` has `WARN Earlier zrok2 access ... not removed; kept for the next start: ...`.

0.5.1 (check): same. You should see `INFO Earlier zrok2 access ... is already gone or not removable; start-up checks it`
and no WARN for a share that is gone. A leftover that fails for another reason (zrok unreachable) still WARNs.
Hard to stage; if it does not reproduce in one try, treat it as "no player-visible change; check that joining twice
works".

### No "multiple SLF4J providers" warning on a dedicated server

0.5.0 (problem): start the 1.21.4 dedicated server with the 0.5.0 jar and read the first 100 lines of
`logs/latest.log`: `SLF4J: Class path contains multiple SLF4J providers` (the jar bundled `slf4j-simple`).

0.5.1 (check): same with the 0.5.1 jar. The warning is gone. Also check that OpenZiti log lines from the SDK still
appear (host or join once; look for `[ziti-sdk]` or `org.openziti` lines), so the exclude did not silence logging.
On a client, no change is expected.

## Structural cleanup

Mostly refactors (classes moved or split, magic numbers named). The risk is a regression, so the plan is a short
smoke path plus the few visible or behavioral items. Test thoughtfully, not exhaustively. Not done in
0.5.1: parts of D2.

**Not run, only compiled:** the compat probes (`scripts/compat-test.ps1`) and the upgrade PowerShell scripts
(`scripts/upgrade-test.ps1`) were changed in 0.5.1 and built, never run. If you have time, run each once and say so.

### Behavior change: legacy server-list entries and the `zrok2Mode` fallback (D7)

Two things, both about a 0.4.x or early 0.5.0 file.

**1. `zrok2Mode` is a read-only fallback.** The key is read when `serverNetwork` is blank, and never written or
deleted. So a 0.5.0 config with `zrok2Mode: true` and a blank `serverNetwork` still **hosts on zrok**.
1. 1.21.4 dedicated server, 0.5.1 jar, `serverEnabled: true`, `zrok2Mode: true`,
   `serverNetwork: ""`, a zrok enable token. Start it. It reserves a zrok share and logs it, as 0.5.0 did.
2. Set `serverNetwork: "openziti"` (needs an identity): it now binds OpenZiti. Set `"zrok"` to host on zrok.
3. Quit. The `zrok2Mode` key is still in `config/openziti.json`, unchanged.

**2. No more guess for one-word server names.** On 0.5.0 a saved entry with no network and a one-word address
(`myserver`) was dialed as an OpenZiti service, or as a zrok share when `zrok2Mode` was on. On 0.5.1:
1. Edit `servers.dat` (or use a 0.4.x file) so an entry has no network tag and the address `myserver`. Or on 1.21.4 use
   **Direct Connect** with `myserver`.
2. Join it. The join fails with `This server has no Network chosen. Edit the server and pick a Network.` The server list
   shows the same line.
3. Press **Edit Server** on that entry: the Network is prefilled with **Internet**. Pick OpenZiti or zrok, **Done**, and
   the join works.
4. A dotted or ported address (`play.example.com`, `myserver:25565`) is still plain Internet; a zrok share name from
   the mod (starts with the mod's zrok prefix) is still zrok.
The 0.4.x upgrade tags its old entries OpenZiti, so an upgraded list is not affected.

### Mod Menu status lines show text, not raw keys (D19)

0.5.0 (problem): not a bug there. 0.5.1 moved the status lines into the language file, so a missing key would show.
Check: Mods, OpenZiti MC, settings. Read the OpenZiti identity, zrok and connection lines in each state you can reach:
no identity (`none yet`), identity found (`found`), zrok not set up (`not set up`) and set up, and the connection line
before any join (`not started`) and after (`connected`).
You should see words such as `OpenZiti identity: found`, never `text.openziti.status.identity`.

### Open to LAN publish (D4, D2)

1.21.4, a single player world, Open to LAN, network **zrok**, a fresh share name, **Start LAN World**. You should see
the hosting chat line and a friend (second account or second client) can join. Repeat with network **OpenZiti** and a
service name and identity. Also on a 1.21.4 `/publish` from a world with cheats on. On 26.x use Host World (G1).
Why: the Ziti listener bind moved into `ZitiListener` and the mixins only hook it.

### Dedicated-server bind (D4)

1.21.4 dedicated server with `serverEnabled: true`: once with `serverNetwork: "openziti"` (identity and service set up)
and once with `"zrok"`. Both should log a bind and accept a join from a client of the same network. Close the server.

### A zrok join to a closed share shows a short reason (D2)

0.5.0 vs 0.5.1: the server list entry for a zrok share that does not list you, and a share that does not exist:
1. Add a server on network zrok with a share name you hosted on another account as **closed** and without your email.
2. Open Multiplayer.
Expected on 0.5.1: the entry's line is short: `No access to this share. Ask the host to add your email.`
A made-up name and a share you never joined both show `Join once to see this world's status.` (list pings do not
make an access, so the list cannot tell them apart). The text `No zrok share has this name.` appears only after you
press Join on the made-up name. Pressing Join gives the full sentence on the disconnect screen: `The host has not allowed your zrok
account to join this world. Ask them to add your zrok account's email to the world's friend list.` An invalid name
(capitals, spaces) gives `Not a share name: use lowercase letters, digits, dashes.` No stack trace or raw status in
the list. The behavior should match 0.5.0; the code that makes it moved into `ZrokDial`.

### Other: no player-visible change; check X still works

- D5 `Zrok2Mode` split (`remakeShare`, `syncGrantsInParts`, `reportLeftovers`): host on zrok, change closed to open and
  accept **Remake Share**; the share is remade and the log says so. Add and remove a friend email and host again.
- D1 `ContextRegistry` and `ShareHost`, D10 `UpgradePlan`: covered by the host, join and 0.4.x upgrade checks. After a
  zrok host start, stop and start again in the same session; the second start must work.
- D2 (`ZrokStatus`, `Toast`, `VanillaWidgets`): a bad zrok enable token (type `abc` on Add Server or Open to LAN) gives
  a toast `zrok setup failed` with `Check the enable token.` and no raw HTTP text. If a vanilla button is not found, the
  log says so, and the Edit Server, Open to LAN and 26.x Host buttons must sit where they did on 0.5.0.
- G6 compat probes go through `ModApi`: see "Not run" above.
- D13 `IdentityFiles` split into `IdentityFiles`, `IdentityText`, `JwtEnrollment`: pick an identity `.json` and a `.jwt`
  in the identity picker (a `.jwt` is enrolled). A bad file is refused with the same message as before.
- D17 `catch (Throwable)` narrowed to `Exception | LinkageError`: no visible change. Skim one failed start (wrong
  identity path): a clear error, no crash, the game still starts to the title screen.
- D18 router-bind wait wakes on close: host on OpenZiti, then stop the world. It stops at once, not after a sleep.
- D3/D6/D9/D11/D12/D14-D16/D20-D22 (naming, constants moved to `Timeouts`, `ModLog`, `ModPaths`, `HostForm`,
  `IdentityPicker`, voice classes tidy): run **one** voice check (join, hear each other, over a Ziti server) and the
  0.4.x upgrade check from Cleanup.
- Docs: `docs/DESIGN.md`, `SERVER-GUIDE.md`, `ZROK2.md` and the server slides now call `zrok2Mode` a legacy fallback.
  Read the `serverNetwork` lines once and check they match the section above.

## OpenZiti SDK 0.36.1

What changed: the mod uses `ziti-sdk-jvm` 0.36.1, and the two mixins that worked around SDK bugs
(`ZitiChannelConfigMixin`, `ZitiSocketChannelMixin`) are removed. The Java 17 band (Minecraft 1.20.x) uses the SDK fork
`0.28.1-ozmc.2`, which carries the same fix.

These checks have no automated cover: the module tests do not reach the remote-close drain.

Test the bands in this order: **1.20.1** (Java 17, `0.28.1-ozmc.2`) first, then one **1.21.x**, then one **26.x**. Use
the same world and server on each. Swap only the jar (0.5.0 or 0.5.1). Close every client and server when a check ends.

### 1. A server that refuses you shows its reason

Why it matters: the SDK bug could turn the server's own disconnect text into a generic `Disconnected`.

0.5.0 (see the problem): join an OpenZiti or zrok server that refuses you. The easy way is a version mismatch: run the
server on one Minecraft version and join with a client of another version (the server refuses it), or turn on the
server's whitelist (`/whitelist on`) and join with an account that is not on it.
In 0.5.0 you may see the generic `Disconnected` screen, or only the log line, not the server's reason. It may not
reproduce every time; try three joins.

0.5.1 (check): the same join.

What you should see:
- 0.5.1: the disconnect screen shows the server's own reason (`Outdated server!`, `You are not white-listed on this
  server!`, or the text the server sent). Not a bare `Disconnected`.
- `logs/latest.log` shows the same text and no `Netty` or `ClosedChannelException` stack trace.
- If 0.5.0 already shows the reason, say so. The bug is timing dependent, and 1.20.1 on the fork is where it is most
  likely to differ.

### 2. Rejoin a working server in the same session

0.5.0 (see the problem): join a working Ziti server, play a minute, **Disconnect**, then join the same server again
without closing the game. Repeat three times. Look for a hang on `Connecting...`, a timeout, or a failed second join.

0.5.1 (check): the same.

What you should see:
- 0.5.1: every rejoin gets in within a few seconds. No hang, no `Connection closed` on the second or third join.
- Try one more: join, then **Reconnect** from the pause menu (a new connection).
- On 1.20.1 look at the log after each disconnect: the connection closes cleanly. This exercises the untested drain.

### 3. A long play session with chunk loading

Why it matters: the removed mixins touched `autoRead`, the Netty setting that applies backpressure. A mistake there
shows up under load, as stalls or dropped connections.

0.5.0 (baseline): join a working server and fly (creative, or an elytra) in one direction for 10 minutes so new chunks
keep loading. Watch for rubber-banding, frozen chunks and a `Timed out` disconnect.

0.5.1 (check): the same, at the same speed, on the same server.

What you should see:
- 0.5.1: chunks keep loading, no freezes of more than a second or two, and no disconnect. The F3 ping stays near what
  0.5.0 showed.
- A clean 10 minutes on each of the three bands is the pass. Anything slower than 0.5.0, or any disconnect, is a
  failure to report with `logs/latest.log`.
- If you only have time for one band, use 1.20.1: it has the fork and the least test cover.
