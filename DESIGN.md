# OpenZiti MC: design

How the mod carries Minecraft (Java Edition) over [OpenZiti](https://openziti.io). Written for contributors. For a
narrative version, see [BLOG.md](BLOG.md); for zrok's control plane, see
[docs/blog-zrok2-control-plane.md](docs/blog-zrok2-control-plane.md).

## Goals

1. A client with the mod joins a server that is reachable only over OpenZiti: no public TCP listener, no port
   forwarding, no public DNS.
2. A server with the mod (dedicated, or a single player world opened to LAN) binds an OpenZiti service, so only
   identities allowed by policy can reach it.
3. Two ways to get the identity and the permissions: an identity file from your own OpenZiti network (OpenZiti), or
   the `zrok2` API (zrok). The network code does not care which.
4. The player picks the network where they already host and join: **Open to LAN** and **Add Server**, using only
   Minecraft's own widgets. No settings file to edit and no restart.
5. Fabric on every Minecraft version from 1.20 to 1.21.11, from one source tree, in as few jars as possible.

## Non-goals

- A tunnel, relay, or proxy. The mod swaps the transport under Minecraft's own protocol.
- Per-player access lists inside Minecraft. OpenZiti decides who reaches the server; Minecraft still checks accounts.
- Bedrock Edition, NeoForge, Forge.

## Architecture

```
 Minecraft client / server         OpenZiti MC                       ziti-sdk-jvm
+--------------------------+     +------------------------------+     +----------------------+
| Connection               | --> | ConnectionMixin              | --> | ZitiChannel          |
| ServerNameResolver       | --> | ServerNameResolverMixin      |     |                      |
| ServerConnectionListener | --> | ServerConnectionListenerMixin| --> | ZitiServerChannel    |
+--------------------------+     +------------------------------+     +----------------------+
                                   | identity: file or zrok2              |
                                   v                                      v
                                 ZitiMc (contexts, config)          OpenZiti network
```

The mod does not implement a tunnel. It replaces Minecraft's Netty channel factory and socket address at three Mixin
points, so the rest of Minecraft sees a normal Netty channel that happens to run over OpenZiti. A second set of
client-only Mixins adds the **Network** choice to the screens and the connection lines to F3.

## Module layout

```
common/                   all Java sources, the Mixins, the language file, the icon, and the fabric.mod.json
                          template. Not a Gradle subproject.
common/src/compat/<name>/ version-specific source where the Minecraft API changed; each module lists the dirs it uses
gradle/mc-module.gradle   the one build script, applied to every mc-* module
mc-<version>/             one module per Minecraft version: only gradle.properties (its version pins)
compat/                   the compatibility harness (scripts/compat-test.ps1)
local-maven/              the patched OpenZiti SDK jars (see below)
```

`gradle/mc-module.gradle` adds `common/src/main/java` to each module's source set, so the same code compiles against
each version's Minecraft. The rule is "code in common unless the compiler forces a split". Where the Minecraft API
changed between versions, the version-specific class lives in a `common/src/compat/<name>` dir, and the module names
the dirs it builds in its `gradle.properties` line `compat=`:

| compat dir | versions | why |
| --- | --- | --- |
| `ping-legacy` / `ping-callback` | 1.20.4 and older / 1.20.5 and newer | `pingServer` gained an `onPingResult` argument |
| `edit-server-screen` / `manage-server-screen` | 1.21.8 and older / 1.21.9 and newer | `EditServerScreen` was renamed `ManageServerScreen` |
| `ping-icon` / `ping-icon-id` | 1.20.5 to 1.21.10 / 1.21.11 | `ResourceLocation` was renamed `Identifier` |

These differ only in named (Mojang) mappings, so one jar still runs across them. Changes a jar meets at run time are
adapters in `common/src/main/java/org/openziti/minecraft/compat/` (`Toasts`, `Nbt`, `Cycles`, `Gfx`), which find the
shape this Minecraft has through Fabric's `MappingResolver` by intermediary name.

### Release bands

A release ships one jar per band of Minecraft versions: the jar built on the oldest version of a band runs on every
version in it. The band module lists the band in `gradle.properties` `mc_band`; the build names the jar for it
(`openziti-mc-0.5.0.mc1.20-1.20.4.jar`), sets the `minecraft` range in `fabric.mod.json`, and writes the list to the
custom key `openziti:game_versions`, which `scripts/publish.ps1` reads to tag the Modrinth version.

| Band | Built on | Java | OpenZiti SDK |
| --- | --- | --- | --- |
| 1.20 to 1.20.4 | 1.20.1 | 17 | 0.28.1-ozmc.1 (0.28.1 is the last release on Java 17) |
| 1.20.5 to 1.21.11 | 1.20.5 | 21 | 0.36.0-ozmc.2 (0.33.1 could not log in to OpenZiti v2 controllers) |

A version joins a band only after `scripts/compat-test.ps1` passes on it with that band's jar: client and server
start, every Mixin applies, every reference links, the Network screens render, and a dedicated server or an Open to
LAN world hosts a live zrok share that a client of the same version joins. The jar does not bundle Netty; the SDK's
Netty glue links against the Netty each Minecraft version ships. The other `mc-*` modules compile in CI but are not
released. The evidence is in `compat/BANDS.md`.

### Patched OpenZiti SDK

Both bands build against forks of ziti-sdk-jvm, committed as jars under `local-maven/`. The change: the first bind and
the first dial wait a short settle window (3 seconds for a bind, 1 for a dial), then pick the edge router with the
lowest measured latency instead of whichever answered first. 0.36.0-ozmc.2 binds on every router it can reach and
picks the dial router; 0.28.1-ozmc.1 has one terminator, so its bind picks one router. Every pick is logged (INFO, with
the candidates at DEBUG). `org.openziti.ZitiRouters` exposes `entryRouter(connection)` and `boundRouters(server)`,
which the F3 lines use. A router on the player's own LAN wins on latency, so traffic between two games in one house
stays there. `-PupstreamZiti` builds against upstream instead.

## Key types

### `IdentityProvider`

```java
public interface IdentityProvider {
    ZitiContext load() throws IOException;  // idempotent
    String describe();                      // for logs and the settings screen
    void invalidate();                      // drop the cached context so the next load builds a new one
}
```

`FileIdentityProvider(Path)` is the only implementation. It loads an enrolled `.json`. A `.jwt` chosen on a screen is
enrolled first by `ZitiEnroll` and saved as a `.json` in `config/openziti/` (`IdentityFiles`); a used `.jwt` gets an
error that names the `.json` it made before, if there is one. For zrok the path is the `zrok2` environment's identity,
`~/.zrok2/identities/environment.json`.

### `ZitiMc`

Holds the config and the contexts: one `ZitiContext` per OpenZiti identity file, and one for the zrok environment. At
startup a daemon thread warms up the default ones, so the first dial does not race the SDK's sign-in. The zrok context
is reloaded when a new access or a remade share adds a permission the SDK has not seen yet; a context with a bound
listener is kept. `hostNetwork` decides what a server listens on: the choice from **Open to LAN** for that one world,
or for a dedicated server and `/publish`, `serverEnabled` and `zrok2Mode` in the config.

### `Network` and `DialPlan`

`Network` is `INTERNET`, `OPENZITI`, or `ZROK`. Each server entry stores its network, and for OpenZiti its identity
file, in `servers.dat` as extra keys vanilla ignores (`ServerDataMixin`). Before a join or a ping, the screen Mixins
register the entry's network in `DialPlan` by host, because `ServerNameResolver` only sees the host. An entry with no
saved network (Direct Connection, or saved before 0.5.0) is guessed from the whole address: a valid `ozmc-` token is
zrok, a name that `ZitiServiceAddress` accepts is OpenZiti (zrok if `zrok2Mode` is on), and anything else is TCP.

### `ZitiServiceAddress`

Decides whether an address can be an OpenZiti name: no `.`, no `:`, not all digits, and not `localhost`, `local`,
or `lan`. It is used only for the guess above, with the whole address, so `myserver:25565` stays TCP.

### Screens

`ShareToLanScreenMixin` and `EditServerScreenMixin` add a `Network` cycle button and the rows each network needs:
an identity file (`IdentityPicker`: the OS file dialog through LWJGL's TinyFileDialogs, or a file dropped on the
window) and a service name for OpenZiti; a share name, who can join, and an email list for zrok; and a zrok account
token box while this computer has no `zrok2` environment. The vanilla Start button stays hidden and is pressed by the
mod's own once the choice is saved. A changed **Who Can Join** on an existing share asks first with a `ConfirmScreen`.
`ConnectionMixin` turns the SDK's "service has no terminators" into "Nobody is hosting this server right now."

`ConnectionInfo` holds what the client is connected through and what this game hosts. `DebugScreenOverlayMixin` adds
its `[Ziti]` lines to the left column of F3, and `PauseScreenMixin` adds **Reconnect**, which presses vanilla's
Disconnect and joins the same entry again.

### `zrok2` package

`Zrok2Client` (REST calls), `Zrok2Environment` (the `~/.zrok2` folder in the CLI's layout), `Zrok2Mode` (enable,
access, reserve share, sync friends, clean up), `Zrok2Ledger` (what this game made, for cleanup after a crash), and
`Zrok2Tokens` (share names and the `ozmc-` prefix). See [ZROK2.md](ZROK2.md).

## Mixins

| Minecraft class | Hook | Purpose |
| --- | --- | --- |
| `net.minecraft.network.Connection` (client) | `@Inject` at the head of `connect`, `@Redirect` on `Bootstrap.channel(...)` and `Bootstrap.connect(...)` | For an OpenZiti name, use `ZitiChannelFactory` and dial `ZitiAddress.Dial(service)`. Waits up to 30 seconds for the service to appear in the SDK's list first. |
| `net.minecraft.client.multiplayer.resolver.ServerNameResolver` (client) | `@Inject` at the head of `resolveAddress` | Skip DNS for OpenZiti names and pass the name through in a placeholder `InetSocketAddress`. |
| `net.minecraft.server.network.ServerConnectionListener` (both) | `@ModifyArg` on `childHandler` and `group`, `@Inject` at the tail of `startTcpServerListener`, `@Inject` at the head of `stop` | When the host network is OpenZiti or zrok, bind a `ZitiServerChannel` with Minecraft's own handler and event loop, then close the TCP listener. |

The screen Mixins are client only, in `openziti-screens.mixins.json`: `ShareToLanScreenMixin`,
`EditServerScreenMixin`, `ServerDataMixin`, `ConnectScreenMixin`, `ServerStatusPingerMixin` (and
`OnlineServerEntryMixin` where built, added by `ScreensMixinPlugin`), `DebugScreenOverlayMixin`, and
`PauseScreenMixin`.

The hooks follow the `@Redirect` / `@ModifyArg` style of [e4mc](https://github.com/vgskye/e4mc-minecraft-architectury)
rather than rewriting methods, to keep conflicts with other networking mods small.

## Configuration

`config/openziti.json`, written by Cloth Config's AutoConfig. The settings screen is built by hand in
`ZitiMcModMenu` so it can show the status block.

```json
{
  "identityPath": "config/openziti/identity.json",
  "serverEnabled": false,
  "serviceName": "openziti-mc",
  "zrok2Mode": false,
  "zrok2Root": "",
  "zrok2AccountToken": "",
  "zrok2ApiEndpoint": "",
  "zrok2ShareName": "",
  "zrok2ShareOpen": false,
  "zrok2AccessGrants": [],
  "zrok2RemakeShare": false,
  "lanNetwork": "internet",
  "networkDebug": false
}
```

- **Open to LAN** writes `lanNetwork`, `identityPath`, `serviceName`, and the `zrok2Share*` keys from its screen and
  applies them to that one world. Nothing needs a restart there.
- `serverEnabled` is for a dedicated server and `/publish`. It is off by default so a client install never starts a
  listener. When on, the TCP listener is closed: the server is OpenZiti or zrok only.
- `identityPath` is not in the settings screen; the status block shows whether the file was found.
- `networkDebug` sets the SDK's log level to DEBUG at once, when the settings are saved.
- The `zrok2` settings are described in [ZROK2.md](ZROK2.md#settings).

## Failure modes

| Failure | Behavior |
| --- | --- |
| No identity file | The warm-up logs a warning. The mod stays loaded and normal TCP play works. The screens ask for a file before **Done** or **Start**. |
| `.jwt` already used | Error on the screen that says so, and names the `.json` the mod saved from it before, if any. |
| Nobody hosting (no terminators) | "Nobody is hosting this server right now." |
| Context not active within 15 seconds | Logged; dials may fail. |
| Service not in the SDK's list within 30 seconds | Logged, then the dial is tried anyway; Minecraft shows its normal connect error. |
| Bind fails (no permission, no service, `zrok2` error) | The TCP listener is closed too and the error reaches Minecraft: Open to LAN fails with a red chat line that says why, a dedicated server stops. Fail closed. |
| `zrok2` access fails (refused: closed share, not on the list) | Logged and shown in the settings screen; the dial is tried anyway and fails. Not retried for 30 seconds. |
| Host remade the share | The old access no longer lets the game dial; the mod forgets it and makes a new one on the next join. |

## Decisions

- **TCP listener when hosting over OpenZiti:** closed. The server is OpenZiti only, with no dual listener.
- **Address detection:** saved per server entry since 0.5.0, guessed from the address only for entries without one. A
  `ziti:` prefix mode existed early and was removed.
- **Netty:** not bundled. A bundled Netty 4.1 broke the 1.21.11 server, which ships 4.2.
- **Netty compatibility:** `ziti-netty` links against the Netty in every supported Minecraft version.
