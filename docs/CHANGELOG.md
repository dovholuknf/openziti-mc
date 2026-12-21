# Changelog

## 0.5.1

How-to for every feature: [USAGE.md](USAGE.md).

**Changed**

- The `mc1.20.5-1.21.11` and Minecraft 26.x jars move to OpenZiti Java SDK 0.36.1. The `mc1.20-1.20.4` jar uses a
  0.28.1 build of the SDK that carries the same Netty channel fix, so the mod no longer ships its own Netty channel
  mixins.
- Hosting on zrok or OpenZiti does not probe for a free port or send the LAN advert, so the game no longer asks the
  firewall to open a port that is not used.
- The mod's internals are split into smaller parts (host start, dial preparation, context leases, identity files, the
  upgrade plan). This changes no behavior you can see.
- A dedicated server's network comes from `serverNetwork`; a blank one hosts on OpenZiti, or on zrok when the legacy
  `zrok2Mode` is `true`. The mod never changes `zrok2Mode`.

**Fixed**

- The 26.4 jar now declares Minecraft 26.4 and 26.4.1 and loads on both.
- The `mc1.20.5-1.21.11` jar no longer crashes the 1.21.11 client on screens with labels.
- Closing a connection no longer fills the log with exceptions, and a dial cancelled after "no terminators" logs at
  DEBUG.
- A context that never becomes active is refused and destroyed instead of being cached.
- A refused share on a dedicated server no longer crashes it.
- On 26.x, Host World prepares the share off the render thread.
- A saved server with no network and a one-word address fails the join and says to pick a Network.
- Pinging a server with no network is skipped, and the default share name is shorter.

**Docs**

- [SERVER-GUIDE.md](SERVER-GUIDE.md) has a one-paste example, notes that servers on 26.3 and later default to
  `white-list=true`, and says what the mod does with the `zrok2Mode` key.
- [TROUBLESHOOTING.md](TROUBLESHOOTING.md) has a row for OpenZiti servers that vanish when the Modrinth app syncs
  Multiplayer servers.
- The project site and its pages workflow are updated.

## 0.5.0

How-to for every feature: [USAGE.md](USAGE.md).

**New**

