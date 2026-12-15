# Negative and failure scenarios for 0.5.0

Covered now means an automated probe asserts it. The existing probes (`CompatProbe`, `CompatProbeClient`,
`CompatChecks`, `LiveJoinProbe`, `NetworkScreensProbe`, run by `scripts/compat-test.ps1`) check the happy paths only:
title/config/multiplayer screens render, mixins apply, linkage resolves, the resolver mixin resolves a bare name,
`lan-host` and `live-join` succeed on a live share. No probe asserted a failure until `NegativeProbe` (below). The repo has no unit tests.
Where a branch not yet merged owns the behaviour, it is named; the check is written against the merged release.

Priority: **B** = release blocker (probe before 0.5.0), **L** = later.
"Probe" column: **missing** unless a probe name is given. "Offline" means it needs no controller or share, so it runs
in the plain compat client/server and costs no live slot.

## 1. Identity (OpenZiti network)

| # | Scenario | Expected | Covered | Pri |
|---|----------|----------|---------|-----|
| 1.1 | `identityPath` file missing | Join/host fails with "identity file not found" naming the path; no crash, no hang | neg-identity-missing PASS | B |
| 1.2 | Non-enrolled JSON (valid JSON, no `ztAPI`/`id`) | Clear "not an identity" error, game stays up | neg-identity-empty/-not-enrolled/-json-array PASS | B |
| 1.3 | Bare PEM / `.p12` / garbage bytes | Same clear error, no stack trace to the player | neg-identity-bare-pem/-garbage/-p12 PASS | B |
| 1.4 | UTF-16 (BOM) identity JSON | Loaded, or a clear encoding error; never a silent empty context | neg-identity-utf16 PASS (loads) | L |
| 1.5 | `file://` reference in `identityPath` | Resolved or rejected with a clear message; never read as a relative path that does not exist | neg-identity-file-url PASS (InvalidPathException, names the path) | B |
| 1.6 | `.jwt` already used / expired / truncated | Message says a JWT works once and names the saved `.json`; nothing written to `config/openziti/` | neg-enroll-truncated/-garbage/-unreachable/-writes-nothing PASS; used/expired token still live-only | B |
| 1.7 | Expired client cert in a valid identity | Context reaches an error state; join shows a reason, not a 30 s freeze | missing (live) | L |
| 1.8 | Real identity enrolled by a 0.28.1-band client loaded on the 0.36 band and the reverse | Loads, or fails with a readable error | missing (live) | L |
| 1.9 | Identity valid but no Dial (or no Bind) policy on the service | Join error names the service; host error names Bind | missing (live) | B |

## 2. Controller and router

| # | Scenario | Expected | Covered | Pri |
|---|----------|----------|---------|-----|
| 2.1 | Controller unreachable at start (bad host/port) | Warm-up logs a warning, game reaches title; join fails with a reason inside the MC connect timeout | neg-controller-down PASS (returns inactive context after 15 s) | B |
| 2.2 | Controller up, no edge router online | Dial fails with a reason; hosting reports "waiting for router" then gives up and rolls back cleanly | missing (live) | B |
| 2.3 | Bind refused (no Bind policy / terminator limit) | LAN hosting stops, error shown in chat or toast, world keeps running, no plain-TCP listener left behind | neg-bindfail-refused PASS (dedicated server, dead controller; live Bind refusal still missing) | B |
| 2.4 | Dial refused or service unknown | Disconnected screen with reason; no retry storm | missing (live) | B |
| 2.5 | Slow controller (auth > 15 s) | "did not reach Active within 15 s" warning; dial proceeds or fails with reason, UI thread never blocks | missing (offline: black-hole listener) | L |
| 2.6 | Router-wait rollback (`router-pick-j17`) | Hosting that never gets a router undoes what it created | missing (live) | B |

## 3. zrok2 errors

