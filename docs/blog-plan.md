# zrok2 mode: blog and docs plan

> **Update 2026-12-13.** The in-depth post (piece 2) is now
> [blog-zrok2-control-plane.md](blog-zrok2-control-plane.md), reworked around one point: zrok works with any
> OpenZiti SDK app, and Minecraft is the worked example. Bugs B1 to B3 below are fixed in the mod (friend lists sync on
> each host; an access is made once per token per start and a failed one waits 30 seconds before a retry; exit waits
> at most five seconds). The
> docs consolidation in piece 4 happened on `claude/website`: see `ZROK2.md`, `INSTALL.md`, and `TROUBLESHOOTING.md`.

A plan, not drafts. It covers four pieces:

1. **How-to post**: host a world, friends join, start to finish.
2. **In-depth post**: how zrok2 mode works, why it is built this way, what it protects, where it stops.
3. **Self-hosting blog post update**: a section for readers who run their own zrok2 instance.
4. **Self-hosting doc update**: the reference version of (3), plus a matching section in `ZROK2.md`.

Plan is written against `bed2701` (claude/zrok2-mode). File references are relative to this repo unless they start
with `zrok:`, which means the zrok source tree (`openziti/zrok`, the checkout this plan was researched from).

## Ground rules for all four pieces

- **The UI is being redesigned.** The current Mod Menu screen (zrok2 mode toggle, share name field, open toggle,
  grants list) is expected to become a zrok2-only layout: an account line or setup prompt, "Host this world" Yes/No,
  "Friends join with: `<token>`", and "Who can join". The share-name field may go. So:
  - Every screenshot in this plan is **to capture after the redesign**.
  - Outlines name the *step* ("turn on hosting", "choose who can join"), never a field label. Fill labels in at
    draft time from the shipped `en_us.json`.
  - Do not draft the how-to until the redesign lands. The in-depth post can be drafted earlier because it is mostly
    about the control plane, but its one UI paragraph waits too.
- **No live zrok2 run has happened yet.** Claims marked **[live]** below must be checked on a real run (zrok.io and,
  for piece 3 and 4, a self-hosted instance) before publishing. Nothing marked [live] goes out unverified.
- **Known open bugs** (from the brief; not fixed at `bed2701`). Each outline marks where a section depends on one:
  - **B1** Access grants and open mode only apply when the share is first created. Changing them later in the mod
    does nothing to an existing share.
  - **B2** Every dial does `POST /access`. In practice: any dotless server address in the multiplayer list (the
    pinger counts as a dial) asks zrok2 for an access, not only real joins.
  - **B3** The shutdown hook can hang on exit (it runs `DELETE /unaccess` calls synchronously, 30 s timeout each).
- **Naming.** Use "zrok" for the service and "zrok2" only for the program and the mod's setting names, unless the
  human decides otherwise (open question Q1).
- Files: LF, prose wrapped at 120, no em-dashes.

## Facts used by more than one piece

Each fact names the file that proves it. [live] means "also confirm on a real run".

- **F1** The mod talks to `<apiEndpoint>/api/v2` with header `x-token: <account token>` and media type
  `application/zrok.v1+json`. Proof: `common/.../zrok2/Zrok2Client.java`; `zrok:specs/zrok.yml` (`basePath: /api/v2`).
- **F2** Calls used: `POST /enable`, `POST /access`, `DELETE /unaccess`, `POST /share`, `GET /detail/share/{token}`.
  Nothing else. Proof: `Zrok2Client.java`.
- **F3** No `zrok2` binary is needed or launched. All game traffic goes through the OpenZiti Java SDK
  (`ZitiChannelFactory` / `ZitiServerChannelFactory`). Proof: `Zrok2Mode.java` class javadoc;
  `mixin/ConnectionMixin.java`; `mixin/ServerConnectionListenerMixin.java`.
