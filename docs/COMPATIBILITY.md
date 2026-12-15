# Compatibility with other mods

openziti-mc hooks Minecraft's networking: the server listener (`ServerConnectionListenerMixin`), the client
connection (`ConnectionMixin`), name resolution, and the multiplayer, connect and Open to LAN screens. Mods that
touch the same places are the ones most likely to clash. This page records what was tested, how, and what we
changed.

## Results

Tested with openziti-mc 0.5.0 on Fabric. The **live** test runs four games, one pair at a time:
- a dedicated server hosting over the overlay, joined by a client;
- a single-player world opened with Open to LAN over the overlay, joined by a second client.

Each game must load both mods, apply every openziti-mc mixin, show the screens, and finish the join in the world.
The log must have no error from either mod.

Both networks were run live: zrok, and OpenZiti on a local quickstart controller and router with one Bind and one
Dial identity. Fabric API and Mod Menu are part of every run.

A **load** test (`client`, `server`, or `server + client`) starts that side with both mods. It must apply every
openziti-mc mixin, resolve every outside class and method the mod uses, and open and render the title, config and
multiplayer screens on a client. The log must have no error, crash or native crash. Load tests do not join a world.

### Minecraft 1.21.11

| Mod | Version | zrok | OpenZiti | Result | Notes |
|---|---|---|---|---|---|
| (none, baseline) | | live | live | works | |
| Essential | 1.5.3 | live | live | works | Client-only mod. Hooks ICE on the same Bootstrap calls (`Mixin_NettyIceServer`, `Mixin_RedirectToLocalConnection`) with no clash. Essential logs warnings about its own optional OptiFine/FAPI mixins: harmless, and not ours. Its own "Host world / invite friends" feature needs an Essential account and was not exercised. |
| ViaFabricPlus | 4.4.15 | live | live | works | `@WrapOperation`s the same `Bootstrap.channel/connect` calls that we `@Redirect`. They chain correctly. |
| Krypton | 0.2.10 | live | live | works | Replaces Netty pipeline pieces. No clash with our Bootstrap redirects. |
| No Chat Reports | 2.18.3 | live | live | works | |
| e4mc | 6.2.3 | LAN host + LAN join | LAN host + LAN join | **fixed** | Before the fix, e4mc ALSO published every overlay-only world on a public `*.e4mc.link` domain. We now stop e4mc while we host on the overlay (see below). Separate e4mc bug, not ours: on a 1.21.11 dedicated server e4mc crashes when a player joins (`NoSuchMethodError CommandSourceStack.hasPermission(int)` in `E4mcClient.registerCommands`), so joining a 1.21.11 dedicated server that runs e4mc fails with or without openziti-mc. |
| ViaFabric | 0.4.22 | live | live | works, logs an error | Joins work. ViaFabric logs a mixin error of its own on the server list: MixinExtras 0.5.4 throws a `ClassCastException` on ViaFabric's own `@Redirect`. The same error shows with our mixin removed. |
| World Host | 0.5.2 | | | untested | No 1.21.11 build. Tested live on 1.21.5 (below). |
| Performance pack: Sodium, Lithium, C2ME, FerriteCore, EntityCulling, ImmediatelyFast, Dynamic FPS, Krypton, No Chat Reports together | versions below | live | | works | All nine mods in every game at once. |
| Sodium | 0.8.15 | client load | | works | |
| Iris | 1.10.8 (with Sodium 0.8.15) | client load | | works | |
| EntityCulling | 1.12.3 | client load | | works | |
| ImmediatelyFast | 1.14.3 | client load | | works | |
| Dynamic FPS | 3.11.6 | client load | | works | |
| BadOptimizations | 3.0.1 | client load | | works | |
| Debugify | 1.2 (with YACL 3.8.2) | client load | | works | |
| Xaero's Minimap | 26.6.2 | client load | | works | |
| Xaero's World Map | 1.47.2 | client load | | works | |
| RRLS | 5.1.15 (with Forge Config API Port) | client load | | works | |
| FancyMenu | 3.11.2 (with Konkrete, Melody) | client load | | works | |
| Lithium | 0.21.4 | server + client load | | works | |
| FerriteCore | 8.2.0 | server + client load | | works | |
| C2ME | 0.4.0-alpha.0.28 | server + client load | | works | |
| Distant Horizons | 3.4.1 | server + client load | | works | |
| Packet Fixer | 3.3.5 | server + client load | | works | |
| Simple Voice Chat | 2.6.28 | server + client load | | works | Load only here. Voice over a share is tested separately with `-Voicechat` (see compat/README.md). |
| LuckPerms | 5.5.21 | server load | | works | Server-only mod. |