| # | Scenario | Expected | Covered | Pri |
|---|----------|----------|---------|-----|
| 3.1 | Bad account token on enable | Readable error; no `~/.zrok2` environment left half-written; token not logged | neg-zrok-bad-token(+clean) PASS | B |
| 3.2 | Revoked or disabled environment | Hosting/join fail with the API's message; game stays up | missing (live) | L |
| 3.3 | Limits reached (shares, environments, bandwidth) | Error text carries the limit message; no ledger entry for a share that was not made | neg-zrok-limit(+clean) PASS (environment limit, as the controller answers it) | B |
| 3.4 | Share deleted outside the mod while hosting | Host notices or reports on next use; no leak in the ledger; remake option honoured | missing (live) | L |
| 3.5 | `/unaccess` returns 404 | Treated as already gone; no error toast | neg-zrok-unaccess-404 PASS | B |
| 3.6 | Failed share remake (`zrok2-remake-reload`) | Old share state kept or cleaned; clear error; second host attempt works | missing (live) | B |
| 3.7 | Non-https or malformed `zrok2ApiEndpoint` | "must be https" / "is not a URL" error before any request | neg-zrok-endpoint-* PASS | B |
| 3.8 | Share token reserved by another environment, or mode/open mismatch | Hosting refuses with the named mismatch; does not reuse | missing (live) | L |
| 3.9 | API unreachable or returns 5xx / HTML | Error with HTTP status; no stack trace to chat; bounded wait | neg-zrok-gateway-page, -not-json, -rate-limited, -api-unreachable(+clean) PASS | B |

## 4. Network loss and access

| # | Scenario | Expected | Covered | Pri |
|---|----------|----------|---------|-----|
| 4.1 | Overlay lost mid-game on the client | Disconnect with a reason (not a hang); rejoin works once the overlay is back (`f3-reconnect`, network indicator) | missing (live) | B |
| 4.2 | Overlay lost on the host | Host keeps running locally; joiners drop; hosting recovers or reports | missing (live) | L |
| 4.3 | Joiner without access to a closed share | Refused with an access message; not admitted | missing (live) | B |
| 4.4 | Friend removed from the grant list while online | New dials refused; current session policy documented | missing (live) | L |
| 4.5 | Closed vs open share | Closed: only granted friends; open: any enabled account; mismatch with config is detected | live-join covers the granted path only | B |

## 5. Secrets

| # | Scenario | Expected | Covered | Pri |
|---|----------|----------|---------|-----|
| 5.1 | Account token, identity JSON (`ztAPI`, key, cert), enrollment JWT, share secrets | Never in `latest.log`, chat, toasts, crash reports or error screens, on success and on every failure above | neg-secrets-not-in-logs PASS | B |
| 5.2 | Account token cleared from config once the environment loads | `openziti.json` has an empty token after enable, also when the save fails | neg-account-token-cleared PASS | B |

## 6. Disk, permissions and config

| # | Scenario | Expected | Covered | Pri |
|---|----------|----------|---------|-----|
| 6.1 | `config/openziti/` read-only; save after enroll fails | Enroll error says where it could not write; no half file; identity still usable for this run if possible | neg-zrok-save-fails(+clean, -disables) PASS (enroll-save half still missing) | B |
| 6.2 | `config/openziti.json` unwritable; save after enable fails | `Failed to save` logged, game continues, no loop | missing (offline) | L |
| 6.3 | Owner-only (0600) identity / zrok env files | Read fine; files the mod writes keep owner-only mode | neg-environment-owner-only SKIP on Windows | L |
| 6.4 | Ledger file unwritable | Warning only; hosting still works | missing (offline) | L |

## 7. Upgrade and concurrency

| # | Scenario | Expected | Covered | Pri |
|---|----------|----------|---------|-----|
| 7.1 | 0.4.x `openziti.json` that is empty, truncated, wrong types, or has unknown keys | Loads with defaults or migrates (`upgrade-migration`); original kept as a backup; game starts | neg-config-* PASS (empty fixed); backup-of-original is upgrade-migration | B |
| 7.2 | Corrupt or partial `servers.dat` with openziti entries | Multiplayer screen opens; bad entries dropped, others kept | neg-servers-dat-* PASS on 1.21.4, 1.20.4, 26.4 (empty, truncated, garbage, wrong root, list of ints, valid, wrong-typed mod tags; garbage present at launch) | B |
| 7.3 | Two game instances in one folder | Second instance reports or tolerates the held ledger/identity; no corruption | neg-two-instances-* (server run: a second process holds the ledger lock; open works without recording, releaseAll ok) | L |
| 7.4 | Open to LAN cancelled, or started twice | No orphan share/terminator; second start is refused or idempotent | offline part: neg-lan-cancelled, neg-lan-start-fails-1/2, neg-lan-world-alive (client-negative run); live share orphan check still needs a slot. PASS on 1.21.4, 1.20.4, 26.4: Start on a dead controller returns in under 50 ms (was 20 s on the 0.36 SDK) | B |