- **F4** The share token is the OpenZiti service name. The host binds it; a joiner dials it. Proof:
  `Zrok2Client.sharePrivateTcp` javadoc; `ServerConnectionListenerMixin` (`ZitiAddress.Bind(service)`).
- **F5** Hosted shares are private, backend mode `tcpTunnel`, target `openziti-mc`, token `ozmc-<name>`. Proof:
  `Zrok2Client.sharePrivateTcp`; `Zrok2Mode.MARKER`; `Zrok2Tokens.PREFIX`.
- **F6** Token rule is `^[a-z0-9-]{3,32}$` plus a profanity check; so a name is up to 27 chars. Random names use a
  vowel-free alphabet so they cannot spell a word. Proof: `Zrok2Tokens.java`; `zrok:util/names.go`.
- **F7** The share is reserved: created on first host (`POST /share`), found again later (`GET /detail/share`), never
  deleted by the mod. Proof: `Zrok2Mode.reserveShare`, `reserveRandomShare`, `releaseAll` javadoc.
- **F8** Hosting refuses a share owned by another environment, or one that is not private/tcpTunnel. A taken or invalid
  name returns 409 and the mod says "pick another name". Proof: `Zrok2Mode.reserveShare`; `zrok:controller/share.go`
  (`NewShareConflict`).
- **F9** Default permission mode is closed. Closed lets in the owner account and accounts listed as access grants; open
  lets in any account on the instance that knows the token. Proof: `config/ZitiMcConfig.java` (`zrok2ShareOpen=false`);
  `zrok:controller/access.go` (`checkAccessGrants`).
- **F10** Access grants are emails of accounts **on the same zrok instance**. An email with no account makes share
  creation fail. Proof: `zrok:controller/share.go` (`processAccessGrants`) [live: what error the player sees].
- **F11** Grants can be added to an existing share with `zrok2 modify share <token> --add-access-grant <email>`;
  permission mode cannot be changed after creation. Proof:
  `zrok:website/docs/how-tos/shares/configure-permission-modes.md`; `zrok:controller/updateShare.go`.
- **F12** Joining: before the first dial to a share token the mod calls `POST /access` (creates a private frontend +
  dial policy), then reloads the Ziti context so the new service shows up at once instead of after the SDK's ~60 s poll.
  Proof: `ZitiMc.prepareDial`; `ConnectionMixin` (calls `prepareDial`); `Zrok2Mode.ensureAccess`.
- **F13** A failed access is not retried for 30 s, and the same error is repeated in that window. Proof:
  `Zrok2Mode.ensureAccess` (`ACCESS_RETRY_NANOS`, `AccessFailure`).
- **F14** Accesses are removed on exit (shutdown hook) and recorded in `config/openziti/zrok2-ledger.json`; after a
  crash the next start removes only what that file lists. A file lock keeps a second game in the same folder from
  touching the first one's records. Proof: `Zrok2Ledger.java`; `ZitiMc.init` (shutdown hook);
  `Zrok2Mode.removeLeftovers`.
- **F15** **Fail closed.** If the Ziti listener cannot bind, the mod also closes the vanilla TCP listener and throws, so
  Open to LAN fails and a dedicated server stops. On success the vanilla TCP listener is closed: Ziti-only, never both.
  Proof: `ServerConnectionListenerMixin.zitimc$bindZitiListener` (commit `8dbf8c4`).
- **F16** On a successful host, chat shows "Friends join with server address: `<token>`" and the log repeats it. Proof:
  `ServerConnectionListenerMixin` (`broadcastSystemMessage`) [UI may change].