Rejoining over OpenZiti: a 1.21.11 client with the release jar joined a remote dedicated server's OpenZiti service,
then left from the pause menu and rejoined it ten times. Every rejoin got in on the first attempt, every leave went
back to the server list, and no `DecoderException` was logged.

### Minecraft 1.21.5

| Mod | Version | zrok | OpenZiti | Result | Notes |
|---|---|---|---|---|---|
| World Host | 0.5.2 | live | | works | World Host also changes the Open to LAN screen. With it installed, our `ShareToLanScreenMixin` still applies and LAN host and join pass. World Host's own friend hosting was not exercised. |

### Minecraft 1.20.1

Run with the mc1.20-1.20.4 jar, on zrok only. OpenZiti was not run on 1.20.1.

| Mod | Version | zrok | OpenZiti | Result | Notes |
|---|---|---|---|---|---|
| (none, baseline) | | live | | works | |
| e4mc | 1.20.1 build | live | | works | e4mc is stopped while we host on the overlay, as on 1.21.11. |
| World Host | 1.20.1 build | live | | works | |
| Krypton | 1.20.1 build | live | | works | |
| No Chat Reports | 1.20.1 build | live | | works | |
| ModernFix | 1.20.1 build | server + client load | | works | |
| Lithium | 1.20.1 build | server + client load | | works | |
| Essential | 1.20.1 build | live | | **fixed** | Clashed with the kotlinx.coroutines we bundled: the game loads one class per name for all mods, and our copy stood in for Essential's. Fixed in 0.5.0 by relocating the bundled libraries under our own package. Re-run on zrok with the relocated 0.5.0 jar: server host, client join, LAN host and LAN join all pass, and so does the linkage scan. |
| ViaFabricPlus | 2.8.7 | live | | **fixed** | Clashed with the jjwt (`io.jsonwebtoken`) we bundled, the same way. Fixed in 0.5.0 by relocating the bundled libraries. Re-run on zrok with the relocated 0.5.0 jar: server host, client join, LAN host and LAN join all pass, and so does the linkage scan. |
| Sodium | 0.5.13 | client load, no probe | | works | The client stays up 60 s past the resource reload with Sodium and openziti-mc. The test harness's own probe crashed here at first (it moved the window through a wrong GLFW handle); that was fixed in the harness, not the mod. |

### Minecraft 26.x

Not yet tested with other mods.

## What we changed

### e4mc: do not also publish an overlay-only world

e4mc opens every server start (Open to LAN and dedicated) on a public `*.e4mc.link` address. With openziti-mc
hosting the same world only on the overlay, the world was still reachable by anyone on the internet
("Domain assigned: ...na.e4mc.link"). That defeats the point of hosting on the overlay.

- `ServerConnectionListenerMixin` marks the server as hosting (`ZitiMc.setHosting`) at the head of the listener
  start, before e4mc's hook runs.
- `E4mcSessionMixin` (a `@Pseudo` mixin on `link.e4mc.QuiclimeSession`) cancels `startAsync` and stops the session
  while `ZitiMc.hostingOnOverlay()` is true. The server log says `e4mc is installed: not opening this server on
  e4mc...`. When openziti-mc is not hosting on the overlay, e4mc works as usual.
- `OptionalMixinsPlugin` adds `E4mcSessionMixin` only when e4mc is loaded. Without it, every game WITHOUT e4mc
  logged `Error loading class: link/e4mc/QuiclimeSession (ClassNotFoundException)`.

e4mc's `ServerNameResolver` redirect does not affect us: our head inject resolves overlay names first.

### Bundled libraries: relocate them

The game loads one class per name for all mods. The jar bundles the OpenZiti SDK's libraries, and under their own
names our copy of kotlinx.coroutines stood in for Essential's, and our jjwt for ViaFabricPlus's, on 1.20.1. The jars
now move the bundled third-party packages under `org.openziti.minecraft.shadow`. Kotlin's standard library, JNA and
slf4j stay under their own names on purpose (see the comment in `gradle/mc-module.gradle`).

## How to test a mod

`scripts/fetch-mods.ps1` downloads a mod (and its required dependencies) from Modrinth for a Minecraft version
into a folder. `scripts/compat-test.ps1 -ExtraMods <folder> -Label <name>` runs the harness with those jars added.
Add `-ServerHost`/`-LanHost` for the live test, and `-Network openziti -ZitiService <svc> -ZitiHostIdentity <json>
-ZitiJoinIdentity <json>` to host and join over OpenZiti instead of zrok. See [compat/README.md](../compat/README.md).
