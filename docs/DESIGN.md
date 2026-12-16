# OpenZiti MC: design

How the mod carries Minecraft (Java Edition) over [OpenZiti](https://openziti.io). Written for contributors. For a
narrative version, see [BLOG.md](BLOG.md); for zrok's control plane, see
[ZROK2.md](ZROK2.md).

## Goals

1. A client with the mod joins a server that is reachable only over OpenZiti: no public TCP listener, no port
   forwarding, no public DNS.
2. A server with the mod (dedicated, or a single player world opened to LAN) binds an OpenZiti service, so only
   identities allowed by policy can reach it.
3. Two ways to get the identity and the permissions: an identity file from your own OpenZiti network (OpenZiti), or
   the `zrok2` API (zrok). The network code does not care which.
4. The player picks the network where they already host and join: **Open to LAN** and **Add Server**, using only
   Minecraft's own widgets. No settings file to edit and no restart.
5. Fabric on every Minecraft version from 1.20 to 1.21.11 and 26.1 to 26.4, from one source tree, in as few jars as
   possible.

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
| 1.20 to 1.20.4 | 1.20.1 | 17 | 0.28.1-ozmc.2 (0.28.1 is the last release on Java 17) |
| 1.20.5 to 1.21.11 | 1.20.5 | 21 | 0.36.1-ozmc.1 (0.33.1 could not log in to OpenZiti v2 controllers) |
| 26.1 to 26.1.2 | 26.1 | 25 | 0.36.1 (upstream) |
| 26.2 | 26.2 | 25 | 0.36.1 (upstream) |
| 26.3 | 26.3 | 25 | 0.36.1 (upstream) |
| 26.4 | 26.4 | 25 | 0.36.1 (upstream) |

26.x ships named classes with no intermediary names, so one jar cannot adapt across its minors at run time as the 1.x
jars do: each 26.x minor gets its own jar, built from `common/` plus its `common/src/compat/mc26*` dirs, with the
common files those replace listed in `common_exclude`. 0.5.1 is to cut 26.x to one jar (see [TODO.md](TODO.md)).

26.x uses the upstream SDK, not the patched one, because the patched builds exist only for the 0.28.1 and 0.36.1 lines
and no patched build exists for the Java 25 band. So on 26.x there is no latency router pick, no `ZitiRouters`, and the F3
router lines stay empty. The gradle switch is `mcVersion.startsWith("26")` in `gradle/mc-module.gradle`.

A version joins a band only after `scripts/compat-test.ps1` passes on it with that band's jar: client and server
start, every Mixin applies, every reference links, the Network screens render, and a dedicated server or an Open to
LAN world hosts a live zrok share that a client of the same version joins. The jar does not bundle Netty; the SDK's
Netty glue links against the Netty each Minecraft version ships. The other `mc-*` modules compile in CI but are not
released. The evidence is in `compat/BANDS.md`.

### Patched OpenZiti SDK

Both bands build against forks of ziti-sdk-jvm, committed as jars under `local-maven/`. The change: the first bind and
the first dial wait a short settle window (3 seconds for a bind, 1 for a dial), then pick the edge router with the
lowest measured latency instead of whichever answered first. 0.36.1-ozmc.1 binds on every router it can reach and
picks the dial router; 0.28.1-ozmc.2 has one terminator, so its bind picks one router. Every pick is logged (INFO, with
the candidates at DEBUG). `org.openziti.ZitiRouters` exposes `entryRouter(connection)` and `boundRouters(server)`,
which the F3 lines use. A router on the player's own LAN wins on latency, so traffic between two games in one house
stays there. `-PupstreamZiti` builds against upstream instead.

Netty channel fix: ziti-sdk-jvm 0.36.1 (openziti/ziti-sdk-jvm#833) gives each `ZitiChannel` one config, so
`setAutoRead(false)` holds, and keeps data received before a remote close readable. Minecraft needs both: it turns
autoRead off at each protocol change, and a refused join ends with the server's disconnect packet and an immediate
close. 0.28.1 has the bug, so `0.28.1-ozmc.2` carries the same change (six lines). The mod no longer works around
either in a Mixin.

Source of the patch: the jars are built from upstream `openziti/ziti-sdk-jvm` at tags 0.36.1 and 0.28.1 plus the change
above. Their manifests record the build revision, and the poms still name upstream in `<scm>`:

| Jar | Build revision | Branch (in the `ziti-sdk-jvm` checkout the jars were built from) |
| --- | --- | --- |
| `0.36.1-ozmc.1` | `70e53b6` | `ozmc-0.36.1` (`claude/router-pick-ozmc2`'s three commits on the 0.36.1 tag) |
| `0.28.1-ozmc.2` | `f8f581b` | `ozmc-0.28.1` (`claude/router-pick-0.28.1` plus the #833 backport) |

Those branches have not been pushed to a public fork, so the patch is not yet reproducible from GitHub. To audit a
jar, read `Build-Revision` in its `META-INF/MANIFEST.MF`. Publishing the two branches to a fork is still to do.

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
enrolled first by `ZitiEnroll` and saved as a `.json` in `config/openziti/` (`JwtEnrollment`); a used `.jwt` gets an
error that names the `.json` it made before, if there is one. For zrok the path is the `zrok2` environment's identity,
`~/.zrok2/identities/environment.json`.

### `ZitiMc`

Holds the config and the contexts: one `ZitiContext` per OpenZiti identity file, and one for the zrok environment. At
startup a daemon thread warms up the default ones, so the first dial does not race the SDK's sign-in. The zrok context
is reloaded when a new access or a remade share adds a permission the SDK has not seen yet; a context with a bound
listener is kept. `hostNetwork` decides what a server listens on: the choice from **Open to LAN** for that one world,
or for a dedicated server and `/publish`, `serverEnabled` and `serverNetwork` in the config (the legacy `zrok2Mode` key, which the mod writes as `false` and never changes, is only read as a fallback when
`serverNetwork` is blank).

### `Network` and `DialPlan`

`Network` is `INTERNET`, `OPENZITI`, or `ZROK`. Each server entry stores its network, and for OpenZiti its identity
file, in `servers.dat` as extra keys vanilla ignores (`ServerDataMixin`). Before a join or a ping, the screen Mixins
register the entry's network in `DialPlan` by host, because `ServerNameResolver` only sees the host. An entry with no
saved network (Direct Connection, or saved before 0.5.0) is judged from the whole address: a valid `ozmc-` token is
zrok, a name that `ZitiServiceAddress` accepts is refused (the join fails and says to pick a Network) and anything
else is TCP. A refused entry reaches `ConnectionMixin` as a `ZitiSocketAddress` carrying the refusal.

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

## Bridging Minecraft versions

One rule decides how code reaches a Minecraft API that differs between versions:

1. A type or signature that changed (a class replaced, an argument added): a **compat source directory**
   (`common/src/compat/<name>`), picked per module by `gradle/mc-module.gradle`, so each version compiles its own file.
2. A name that changed and nothing else: **`compat.Intermediary`** (method handles by intermediary name, used by
   `Cycles`, `Gfx`, `Nbt` and `Toasts`).
3. A Mixin that must hit one method on every version lists each name in `@Inject(method = {...})`.
4. Reflection by plain name is for a method that exists on some versions only and is found once, in a static field
   (`VANILLA_UNPUBLISH`), never inside a call.

New ad-hoc reflection needs a reason in a comment; the default is the first two.

## Mixins

| Minecraft class | Hook | Purpose |
| --- | --- | --- |
| `net.minecraft.network.Connection` (client) | `@Inject` at the head of `connect`, `@Redirect` on `Bootstrap.channel(...)` and `Bootstrap.connect(...)` | For an OpenZiti name, use `ZitiChannelFactory` and dial `ZitiAddress.Dial(service)`. Waits up to 30 seconds for the service to appear in the SDK's list first. |
| `net.minecraft.client.multiplayer.resolver.ServerNameResolver` (client) | `@Inject` at the head of `resolveAddress` | Skip DNS for OpenZiti names and pass the name through in a placeholder `InetSocketAddress`. |
| `net.minecraft.server.network.ServerConnectionListener` (both) | `@ModifyArg` on `childHandler` and `group`, `@Redirect` on `ServerBootstrap.bind()` in `startTcpServerListener`, `@Inject` at the head of `stop` | When the host network is OpenZiti or zrok, bind a `ZitiServerChannel` with Minecraft's own handler and event loop in place of the TCP bind, which never happens. |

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
  listener. When on, no TCP listener is opened: the server is OpenZiti or zrok only.
- `identityPath` is not in the settings screen; the status block shows whether the file was found.
- `networkDebug` sets the SDK's log level to DEBUG at once, when the settings are saved.
- The `zrok2` settings are described in [ZROK2.md](ZROK2.md#settings).

## Simple Voice Chat

[Simple Voice Chat](https://modrinth.com/plugin/simple-voice-chat) (SVC) sends voice as UDP datagrams to its own
port (default 24454), apart from the game's TCP connection. Without help it fails over OpenZiti and zrok before any
datagram is sent: the client takes the server address from the game connection's Netty `remoteAddress()`, and SVC
only accepts an `InetSocketAddress` (`Failed to determine server address with SocketAddress of type ...`). Even past
that, the host's UDP port is not reachable through the service.

The mod carries voice on the **same** OpenZiti service or zrok share as the game. No second service, share, grant
or access exists, so who may talk is exactly who may play, open/closed shares and grants stay in step by
construction, and an OpenZiti admin needs no extra service or policy. (Rejected: a second zrok `udpTunnel` share,
which doubles every grant, revoke and access and runs into the 32-character token limit; and addressable
terminators.)

Wire format: a voice connection is a normal dial of the service that starts with the hello `00 'O' 'Z' 'V' 01`.
Minecraft never sends `0x00` first (the handshake length varint is never 0; the legacy ping starts `0xFE`). After the
hello, each datagram is a frame: an unsigned 16-bit big-endian length, then the datagram (at most 4096 bytes, SVC's
buffer size). Datagrams are SVC's own encrypted packets, carried unchanged.

Host side:
- `ServerConnectionListenerMixin` wraps Minecraft's child channel initializer in `VoiceDemux`, which holds
  `channelActive` and the first bytes. A hello makes the channel a voice tunnel (`FrameDecoder`, `TunnelHandler`);
  anything else installs Minecraft's own initializer and replays `channelActive` and the bytes. A channel that sends
  nothing for 30 s is closed.
- `VoiceHost` gives each tunnel a fake source address `127.77.x.y:port`, so SVC can tell players apart. A tunnel
  belongs to the SVC socket that accepted it, and is closed (force-closed, as below) when that socket closes. It is
  also closed when no SVC player connects on it within 30 s, when SVC drops its confirmed player (logout or
  keep-alive timeout), when nothing arrives for the idle time, or when its writes stall for 5 s. "A player connected" comes from SVC's own list of authenticated, connection-checked players
  (`Voicechat.SERVER.getServer().getConnections()`, read by reflection): a reply proves nothing, since SVC answers
  pings from anyone. If that list cannot be read, an encrypted SVC packet to the tunnel counts instead (SVC encrypts
  only to a peer that presented a player's secret; its one plain reply, the 24-byte ping answer, does not count). The
  idle time is 30 s until the player is confirmed, then what SVC itself allows a silent player: ten keep-alive
  intervals (`keep_alive`, 1 s by default), at least 30 s. At most 64 datagrams wait per tunnel; more are dropped, as
  UDP would. The SDK's channel waits for each write on the event loop, so the watchdog runs on its own thread and
  closes the Ziti connection under the channel first (on a closer thread), which frees the event loop.
- SVC lets plugins pick its sockets in an event, and a plugin at the same priority can run after ours, so the mod
  holds SVC's final choice instead: `openziti-voice.mixins.json` (applied only when SVC is installed,
  `VoiceMixinPlugin`) injects at the return of SVC's `PluginManager.getSocketImplementation` and
  `ClientPluginManager.getClientSocketImplementation`, after every plugin, and `VoiceSocketGate` decides. On a server
  the socket is `ZitiVoiceServerSocket`, replacing another plugin's with a warning, unless the server is a dedicated
  server hosting on the Internet (`serverEnabled` off: SVC's choice, unchanged). If that mixin is missing (an SVC
  whose classes moved), no socket set in `VoicechatServerStartingEvent` is safe (the event cannot be cancelled, and a
  plugin at the same priority can run later), so on a server that can host over OpenZiti or zrok (integrated, or
  dedicated with `serverEnabled`) `ZitiVoicePlugin` keeps SVC's voice server off: it sets a socket that refuses to
  open, and on `VoicechatServerStartedEvent`, if another plugin's socket got in instead, stops SVC's voice server
  (by reflection) and logs an error. The socket merges
  tunnel datagrams with SVC's UDP socket; a `send()` to a `127.77.*` address goes down that tunnel. Voice is no wider
  open than the game: a dedicated server hosting on OpenZiti or zrok binds that UDP socket to loopback only, and an
  integrated server, which binds as SVC asks (its own player uses it, and the LAN choice comes later), drops every
  non-loopback datagram once it listens on Ziti only. A failed UDP bind leaves voice over the tunnel working.

Client side:
- `ConnectionMixin` gives the game channel an `InetSocketAddress` remote address (`VoiceAddress.mark`, `0.0.0.0` with
  the game port) when it dials a Ziti address, so SVC's address check passes. It does so only once `ZitiVoicePlugin`
  has seen the client mixin applied to SVC's `ClientPluginManager`; without it (no SVC, or one whose classes moved),
  the channel keeps the SDK's address and SVC refuses it, so voice is off rather than on plain UDP.
- At SVC's final client socket choice, `VoiceSocketGate` asks `VoiceClientHook` how the game is connected; if it went
  over Ziti, `ZitiVoiceClientSocket` replaces whatever socket SVC or any plugin chose. It dials the same service
  (`ZitiMc.context(addr)`, zrok or OpenZiti alike), sends the hello before the first datagram, frames both
  directions, and ignores the destination SVC passes (the game address or the server's `voice_host`): voice of a
  Ziti game never leaves the tunnel. If the connection cannot be read while a Ziti connection is up, a socket that
  refuses to open is installed instead.
- SVC resolves the voice address (the server's `voice_host`, which may be a name only the host's network knows)
  before it picks a socket, and gives up on voice if the lookup fails. Over Ziti, `ClientVoicechatConnectionMixin`
  hands it loopback instead, with no lookup.

Both sides need the mod and SVC. A host on an older openziti-mc treats the hello as a bad handshake and closes the
tunnel: voice fails, the game is unaffected. Players on plain TCP/UDP are untouched.

One hosting instance per service: the voice tunnel is a second dial, and OpenZiti picks a terminator per dial. With
several hosts bound to one service (failover, [SETUP.md](SETUP.md)), voice can land on a host the player is not playing on,
which never answers it; the tunnel then closes after 30 s and voice stays off. zrok shares made by the mod have one
host.

Built against `de.maxhenkel.voicechat:voicechat-api` 2.4.0 (`compileOnly`, the first API with socket
implementations). Tests: `VoiceDemuxTest` (JUnit, routing and framing); live: `scripts/compat-test.ps1 -LanHost
-Voicechat <SVC version>` (the joiner must connect voice and hear the host's test tone through the share).

## Failure modes

| Failure | Behavior |
| --- | --- |
| No identity file | The warm-up logs a warning. The mod stays loaded and normal TCP play works. The screens ask for a file before **Done** or **Start**. |
| `.jwt` already used | Error on the screen that says so, and names the `.json` the mod saved from it before, if any. |
| Nobody hosting (no terminators) | "Nobody is hosting this server right now." |
| Context not active within 15 seconds | Logged; dials may fail. |
| Service not in the SDK's list within 30 seconds | Logged, then the dial is tried anyway; Minecraft shows its normal connect error. |
| Bind fails (no permission, no service, `zrok2` error) | Nothing is listening (no TCP listener was opened) and the error reaches Minecraft: Open to LAN fails with a red chat line that says why, a dedicated server stops. Fail closed. |
| `zrok2` access fails (refused: closed share, not on the list) | Logged and shown in the settings screen; the dial is tried anyway and fails. Not retried for 30 seconds. |
| Host remade the share | The old access no longer lets the game dial; the mod forgets it and makes a new one on the next join. |

## Decisions

- **TCP listener when hosting over OpenZiti:** never opened. The server is OpenZiti only, with no dual listener.
- **Address detection:** saved per server entry since 0.5.0, judged from the address only for entries without one: a token is zrok, a one-word name is refused, the rest is TCP. A
  `ziti:` prefix mode existed early and was removed.
- **Netty:** not bundled. A bundled Netty 4.1 broke the 1.21.11 server, which ships 4.2.
- **Netty compatibility:** `ziti-netty` links against the Netty in every supported Minecraft version.
- **servers.dat upgrade:** `ServerListFile` reads and writes the NBT by hand, not with `NbtIo`, because `NbtIo`'s
  signatures differ between 1.20.1 and 26.x and the upgrade code is shared source.
