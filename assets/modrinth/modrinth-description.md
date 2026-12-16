<p align="center">
  <img src="https://raw.githubusercontent.com/dovholuknf/openziti-mc/main/assets/modrinth/banners/hero.png"
    alt="OpenZiti MC: play together, open nothing. Host and join worlds over zrok or OpenZiti." width="100%">
</p>

<p align="center"><b>Host and join Minecraft worlds over zrok or OpenZiti.<br>No port forwarding. No public IP. Nothing opened.</b></p>

<p align="center">
  <a href="https://github.com/dovholuknf/openziti-mc/blob/main/docs/QUICKSTART.md">Quick start</a> &middot;
  <a href="https://github.com/dovholuknf/openziti-mc/blob/main/docs/ZROK2.md#host-a-world">Host with zrok</a> &middot;
  <a href="https://github.com/dovholuknf/openziti-mc/blob/main/docs/HOSTING.md">Host with OpenZiti</a> &middot;
  <a href="https://dovholuknf.github.io/openziti-mc/">Website</a>
</p>

Your world stays on your computer. Friends reach it by a **name** like `my-world`, never by an IP and a port.
Minecraft's game port is never opened, so there is nothing for scanners to find and nothing to set up on your router.

---

## Host from Open to LAN

<p align="center"><img src="https://raw.githubusercontent.com/dovholuknf/openziti-mc/main/assets/modrinth/banners/feature-host.png"
  alt="Open to LAN with Network set to zrok, the share name my-world, and Only These Emails listing two friends" width="100%"></p>