## 8. Exposure

| # | Scenario | Expected | Covered | Pri |
|---|----------|----------|---------|-----|
| 8.1 | Plain TCP never open on overlay hosting | With a LAN or dedicated host on OpenZiti/zrok, no `0.0.0.0`/`::` TCP listener on the MC port; only the overlay. Also after a failed bind and after rollback | neg-bindfail-port-closed, neg-bindfail-never-open PASS | B |
| 8.2 | Simple Voice Chat never falls back to plain UDP on the overlay (`voice-chat-udp`) | No UDP socket bound on the voice port when the overlay carries voice; failure to tunnel means no voice, not open UDP | missing | B |

## Probe plan

Release blockers marked "offline" go in first, as one new `NegativeProbe` mode in `compat/` (`-Dopenziti.compat.negative=<set>`,
a new `-Negative` switch on `compat-test.ps1`) that works on a throwaway game directory, drives the mod's own entry points
(`IdentityFiles`, `FileIdentityProvider`, `Zrok2Client` against a local fake API, config load) and ends with the same
`PASS`/`FAIL` lines plus a log scan for secrets (5.1). Live-only blockers (2.2-2.6, 3.1, 3.3, 3.6, 4.1, 4.3, 7.4) follow
through the existing `-LanHost`/`-Join` path and need slots.

## Run: `./scripts/compat-test.ps1 -Jar <jar> -Targets 1.21.4 -Negative`

Two dedicated-server runs per target, no network and no account: `server` (the offline scenarios, a local https server
plays the zrok2 API, `user.home` is moved into the run folder so `~/.zrok2` is never touched) and `server-bindfail`
(OpenZiti hosting with an identity whose controller is down; a watcher connects to the Minecraft port every 100 ms).
Result on `claude/negative-tests` (release-0.5.0 c9a2d46 merged, fixes below): 1.21.4 52+4 PASS, 1.20.4 52+4 PASS,
26.4 53+4 PASS (offline run + bind-fail run), 1 SKIP each (6.3 owner-only mode needs a POSIX host). Against the
unmerged 0.5.0 jar the probe found four problems; three are fixed on this branch, the fourth (plain TCP open 21 s during
a pending bind, 8.1) is gone in the release merge:

1. Empty `openziti.json` threw an NPE at config load (7.1): `ZitiMc.init` now starts on the defaults.
2. A missing identity file reported "not an enrolled OpenZiti identity" (1.1): `FileIdentityProvider` now refuses it as
   not found, naming the path.
3. A refused connection to the zrok API reached the player as `ConnectException: null` (3.9): `Zrok2Client` now says it
   could not reach the API.
4. The probe's linkage check failed without Simple Voice Chat on the voice mixins; they are skipped when it is absent.

### Client run: `-Negative -Sides client-negative` (7.2, 7.4)

One client per target (about 3 min): servers.dat in eight shapes loaded through `ServerList`, the multiplayer screen on the
last one, then a world: Open to LAN closed without Start, and Start pressed twice on OpenZiti with a dead controller.
Result: 1.21.4, 1.20.4, 26.4 all PASS on 7.2 and the cancel; Start on a dead controller:

- The message read "no permission to bind to service[...]" (1.21.4, 26.4) or "Ziti context terminal state: Unavailable"
  (1.20.4). Both now say it cannot reach the OpenZiti controller (`ZitiMc.waitForActive`, `warmupProblem`).
- FIXED: on the 0.36 SDK (1.21.4, 26.4) the first Start froze the render thread 20 s (15 s context wait, 5 s bind). The
  Open to LAN screen already warms the context off-thread; the probe now does the same, and the listener refuses to bind
  on the render thread when the context is not Active. Start #1/#2 now take 2-40 ms on all three targets.