- **F17** Environment layout matches the CLI's v0.4 layout: `metadata.json {"v":"v0.4"}`, `environment.json {zrok_token,
  ziti_identity, api_endpoint}`, `identities/environment.json`. Secret files are `rw-------` on POSIX; Windows keeps
  profile ACLs. Proof: `Zrok2Environment.java`; `zrok:environment/env_v0_4/root.go`, `dirs.go`.
- **F18** If `~/.zrok2` already holds an enabled environment, the mod uses it and its `api_endpoint`; the account token
  setting is only read when no environment exists. `POST /enable` sends description `openziti-mc` and the machine's host
  name. Proof: `Zrok2Mode.open`; `ZitiMcConfig.zrok2AccountToken` javadoc.
- **F19** **API endpoint precedence differs from the CLI.** CLI: enabled env > `ZROK2_API_ENDPOINT` >
  `~/.zrok2/config.json` (`zrok2 config set apiEndpoint`) > `https://api-v2.zrok.io`. Mod: enabled env >
  `zrok2ApiEndpoint` in `config/openziti.json` (default `https://api-v2.zrok.io`). The mod reads neither `config.json`
  nor `ZROK2_API_ENDPOINT`. Proof: `zrok:environment/env_v0_4/api.go` (`ApiEndpoint()`); `Zrok2Mode.open`;
  `ZitiMcConfig`.
- **F20** Joiners type the share token as the server address. Any address with no dot or colon, not all digits, and not
  `localhost`/`local`/`lan`, is treated as an OpenZiti service name. Proof:
  `address/ZitiServiceAddress.isZitiServiceName`; `mixin/ServerNameResolverMixin.java`.
- **F21** Every player needs Fabric Loader, Fabric API, Cloth Config, Mod Menu and the mod jar matching their Minecraft
  version. Proof: `INSTALL.md` (3b, 3c); `README.md` version table.