Click **Open to LAN**, flip **Network** to **zrok**, name your world, click **Start**. Let in only the zrok accounts
you list, or anyone who knows the name. Paste your [zrok](https://myzrok.io/) token once and the mod does the rest:
no extra program to install.

## Friends join by name

<p align="center"><img src="https://raw.githubusercontent.com/dovholuknf/openziti-mc/main/assets/modrinth/banners/feature-join.png"
  alt="Edit Server Info with Network set to zrok and the share name my-world" width="100%"></p>

**Multiplayer**, **Add Server**, the same **Network** button, and the name you sent them. That's it.

## Feels like any other server

<p align="center"><img src="https://raw.githubusercontent.com/dovholuknf/openziti-mc/main/assets/modrinth/banners/feature-play.png"
  alt="The multiplayer list showing a zrok world online with its player count and ping" width="100%"></p>

It sits in your server list with its MOTD, player count and ping. **F3** shows the network you are on,
**Reconnect** on the pause menu rejoins over a fresh connection, and your normal servers keep working.

## Nothing opened, nothing to find

<p align="center"><img src="https://raw.githubusercontent.com/dovholuknf/openziti-mc/main/assets/modrinth/banners/no-open-ports.png"
  alt="Diagram: your world and your friend both dial out to zrok or OpenZiti; port 25565 stays closed" width="100%"></p>

Both sides dial **out**. The world is bound to the network in place of Minecraft's TCP listener, so it is not on any
port, not even for a moment. If the network can't be reached, nothing listens: it fails closed. Minecraft still checks
every player's Microsoft account.

## Bring your own OpenZiti network

<p align="center"><img src="https://raw.githubusercontent.com/dovholuknf/openziti-mc/main/assets/modrinth/banners/feature-openziti.png"
  alt="Open to LAN with Network set to OpenZiti, an identity file, and the service name openziti-mc" width="100%"></p>

Already run [OpenZiti](https://openziti.io)? Pick an identity file (a `.json`, or a `.jwt` the mod enrolls for you),
type a service name, and host. A dedicated Fabric server works too.

---

## Videos

<p align="center"><a href="https://youtu.be/vYlTKOqJ4MA"><img
  src="https://raw.githubusercontent.com/dovholuknf/openziti-mc/main/docs/img/videos/video-server.jpg"
  alt="Video: hosting a server over zrok" width="60%"></a><br>Host a Minecraft server over zrok, no open ports (OpenZiti MC)</p>

<p align="center"><a href="https://youtu.be/L9mlgkCLNAo"><img
  src="https://raw.githubusercontent.com/dovholuknf/openziti-mc/main/docs/img/videos/video-zrok.jpg"
  alt="Video: joining a world over zrok" width="60%"></a><br>Join a friend's Minecraft world over zrok, no open ports (OpenZiti MC)</p>

<p align="center"><a href="https://youtu.be/G3fw_0wscF8"><img
  src="https://raw.githubusercontent.com/dovholuknf/openziti-mc/main/docs/img/videos/video-openziti.jpg"
  alt="Video: joining a server over OpenZiti" width="60%"></a><br>Join a Minecraft server protected by OpenZiti (OpenZiti MC)</p>

## Start in three steps

<p align="center"><img src="https://raw.githubusercontent.com/dovholuknf/openziti-mc/main/assets/modrinth/banners/three-steps.png"
  alt="1 Install OpenZiti MC, Fabric API and Cloth Config. 2 Host: Open to LAN, Network zrok, Start. 3 Join: Add Server, zrok, my-world." width="100%"></p>

1. **Install** OpenZiti MC with **Fabric API** and **Cloth Config**, and grab a free [zrok account](https://myzrok.io/).
2. **Host**: open a world, **Open to LAN**, **Network: zrok**, name it, **Start**.
3. **Join**: your friends click **Add Server**, pick **zrok**, and type the name.

Full walkthroughs: [Quick start](https://github.com/dovholuknf/openziti-mc/blob/main/docs/QUICKSTART.md) &middot;
[Hosting](https://github.com/dovholuknf/openziti-mc/blob/main/docs/HOSTING.md) &middot;
[zrok](https://github.com/dovholuknf/openziti-mc/blob/main/docs/ZROK2.md) &middot;
[Every feature](https://github.com/dovholuknf/openziti-mc/blob/main/docs/USAGE.md) &middot;
[Troubleshooting](https://github.com/dovholuknf/openziti-mc/blob/main/docs/TROUBLESHOOTING.md)

## Requirements

- **Required:** [Fabric API](https://modrinth.com/mod/fabric-api) and [Cloth Config](https://modrinth.com/mod/cloth-config),
  on every client and on a dedicated server.
- **Optional:** [Mod Menu](https://modrinth.com/mod/modmenu), which adds the button that opens the settings.
- Minecraft Java Edition **1.20 to 1.21.11** or **26.1 to 26.4**, with Fabric Loader. One file covers 1.20 to 1.20.4,
  another 1.20.5 to 1.21.11; on 26.x there is one file for 26.1 to 26.1.2 and one each for 26.2, 26.3 and 26.4.
- On 26.x, host from the pause menu's **Host on OpenZiti / zrok...** button (26.x has no network choice on Open to
  LAN), and use the Cloth Config built for your 26.x version.
- A zrok account, or an OpenZiti network. Every player needs the mod, on the same Minecraft version as the host.

<details>
<summary><b>Works with</b> Sodium, Lithium, Iris, Essential, ViaFabricPlus, Simple Voice Chat and more</summary>

Tested by hosting and joining a world over zrok with both mods installed (Minecraft 1.21.11):

- Fabric API, Mod Menu
- Krypton
- ViaFabricPlus
- Essential (its own friend-hosting feature was not tested)
- e4mc: while openziti-mc hosts a world on the overlay, it stops e4mc from also publishing that world on a public
  e4mc address. With openziti-mc not hosting, e4mc works as usual.
- A performance pack together: Sodium, Lithium, C2ME, FerriteCore, EntityCulling, ImmediatelyFast, Dynamic FPS

Also loads cleanly beside Iris, Distant Horizons, Xaero's Minimap and World Map, BadOptimizations, Debugify, RRLS,
FancyMenu, Packet Fixer, Simple Voice Chat and LuckPerms (1.21.11). World Host hosts and joins over zrok on 1.21.5.

The full table is in [COMPATIBILITY.md](https://github.com/dovholuknf/openziti-mc/blob/main/docs/COMPATIBILITY.md).

</details>

<details>
<summary><b>zrok free plan limits</b> and what the mod tells you when you hit one</summary>

zrok (myzrok.io, the hosted service) limits what a free account can do. The numbers below are from
https://zrok.io/pricing/ and the zrok documentation; zrok can change them, and a self-hosted zrok sets its own.

| Limit | Free plan | When you hit it, the mod says |
| ----- | --------- | ----------------------------- |
| Environments (one per computer you set up) | 25 | "your account is at its environment limit": delete an old environment in the zrok web console |
| Shares (the mod makes one, named by `zrok2ShareName`, and reuses it for every world) | 50 | "your account is at its share limit": delete shares you no longer use (`zrok2 delete share`) |
| Private accesses (a friend joining a share) | 50 | "this share already has the most private accesses it allows": each account removes its own old accesses (`zrok2 delete access`), so the host cannot do it for friends |
| Data per rolling 24 hours | 5 GB | "over its data limit for the last 24 hours": zrok switches your shares off until usage drops; wait |
| Request rate | not published for private shares | "zrok is rate limiting requests": try again after the time shown |

A friend joining someone else's share cannot be told apart from a wrong name: zrok answers 404 for both, and for a
host-side limit, and the mod can only say "not found, or the host is over a limit". The specific messages appear for
limits on your own account and your own shares.

How the mod knows: zrok does not send a readable error for most limits. It answers HTTP 401 (environment, share
or data limit) or 404 (access limit or data limit) with an empty body, and 503 with a Retry-After header for rate
limiting. The mod asks zrok a second question to tell a limit from a wrong enable token or a missing share, then
shows the message above. The mod makes one share (the name in `zrok2ShareName`) and one access per share you join.
If you change the name, the old share stays in your account until you delete it.

</details>

<details>
<summary><b>Network use and privacy</b>: no telemetry, ever</summary>

The mod connects only to the OpenZiti network or zrok account you set up, and only at these times:

- **Game start**: if an OpenZiti identity or a zrok environment is already set up, it logs in so the first join is
  quick. It also removes zrok accesses a previous run left behind.
- **Saving a zrok token** on a screen: it enables your zrok environment.
- **Joining or hosting** over OpenZiti or zrok, and **server-list pings** of OpenZiti entries and of zrok entries
  you have joined. A ping can create a zrok access when the host has remade the share.
- **Game exit**, and the next start after a crash: it removes the zrok accesses it made.

Where it connects:

- **OpenZiti**: the controller and edge routers named in the identity file you choose.
- **zrok**: the zrok API (`https://api-v2.zrok.io` unless you set another) to enable your environment, create the
  share and accesses, remove accesses, and update the share's list of allowed emails. Then zrok's routers for the game
  traffic.

Nothing is sent anywhere else, and there is no telemetry. Your zrok enable token is stored in `~/.zrok2`, where the
`zrok2` CLI keeps it, not in the mod's config. Plain Internet / LAN servers are untouched.

</details>

<details>
<summary><b>Limitations and how it works</b></summary>

- Fabric only. NeoForge, Forge, and Bedrock are not supported.
- Every player needs the mod, on the same Minecraft version as the host.
- The OpenZiti SDK is bundled, so each jar is about 30 MB.

Two Mixins hook Minecraft's Netty `Bootstrap` and `ServerBootstrap` and swap in the OpenZiti SDK's channel; a third
skips DNS for OpenZiti names. The game's packets are untouched. The SDK picks the edge router with the lowest latency
it measures. Details in [DESIGN.md](https://github.com/dovholuknf/openziti-mc/blob/main/docs/DESIGN.md).

</details>

## Credits

- [OpenZiti](https://openziti.io): the open-source zero trust overlay network the mod hosts and joins over.
- [zrok](https://zrok.io): sharing built on OpenZiti. Its free accounts let you host a world without running a
  network of your own.
- [NetFoundry](https://netfoundry.io): builds and maintains OpenZiti and zrok, and runs the hosted zrok service.
- [openziti/ziti-sdk-jvm](https://github.com/openziti/ziti-sdk-jvm): its `ziti-netty` module made this a small mod.
- [vgskye/e4mc-minecraft-architectury](https://github.com/vgskye/e4mc-minecraft-architectury): the Mixin shapes for
  `Connection` and `ServerConnectionListener`, and the placeholder `InetSocketAddress` pattern.

Apache-2.0. Source at [github.com/dovholuknf/openziti-mc](https://github.com/dovholuknf/openziti-mc).
