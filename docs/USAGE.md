# Using OpenZiti MC

Every feature of OpenZiti MC 0.5.0, one line each, with the page that shows how. Start with
[INSTALL.md](INSTALL.md) if the mod is not installed yet.

Everyone who plays needs the mod, on the same Minecraft version as the host, and everyone uses the network the host
picked. Minecraft still checks each player's Microsoft account (on a dedicated server, while `online-mode=true`), so
offline accounts cannot join.

## Pick a network

**Open to LAN** and **Add Server** / **Edit Server Info** get a **Network** button: **LAN** (or **Internet / LAN**),
**OpenZiti**, or **zrok**. On 26.x you host from the pause menu instead ([below](#on-minecraft-26x)). LAN is plain
Minecraft. **zrok** needs only a free zrok account per player. **OpenZiti** needs your own OpenZiti network. Each server
entry remembers its network.
How to choose: [FAQ.md](FAQ.md#zrok-or-openziti).

## Join

| Feature | What it does | How |
| --- | --- | --- |
| Join a zrok share | **Add Server**, **Network: zrok**, the share name (`my-world`). First time: paste your zrok enable token. | [ZROK2.md](ZROK2.md#join-a-world), [INSTALL.md](INSTALL.md#step-4-join) |
| Join an OpenZiti service | **Add Server**, **Network: OpenZiti**, **Choose Identity File...** (or drop it on the window), the service name. A `.jwt` is enrolled for you. | [INSTALL.md](INSTALL.md#step-4-join), [HOSTING.md](HOSTING.md#tell-your-friends) |
| Old entries and Direct Connection | No saved network: the mod guesses from the address. Edit the entry to set it. | [INSTALL.md](INSTALL.md#step-4-join) |
| Server list | OpenZiti entries ping as usual. A zrok entry shows "Join once to see this world's status." until you join it once; after that it pings, and a ping can replace a stale access. | [INSTALL.md](INSTALL.md#the-server-list) |

## Host

| Feature | What it does | How |
| --- | --- | --- |
| Host over zrok from Open to LAN | **Esc**, **Open to LAN** (26.x: **Host on OpenZiti / zrok...**), **Network: zrok**, a share name, who can join, **Start zrok World**. The share is kept, so friends add it once. | [ZROK2.md](ZROK2.md#host-a-world) |
| Host over OpenZiti from Open to LAN | **Esc**, **Open to LAN** (26.x: **Host on OpenZiti / zrok...**), **Network: OpenZiti**, an identity file, a service name, **Start OpenZiti World**. | [HOSTING.md](HOSTING.md#open-the-world) |
| No port while hosting | The OpenZiti or zrok listener takes the place of Minecraft's normal port, which is never opened, not even while the bind runs. If the bind fails, nothing listens and the world is not opened. | [HOSTING.md](HOSTING.md#what-hosting-does) |
| `/publish` | Follows the dedicated server settings, not the Open to LAN screen. | [HOSTING.md](HOSTING.md#a-dedicated-server) |
| Dedicated server over OpenZiti | `serverEnabled`, `serviceName` and an identity in `config/openziti.json`. | [HOSTING.md](HOSTING.md#a-dedicated-server) |
| Dedicated server over zrok | `serverEnabled`, `serverNetwork`, the enable token and share settings in `config/openziti.json`. | [ZROK2.md](ZROK2.md#a-dedicated-server) |

## Who can join

| Feature | What it does | How |
| --- | --- | --- |
| zrok: Only These Emails / Anyone Can Join | A closed share lets in only the zrok account emails you list; an open one, any zrok account that knows the name. | [ZROK2.md](ZROK2.md#who-can-join-and-taking-someone-off) |
| zrok: change the list | The mod syncs the list each time you host. It manages only the emails this Minecraft folder added: emails granted from the CLI, the web console or another Minecraft folder stay allowed until you remove them there. Taking someone off does not kick them; deleting the share does. | [ZROK2.md](ZROK2.md#who-can-join-and-taking-someone-off), [FAQ.md](FAQ.md#i-took-a-friend-off-my-zrok-list-why-can-they-still-join) |
| zrok: switch open/closed | zrok cannot change it on an existing share, so the game asks, then remakes the share with the same name. | [ZROK2.md](ZROK2.md#who-can-join-and-taking-someone-off) |
| OpenZiti | Your service policies decide; give each player their own identity. | [SETUP.md](SETUP.md), [HOSTING.md](HOSTING.md#remove-a-player) |

## See and fix the connection

| Feature | What it does | How |
| --- | --- | --- |
| F3 lines | `[Ziti]` lines: the network and name, the entry router with its latency and address; when hosting, the routers the world is bound on. | [TROUBLESHOOTING.md](TROUBLESHOOTING.md#see-the-connection) |
| Reconnect | Pause menu, top left, while on an OpenZiti or zrok server: joins the same server again over a new connection. | [TROUBLESHOOTING.md](TROUBLESHOOTING.md#see-the-connection) |
| Router pick | Automatic: the game measures the edge routers that answer within a short window (about a second to join, three to host) and uses the lowest-latency one. | [HOSTING.md](HOSTING.md#routers), [FAQ.md](FAQ.md#which-router-does-my-game-use) |
| Network Debug | Logs every router measured and the one picked. Takes effect on save. | [TROUBLESHOOTING.md](TROUBLESHOOTING.md#see-the-connection) |
| Errors | What each message means and the fix. | [TROUBLESHOOTING.md](TROUBLESHOOTING.md) |

## With other mods

| Feature | What it does | How |
| --- | --- | --- |
| Simple Voice Chat | Voice goes over the same OpenZiti service or zrok share as the game: no extra port, service or policy. Install it on the host and the players. | [HOSTING.md](HOSTING.md#voice-chat), [ZROK2.md](ZROK2.md#voice-chat) |
| e4mc and others | While the world is hosted on OpenZiti or zrok, e4mc does not also publish it on a public address. Other mods tested together are listed. | [COMPATIBILITY.md](COMPATIBILITY.md) |

## Settings

| Feature | What it does | How |
| --- | --- | --- |
| Settings screen | **Mods**, **OpenZiti MC**, settings button (needs Mod Menu). Status at the top: identity file, OpenZiti and zrok connections, zrok errors. | [INSTALL.md](INSTALL.md#step-3-check-that-the-mod-loaded) |
| OpenZiti settings | `identityPath`, `serverEnabled`, `serviceName`, `networkDebug`. | [HOSTING.md](HOSTING.md#settings) |
| zrok settings | `serverNetwork`, `zrok2ShareName`, `zrok2ShareOpen`, `zrok2AccessGrants` and the rest. | [ZROK2.md](ZROK2.md#settings) |
| Upgrade from 0.4.x | Automatic on the first start: the 0.4.x files are backed up, then upgraded. A toast names the backup folder. | [INSTALL.md](INSTALL.md#upgrading-from-04x), [CHANGELOG.md](CHANGELOG.md#upgrading-from-04x) |
| Log | `logs/openziti-mc.log`. It counts the zrok friends granted or revoked without naming them, but it names your shares and services: remove those before you post it in a bug report. | [TROUBLESHOOTING.md](TROUBLESHOOTING.md#logs) |

## On Minecraft 26.x

0.5.0 has four 26.x jars: 26.1 to 26.1.2, 26.2, 26.3 and 26.4. They differ from the 1.20 to 1.21.11 jars in two ways:

- A world is hosted from the pause menu's **Host on OpenZiti / zrok...** button, which opens **Host World over
  OpenZiti / zrok** (network, identity or share, who can join, **Stop Hosting**). Vanilla's **Open to LAN** stays as
  it is: use it for plain LAN. **Add Server** and **Edit Server** have the **Network** choice as on 1.x.
- They use the upstream OpenZiti SDK, so the router is not picked by latency and the F3 lines do not name routers.