- **zrok.** Host and join worlds over [zrok](https://zrok.io) with a free account. Paste your zrok enable token once, in
  the game; the mod calls the `zrok2` API itself, so there is no extra program and no OpenZiti network to run. Your
  world is a reserved private share, such as `my-world`, that stays the same every time you host.
- **Network button** on **Open to LAN** (LAN, OpenZiti, zrok) and on **Add Server** / **Edit Server Info** (Internet /
  LAN, OpenZiti, zrok). Each server entry remembers its network and its OpenZiti identity file.
- **Who can join a zrok world**: only the zrok account emails you list (default), or any zrok account that knows the
  name. The game asks before a change that drops friends. The list manages the emails this Minecraft folder granted;
  grants made elsewhere (the CLI, the web console) stay until you remove them there.
- **Choose an identity file** on the screens, or drop it on the window. A `.jwt` is enrolled for you.
- **F3** shows the network, the entry router and its latency when joining, and the routers your world is reachable
  on when hosting.
- **Clearer zrok messages.** A join that zrok refuses (the host's list does not include you) says so in plain
  words. The **Share Name** on **Open to LAN** starts out filled with 8 random characters, the hosting chat line says
  who can join, and on zrok.io a **Get a zrok account** button opens https://myzrok.io/.
- **Reconnect** on the pause menu, to join the same server again over a new connection.
- **Router pick**: the game measures the edge routers that answer within a short window and uses the lowest-latency
  one, instead of the first to answer.
- **Network Debug** setting: logs router choice and latency. Takes effect without a restart.
- The server list does not ping a zrok share until you join it, so opening the list makes no new zrok access. After
  a join it pings over the access the join made; if the host remade the share since, the ping replaces that access.
- A failed join to a service nobody hosts says "Nobody is hosting this server right now."
- **Simple Voice Chat** works over OpenZiti and zrok: voice goes through the same service or share as the game, with
  no extra port, service or policy.
- **Works with e4mc**: while the mod hosts a world on OpenZiti or zrok, e4mc does not also publish it on a public
  address. Other mods tested together are listed in [COMPATIBILITY.md](COMPATIBILITY.md).
- **Upgrading from 0.4.x happens on its own**: see [below](#upgrading-from-04x).

**Changed**

- One jar per band of Minecraft versions instead of one per version: `mc1.20-1.20.4` (Java 17),
  `mc1.20.5-1.21.11` (Java 21), and for Minecraft 26.x (Java 25) `mc26.1-26.1.2`, `mc26.2`, `mc26.3` and `mc26.4`.
  Every version in a band is tested with that jar.
- Minecraft 26.1 to 26.4 are supported. On 26.x a world is hosted from the pause menu's **Host on OpenZiti /
  zrok...** button, and the jars use the upstream OpenZiti SDK (no router pick by latency).
- Minecraft 1.20.5 to 1.21.11 use OpenZiti Java SDK 0.36.0, which logs in to OpenZiti v2 controllers.
- Hosting fails closed: if the OpenZiti or zrok listener cannot bind, the normal port is closed too and the error is
  shown, instead of leaving the world open on TCP. The world is never on a TCP port while it is hosted on OpenZiti or
  zrok, not even while the bind runs.
- Netty is no longer bundled; the mod uses the Netty Minecraft ships.
- The libraries bundled in the jar, such as kotlinx.coroutines and jjwt (`io.jsonwebtoken`), are relocated under the
  mod's own package, so they no longer clash with other mods' copies of them (Essential, ViaFabricPlus).

**Needs**: Fabric Loader, Fabric API, Cloth Config. Mod Menu is optional (it opens the settings screen).

### SHA-256 sums

Check a download with `sha256sum <file>` (Linux), `shasum -a 256 <file>` (macOS) or
`Get-FileHash <file>` (Windows PowerShell).

| Jar | SHA-256 |
|---|---|
| `openziti-mc-0.5.0.mc1.20-1.20.4.jar` | `b037f3c3976a59d83f576f2c60d7fcbf7179943594680312c2cfd3383b7afa80` |
| `openziti-mc-0.5.0.mc1.20.5-1.21.11.jar` | `fed396aabf455066f66ef3ac8a9d3507a6cacd6782f0553030cdde5dc2a6d0d8` |
| `openziti-mc-0.5.0.mc26.1-26.1.2.jar` | `5f1c0e2239b224eccbdb265df7826d017d17596ee1e50dfb16edeef2dcc31cf5` |
| `openziti-mc-0.5.0.mc26.2.jar` | `c1bdd1857469573f38429663e0894143845508551fc9f6c423fa5a8f42e4949d` |
| `openziti-mc-0.5.0.mc26.3.jar` | `50d4d1f135590a593563745925e77eedd79150a7034d84da158b5211730ad7d8` |
| `openziti-mc-0.5.0.mc26.4.jar` | `d4ed806e0f957ce410d25353d8091b76ab60fba6b7c79136bede7cef01ae834c` |

### Upgrading from 0.4.x

Swap the 0.4.x jar for the 0.5.0 jar and start the game or server. You don't need to change anything. On the first start,
0.5.0 finds the 0.4.x files, copies them untouched to `config/openziti/backup-0.4.x-<date>-<time>/`, and then
upgrades them:

| 0.4.x file | what 0.5.0 does |
|---|---|
| `config/openziti.json` (`identityPath`, `serverEnabled`, `serviceName`) | Keeps all three values and writes the file again with the 0.5.0 settings. A client with `serverEnabled` on gets `lanNetwork=openziti`, so Open to LAN opens on OpenZiti as it did in 0.4.x, and `serverNetwork=openziti`, so a dedicated server keeps hosting on OpenZiti. |
| the identity `.json` that `identityPath` names (default `config/openziti/identity.json`) | Backed up, then used as it is. It is never edited or moved. |
| `servers.dat` (client) | Backed up, then each entry that 0.4.x dialed over OpenZiti is marked as an OpenZiti server: one whose host (the address without a `:port`) is a bare service name with no dot. Hidden Direct Connect entries are included. Every other key in the file is written back unchanged, and `servers.dat_old` is not touched. An entry that isn't marked would be guessed as Internet, or as zrok once zrok is on. The host is read as Minecraft reads it, so `play。example。net` (full-width dots) counts as a DNS name. An install upgraded by an early 0.5.0 build that left its server list for later is marked on the next start. |

0.4.x had no zrok support, so a 0.4.x install has no zrok files to upgrade. 0.5.0 uses a zrok2 environment from the
zrok2 CLI (`~/.zrok2`) as it is.

`config/openziti/upgrade.json` records what was upgraded and where the backup is. Once it says `"state": "done"`,
later starts do nothing. Right after the backup, before any file is changed, it is written with `"state": "upgrading"`
and the backup's path. If a start stops part way, the next start finishes the upgrade and reuses that backup. Two
games started together from one folder take turns: the second waits for the first to finish. A backup is first copied into a `.partial-` folder and
renamed only when complete, so a backup folder always holds every file. The copies can be read only by your user
account, because the identity holds a private key. The upgraded config is written whole, into a new file that then
replaces the old one, before the game loads it and again after. Every later save of the config, including the one
Cloth Config makes when the game starts, works the same way, so a game killed mid-save never leaves it empty. The
upgrade is recorded as done only once the final save has worked. A game that started while another was still
upgrading the same folder (past a 60-second wait) doesn't write the config during that start.
If a start stops while the config is being written, the next start puts the 0.4.x config back from the backup and
upgrades it again. A new install gets the marker and no backup.

`logs/latest.log` and `logs/openziti-mc.log` show each step on lines that start with `[upgrade]`. On a client, a toast
on the title screen names the backup folder, and the first world you join shows a chat line listing what was upgraded.

To go back to 0.4.x, copy the files from the backup folder over the upgraded ones and put the 0.4.x jar back. If you
later start 0.5.0 again, it sees the 0.4.x config, takes a new backup, and upgrades the files again.

Pre-release 0.5.0 builds recorded the friends allowed on a zrok share under the bare share token. 0.5.0 records them
under the environment and the token. A bare row doesn't say which share it was set on: another environment may have
reused the token, and a friend in it may hold a grant you made with the zrok2 CLI. So 0.5.0 leaves those friends
alone, as it does grants made outside the mod. It doesn't add them, remove them, or count them as the mod's. When you
host that share, the log says how many friends the row holds and how to remove one
(`zrok2 modify share <token> --remove-access-grant <email>`). The row is dropped once the mod creates a share with that
token. A friend the mod itself allowed and you took off the list loses their grant, so they can't make a new access.
An access they already made can still dial until the share is remade. The chat line when you host and the settings screen say so. Removing those
accesses is a zrok2 change still to come.

The friend list of a closed share is brought up to date from `zrok2-ledger.json`, which only one game in a folder can
own. A second game started from the same folder doesn't host a closed share while the first is running: it says to
close the other game, and then it hosts. The game takes the ledger before it reads the share, and keeps it. When it
takes the ledger over from a game that has exited, it first files that game's accesses for clean-up, so none is lost. The ledger can be read only by your user account.