- **F22** Instance limits that touch the mod: `environments` (the mod's enable makes one per machine), `shares`, and
  `share_frontends` (each joiner's access is one frontend on the host's share, so this caps simultaneous joiners). A
  private share made with a share token does not count against reserved names. Proof:
  `zrok:website/docs/self-hosting/metrics-and-limits/limits.md`; `zrok:controller/limits/agent.go`
  (`GetShareFrontends`).
- **F23** `DisableShareTokenProfanityCheck` in the controller's names config turns the profanity check off on a
  self-hosted instance. Proof: `zrok:controller/config/config.go`; `zrok:controller/share.go`.

Claims needing a live run regardless of piece: end-to-end host + join on zrok.io **[live]**; first-join delay
("a few seconds", `ZROK2.md`) **[live]**; that zrok.io's free tier allows private `tcpTunnel` shares with a custom
token **[live]**; that `zrok2 list shares` and the web console show target `openziti-mc` **[live]**; that the `zrok2`
CLI accepts an environment the mod enabled (no `config.json` written) **[live]**; latency/throughput feel for a
normal session **[live]**.

---

## 1. How-to post

**Audience.** Minecraft Java players who want to play with friends on their own world. Comfortable installing Fabric
mods from Modrinth. Have never heard of OpenZiti or zrok and do not want to learn networking. Busy: they will stop
reading the moment a step looks like it needs a terminal.

**The one point.** You can open your own world to specific friends over the internet with no port forwarding and no
server rental: everyone installs one mod and gets a free zrok account, then you send friends one short code to paste
into Add Server.

**Title options.**
- "Play on your Minecraft world with friends, no port forwarding"
- "Host your Minecraft world for friends in 10 minutes, no router settings" (only if a live run supports the time)
- "Send your friends a code, not your IP"

**What the post must not do.** Explain OpenZiti, policies, identities, or REST calls. Ask anyone to open a terminal
or edit JSON (if the redesign still needs JSON editing for the account token, see Q6). Show the current settings
screen. Send the reader to another page mid-flow (keep every step on the page; `INSTALL.md` is a footnote only).

**Cold-read result** (cold-reader, this audience, on this outline). The draft below already reflects it. The main
findings: the account sign-up and "account token" is the biggest quit point; the checklist reads as a lot of work
for friends unless it reassures first; readers worry first about cost and strangers joining; friends should not
have to read host-only steps; "zrok email" and `ozmc-...` need a plain-words gloss; the open/closed choice needs a
recommendation. Their unanswered questions are now the FAQ in section 9.

**Outline.**

1. **Opening (3 to 4 sentences).** The problem the reader already has: Open to LAN only works on your Wi-Fi, port
   forwarding means router settings and giving out your home IP, renting a server costs money. Then the promise in
   the one point, plus one "what it takes" line: free, about 10 minutes once [live], no router settings. Picture of
   the end state: a friend's Add Server screen with the code in it (S1).
2. **How it works for you and your friends (4 bullets, no jargon).** You host your world as usual; the mod gives
   it a code like `ozmc-castle` ("your world's address"); friends paste that code into Add Server; only friends you
   name can get in. Safety comes here, before any steps, because "can strangers join?" is the first worry (F9,
   F15): your world is not on the open internet, the normal LAN port is closed, the code alone does not let a
   stranger in.
3. **What everyone needs (one-time, free, about 5 minutes each [live]).** Reassure first, then list: Minecraft
   Java with Fabric for your version; four mods, all on Modrinth (OpenZiti MC, Fabric API, Cloth Config, Mod Menu,
   F21); a free zrok account (an email address, no credit card [live: confirm sign-up asks for no payment]). Say
   that everyone must be on the same Minecraft version as the host. Note: friends share their zrok sign-up email
   with the host, because that is how the host lets them in.
   - **Copy-paste message for friends**: a short block the host sends to the group ("install these, make a zrok
     account, send me the email you signed up with, I'll send you a code").
4. **Step 1: Install the mods (everyone).** Modrinth links for all four; pick the version matching your Minecraft.
   Before the account, so the mod's setup screen can guide sign-up if the redesign supports it (Q6).
5. **Step 2: Make a zrok account and connect the mod (everyone).** One sentence on what zrok is: "a free service
   that connects your game to your friends' without opening your network". Sign up, then copy your account token
   (a long code from the sign-up email or the zrok website; treat it like a password) into the mod's setup screen
   (Q6). Screenshot where the token is (S2, cropped so the token is hidden) and the mod's "connected" state (S3).
   This is the biggest quit point: keep it to numbered clicks, and show the success state so readers know they are
   done. Once per computer.
6. **For friends: join (Step 3, friends stop here).** Multiplayer, Add Server, paste the code as the server address,
   Join (S5). The host must be playing with the world open at the time. First join after starting Minecraft takes a
   few extra seconds [live]. Placed before the host steps so friends never read host-only material.
7. **For the host: open your world (Step 3, host).** Exact clicks (from the redesigned screen): open the world, turn
   on hosting, add friends' zrok emails under "who can join" (recommended), then Open to LAN. Chat shows your code
   (S4). Send it once; it stays the same every time you host. Mention the "let anyone with a zrok account and the
   code join" option in one line, as not recommended.
   - Depends on **B1**: "who can join" is set the first time you host. If B1 is not fixed before publishing, add a
     clearly separated "Adding a friend later" note with the command (F11) after the main flow, never inside it
     (Q4).
8. **If it does not work (short table, symptom to fix).** Candidates, each confirmed on a live run [live]:
   - Friend gets refused: the host has not added the email they signed up with, or they connected a different
     account (F9).
   - Server shows but cannot connect: the host is not playing right now, or not hosting.
   - Hosting fails right after adding a friend: that email has no zrok account yet (F10).
   - Keep only entries a live run shows are common. Drop "name is taken" (F8) and the slow exit (**B3**) unless
     they are.
9. **FAQ (short answers).** Is it free, and are there limits on players or playtime [live, zrok.io free tier]? Is it
   laggier than port forwarding [live]? Is the code secret, and what if it leaks (closed mode: a leaked code alone
   lets no one in)? How do I remove a friend or change the code (depends on **B1**, F7, F11)? Bedrock, consoles,
   Forge, other versions: no; Java + Fabric, same version. Can I use it on a dedicated server: yes, one line and a
   link (`ZROK2.md`). What does zrok see (one plain sentence, matched to Q8).
10. **Close.** What you did. Footnote links: the in-depth post, running your own zrok, `INSTALL.md`.

**Screenshots and diagrams (all after the redesign).**
- S1 Friend's Add Server screen with `ozmc-...` in the address field (also the hero image).
- S2 zrok sign-up email or website showing where the account token is (crop or blur the token).
- S3 Mod screen in the "connected to zrok" state.
- S4 Host's chat line showing the code, and the mod screen showing "Friends join with".
- S5 Friend's server list showing the world online.
- Optional D1: three-box picture, "your PC - zrok - friend's PC", no protocol words. Use only if it shows the
  safety point (only named friends get through); otherwise cut.

**Facts to verify for this post.** F5, F6, F7, F9, F10, F11, F15, F16, F20, F21, plus every [live] item in the
troubleshooting table and the "10 minutes" claim if a title uses it.

**Open questions specific to this post.** Q4, Q5, Q6, Q7.

---

## 2. In-depth post

**Audience.** Developers and self-hosters who know what a reverse tunnel is and may know zrok or OpenZiti a little:
mod developers, zrok users, OpenZiti community. A sequel to the existing `BLOG.md` ("Hooking Minecraft's Netty
stack"), which explains the Mixins; this post does not repeat them.

**The one point.** The mod uses zrok only as a control plane: a few REST calls get an identity and the right Dial or
Bind permission, and then every game packet flows through the OpenZiti SDK already inside the mod. That is why it
needs no `zrok2` binary, no local proxy port, and why it can fail closed.

**Title options.**
- "zrok as a control plane: hosting Minecraft worlds without the zrok binary"
- "Five REST calls and an SDK: how OpenZiti MC uses zrok2"
- "Private shares, no proxy: inside OpenZiti MC's zrok2 mode"

**Outline.**

1. **Opening.** The obvious design would shell out to `zrok2 share private` / `zrok2 access private` and point
   Minecraft at a local port. Say why we did not: a second process to ship per OS, a localhost listener any local
   program can reach, and a moment where the game listens on TCP. State the one point.
2. **The split: control plane vs data plane.** Table from `ZROK2.md` (step, REST call, SDK action), F2 and F3.
   Diagram D2: two lanes, REST to the zrok controller above, OpenZiti fabric below.
3. **The key fact: a share token is a service name.** F4. For a private share zrok creates an OpenZiti service named
   after the token; an access creates a dial policy for the joiner's identity. So the mod binds or dials that name
   directly. Short code excerpt from `Zrok2Client.sharePrivateTcp` and the Bind call.
4. **Lifecycle walkthrough** (sequence diagram D3), one subsection each:
   - First start: enable or reuse `~/.zrok2`, CLI-compatible layout (F17, F18). Why share the CLI's folder.
   - Hosting: reserved share, `ozmc-` prefix and why (dash because no underscores; 27-char budget; vowel-free random
     names), find-then-create, ownership and mode checks (F5 to F8).
   - Joining: `POST /access`, then context reload because the SDK's service poll is slower than Minecraft's connect
     timeout (F12); retry backoff for the server-list pinger (F13).
   - Leaving: unaccess on exit, the ledger and its lock (F14). Why "only remove what we made": several games and the
     CLI can share one environment.
   - Depends on **B2** (every dial does `POST /access`) and **B3** (shutdown hook can hang): describe the behaviour
     as it is when published. If unfixed, say so in Limits instead of describing an ideal.
5. **Security posture.**
   - Private shares only: nothing is reachable from a public URL (F5).
   - Closed by default; access grants by account email; owner always allowed (F9, F10).
   - Fail closed: the bind either succeeds on Ziti and closes TCP, or fails and closes TCP too (F15). Quote the
     javadoc. Contrast with what a CLI-plus-localhost design would expose.
   - Secrets on disk: account token and identity in `~/.zrok2`, owner-only on POSIX (F17). Be honest that the
     account token is a full account credential sitting next to the game.
   - What zrok (the operator) can see: control-plane metadata (who has access to which share); traffic is carried by
     the OpenZiti fabric. **[verify wording with the zrok team: do not over-claim end-to-end encryption properties
     without a source]** (Q8).
6. **Design choices we weighed** (short, one paragraph each): reserved vs ephemeral shares; a fixed `ozmc-` prefix
   vs free-form tokens; reusing `~/.zrok2` vs a private folder; reloading the context vs forcing a service refresh
   (ties to the TODO in `TODO.md`); a ledger file vs listing accesses from the API.
7. **Limits and known issues.** Grants and open mode fixed at creation (**B1**, workaround F11); permission mode
   cannot change later (F11); access per dial (**B2**); exit hang (**B3**); instance limits on frontends and shares
   (F22); first-join delay [live]; no NeoForge; the mod never deletes shares.
8. **Close.** Link the how-to, the self-hosting section, `ZROK2.md`, and the zrok API spec.

**Screenshots and diagrams.**
- D2 control plane vs data plane (new diagram).
- D3 sequence: enable, share/detail, access, dial, unaccess (new diagram; mermaid source kept in repo).
- S6 `zrok2 list shares` or web console showing target `openziti-mc` [live].
- S7 log excerpt from `logs/openziti-mc.log` of a host and a join [live].
- One UI screenshot only (the host screen), after the redesign.

**Facts to verify.** F1 to F20, F22; Q8 wording; every [live] item.

---

## 3. Self-hosting blog post update

**Where is it?** Not found with certainty. Searches found the OpenZiti blog's v1-era "Limitless zrok with Docker"
(`blog.openziti.io/limitless-zrok-with-docker`, uses the v1 `zrok-instance` script) and "Introducing zrok v2.0", but
no post specific to self-hosting zrok2. **Q2: which post is it, and is it ours to edit?** The plan below is a
self-contained section that drops into whichever post it is.

**Audience.** People who already run (or are about to run) their own zrok2 instance and want a fun, concrete thing
to do with it.

**The one point.** Your own zrok2 instance can host Minecraft worlds for your friends too: point the mod at your API
endpoint, give each player an account on your instance, and the rest is the same as on zrok.io.

**Section title options.** "Bonus: Minecraft on your own zrok"; "Use it for games: OpenZiti MC".

**Outline (one section, about 300 to 500 words).**
1. One-paragraph pitch, link to the how-to post.
2. **Accounts.** Every player, host and friends, needs an account on *your* instance (`zrok2 admin create account`
   or invites); access grants only match emails of accounts on your instance (F10).
3. **Point the mod at your instance.** Two ways:
   - Easiest: run `zrok2 config set apiEndpoint ...` and `zrok2 enable <token>` with the CLI first; the mod picks up
     `~/.zrok2` as is (F18).
   - No CLI: set `zrok2ApiEndpoint` and the account token in the mod (or the redesigned setup screen, Q6).
   - **Gotcha, call it out in a box:** `zrok2 config set apiEndpoint` or `ZROK2_API_ENDPOINT` alone is not enough;
     the mod ignores both and would enable against zrok.io (F19). (Or remove the box if the mod learns to read
     `config.json`; see Q3.)
4. **What the instance must allow.** Private `tcpTunnel` shares with custom tokens; enough `environments` (one per
   player machine), `shares`, and `share_frontends` (simultaneous joiners) in limits (F22); profanity check note
   (F23). No public frontend, namespace, or DNS needed for this use, since shares are private **[live: confirm on a
   self-hosted instance with no dynamicProxy frontend]**.
5. One-line verification: host, see `ozmc-...` in `zrok2 list shares`, a friend joins [live].

**Screenshots.** Reuse S4 and S6. No new captures.

**Facts to verify.** F10, F18, F19, F22, F23; the "no public frontend needed" claim [live, self-hosted].

---

## 4. Self-hosting doc update

Two docs, because the brief's "the self-hosting doc" could mean either (Q3).

### 4a. zrok docs (`zrok:website/docs/self-hosting/...`, current v2 tree, not `versioned_docs`)

The current zrok2 self-hosting docs are `deployment/linux.mdx`, `deployment/docker.mdx`, `deployment/kubernetes.mdx`,
and the client-side page `instance-configuration.mdx` ("Use another zrok instance"). The 1.x copies under
`versioned_docs/version-1.1` and `zrok_versioned_docs` are not touched.

**Proposed change.** A short subsection at the end of `instance-configuration.mdx`, "Apps that use the zrok API
directly", generic rather than Minecraft-specific: some apps (OpenZiti MC is the example) read `~/.zrok2` but do not
read `config.json` or `ZROK2_API_ENDPOINT`; enable with the CLI first, or set the app's own endpoint setting. Plus a
single "see also" line from the Docker and Linux guides' "Enable your environment" steps. Whether the zrok team wants
a third-party example in their docs is Q9.

**Audience.** zrok self-hosters configuring clients. **One point.** Not every client follows the CLI's endpoint
precedence; enabling with the CLI first is the portable path.

### 4b. This repo's `ZROK2.md`

**Proposed change.** New section "Use your own zrok2 instance" after "Set up":
- Accounts on your instance for every player (F10).
- Point at it: CLI enable first, or `zrok2ApiEndpoint` + account token (F18, F19). Spell out the CLI-vs-mod
  precedence difference in two lines.
- `~/.zrok2` layout (F17) and that `zrok2Root` picks another folder.
- What the instance must allow (F22, F23).
- Note that the settings table already lists `zrok2ApiEndpoint`; extend its description to "used only when enabling
  a new environment; an existing environment's own endpoint wins".

`ZROK2.md` is the mod's code doc and will also change with the UI redesign; the edit lands after the redesign merges
to avoid conflicts (Q10).

**Facts to verify.** F10, F17, F18, F19, F22, F23; whether the redesign changes how the endpoint is set.

---

## Order of work

1. Live run on zrok.io and on a self-hosted instance; settle every [live] item and capture S6, S7.
2. Decide on B1/B2/B3 (fix or document). Q4 depends on B1.
3. After the UI redesign merges: capture S1 to S5; update `ZROK2.md` (4b).
4. Draft the in-depth post (can start after step 1; UI paragraph after step 3).
5. Draft the how-to (after step 3).
6. Self-hosting blog section and zrok doc change (after Q2, Q9).

## Open questions for the human

- **Q1** Naming: "zrok" or "zrok2" in prose? The service brands as zrok; the v2 program is `zrok2`; the mod's
  settings say zrok2.
- **Q2** Which is the existing zrok2 self-hosting blog post, and can we edit it? Only the v1-era "Limitless zrok with
  Docker" turned up.
- **Q3** "The self-hosting doc": the zrok docs (4a), this repo's `ZROK2.md` (4b), or both? And should the mod read
  `~/.zrok2/config.json` / `ZROK2_API_ENDPOINT` (F19) so the gotcha disappears instead of being documented?
- **Q4** Fix B1 before the how-to ships? Otherwise "add a friend later" needs a terminal command in a post that
  promises none.
- **Q5** Where do the posts publish (OpenZiti blog, NetFoundry blog, Modrinth page, repo)? Affects length and tone.
- **Q6** Will the redesigned screen take the account token in-game? If setup still means editing
  `config/openziti.json`, the how-to needs a careful file-editing step or should wait.
- **Q7** Does zrok.io's free tier allow everything the how-to needs (private tcpTunnel shares with custom tokens,
  enough frontends for a few friends)? [live]
- **Q8** Wording for what the zrok operator can and cannot see; who signs off on security claims?
- **Q9** Does the zrok team want a third-party app example in `instance-configuration.mdx`, or a generic note only?
- **Q10** OK to hold the `ZROK2.md` change until after the UI redesign merges?
