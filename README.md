# OpenZiti MC

Play Minecraft with friends without port forwarding or a public IP. OpenZiti MC is a Fabric mod for Minecraft Java
Edition that hosts and joins worlds over OpenZiti or zrok.

<p align="center">
  <a href="https://dovholuknf.github.io/openziti-mc/"><img src="assets/modrinth/banners/hero.png"
    alt="OpenZiti MC: play together, open nothing. Host and join Minecraft worlds over zrok or OpenZiti."></a>
</p>

<p align="center">
  <a href="https://modrinth.com/mod/openziti-mc"><img alt="Get it on Modrinth"
    src="https://img.shields.io/badge/Get%20it%20on-Modrinth-1bd96a?style=for-the-badge&logo=modrinth&logoColor=white"></a>
  <a href="https://dovholuknf.github.io/openziti-mc/"><img alt="Website"
    src="https://img.shields.io/badge/Read%20the-docs-8b5cf6?style=for-the-badge"></a>
  <a href="https://github.com/dovholuknf/openziti-mc/releases/latest"><img alt="Latest release"
    src="https://img.shields.io/github/v/release/dovholuknf/openziti-mc?style=for-the-badge&color=ec4899"></a>
</p>

<p align="center">
  <a href="https://github.com/dovholuknf/openziti-mc/actions/workflows/ci.yml"><img alt="CI"
    src="https://github.com/dovholuknf/openziti-mc/actions/workflows/ci.yml/badge.svg?branch=main"></a>
  <a href="https://dovholuknf.github.io/openziti-mc/"><img alt="Website build"
    src="https://github.com/dovholuknf/openziti-mc/actions/workflows/pages.yml/badge.svg?branch=main"></a>
  <a href="https://modrinth.com/mod/openziti-mc"><img alt="Modrinth downloads"
    src="https://img.shields.io/modrinth/dt/openziti-mc?logo=modrinth"></a>
  <a href="LICENSE"><img alt="License" src="https://img.shields.io/badge/license-Apache--2.0-blue"></a>
</p>

**New to mods? Start with the [easy guide](docs/QUICKSTART.md)**: install, join a family world, and host your own,
step by step with pictures.

<p align="center"><img src="assets/modrinth/banners/three-steps.png"
  alt="Start in three steps: install the mod, host with Open to LAN and Network: zrok, friends join by name."></p>

## What it does

OpenZiti MC is a Fabric mod for Minecraft Java Edition. It sends the game's network traffic over
[OpenZiti](https://openziti.io), a private network that only lets in the people you allow, or over
[zrok](https://zrok.io), which runs that network for you. You pick the network on the screens you already use: **Open to
LAN** and **Add Server** get a **Network** button with **LAN**, **OpenZiti**, and **zrok** (on Minecraft 26.x you host
from the pause menu's **Host on OpenZiti / zrok...** button). Friends add your world by a name, such as `my-world`,
instead of an IP address and port. While a world is hosted over OpenZiti or zrok, the mod closes Minecraft's normal
network port, so there is nothing for strangers to find.

<p align="center"><img src="assets/modrinth/banners/no-open-ports.png" width="800"
  alt="Your world and your friend both dial out to zrok or OpenZiti. Port 25565 stays closed."></p>

<table>
  <tr>
    <td align="center"><img src="site/img/shot-host-zrok.webp" alt="Open to LAN with Network: zrok"><br>
      Host from <b>Open to LAN</b></td>
    <td align="center"><img src="site/img/shot-join-zrok.webp" alt="Add Server with Network: zrok"><br>
      Join from <b>Add Server</b></td>
  </tr>
  <tr>
    <td align="center"><img src="site/img/shot-server-list-zrok.webp" alt="Server list showing a zrok world"><br>
      Your world, in the server list</td>
    <td align="center"><img src="site/img/shot-host-openziti.webp" alt="Open to LAN with Network: OpenZiti"><br>
      Or bring your own OpenZiti network</td>
  </tr>
</table>

## Two ways to play

| | zrok | OpenZiti |
| --- | --- | --- |
| You need | a [zrok account](https://myzrok.io/) | your own OpenZiti network |
| Setup | paste your zrok enable token once, in the game | create a service, identities, and policies |
| Host | **Open to LAN** (26.x: **Host on OpenZiti / zrok...**), **Network: zrok**, a share name such as `my-world` | **Open to LAN** (26.x: **Host on OpenZiti / zrok...**), **Network: OpenZiti**, an identity file and a service name |
| Friends join with | **Add Server**, **Network: zrok**, the share name | **Add Server**, **Network: OpenZiti**, their identity file and the service name |
| Who can join | zrok accounts you list by email, or any zrok account | identities your policies allow |
| Guide | [ZROK2.md](docs/ZROK2.md) | [SETUP.md](docs/SETUP.md) and [HOSTING.md](docs/HOSTING.md) |

Both send game traffic the same way, through the OpenZiti Java SDK built into the mod. zrok only replaces the setup:
the mod asks the `zrok2` API for an identity and permissions, so you run no network of your own and no extra program.

## Get started

Everyone who plays needs the mod, and everyone uses the network the host picked.

**Joining a friend's world?** Ask your friend which network they host on (zrok or OpenZiti) and for the name to
type. Then follow [INSTALL.md](docs/INSTALL.md): it installs [Fabric Loader](https://fabricmc.net/use/installer) and the
mods, and ends with joining. With zrok you also need your own zrok account, and you send the host that account's
email address so they can let you in.

**Hosting a world?** Install the same way, then:

- [zrok](docs/ZROK2.md#host-a-world) if you don't run OpenZiti yourself. Most players want this.
- [SETUP.md](docs/SETUP.md) and [HOSTING.md](docs/HOSTING.md) if you run your own OpenZiti network.
- [SERVER-GUIDE.md](docs/SERVER-GUIDE.md) for an always-on dedicated Fabric server, over zrok or OpenZiti, from
  installing the server to players joining. Prefer slides? The
  [zrok server deck](https://dovholuknf.github.io/openziti-mc/slides/zrok/) and
  [OpenZiti server deck](https://dovholuknf.github.io/openziti-mc/slides/openziti/) walk the same steps.

On Windows, after installing Fabric Loader, one PowerShell line downloads the mods (see [INSTALL.md](docs/INSTALL.md) for
what it does first):

```powershell
iwr https://raw.githubusercontent.com/dovholuknf/openziti-mc/main/scripts/install-mods.ps1 | iex
```

Every feature on one page, each with a link to how it works: [USAGE.md](docs/USAGE.md).

Something not working? See [TROUBLESHOOTING.md](docs/TROUBLESHOOTING.md). Questions: [FAQ.md](docs/FAQ.md).

## Videos

<table>
<tr>
<td align="center" width="33%"><a href="https://youtu.be/vYlTKOqJ4MA"><img src="docs/img/videos/video-server.jpg"
  alt="Video: hosting a server over zrok"></a><br>Host a Minecraft server over zrok, no open ports (OpenZiti MC)</td>
<td align="center" width="33%"><a href="https://youtu.be/L9mlgkCLNAo"><img src="docs/img/videos/video-zrok.jpg"
  alt="Video: joining a world over zrok"></a><br>Join a friend's Minecraft world over zrok, no open ports (OpenZiti MC)</td>
<td align="center" width="33%"><a href="https://youtu.be/G3fw_0wscF8"><img src="docs/img/videos/video-openziti.jpg"
  alt="Video: joining a server over OpenZiti"></a><br>Join a Minecraft server protected by OpenZiti (OpenZiti MC)</td>
</tr>
</table>

## Supported Minecraft versions

The mod supports Fabric only. From 0.5.0, each release has one jar per band of Minecraft versions, named
`openziti-mc-<version>.mc<first>-<last>.jar` (or `.mc<version>.jar` for a band of one). Every version in a band is
tested with that band's jar, hosting and joining included. Pick the jar whose band holds your Minecraft version.

| Jar | Minecraft | Java |
| --- | --- | --- |
| `openziti-mc-0.5.0.mc1.20-1.20.4.jar` | 1.20, 1.20.1, 1.20.2, 1.20.3, 1.20.4 | 17 |
| `openziti-mc-0.5.0.mc1.20.5-1.21.11.jar` | 1.20.5, 1.20.6, 1.21, 1.21.1 through 1.21.11 | 21 |
| `openziti-mc-0.5.0.mc26.1-26.1.2.jar` | 26.1, 26.1.1, 26.1.2 | 25 |
| `openziti-mc-0.5.0.mc26.2.jar` | 26.2 | 25 |
| `openziti-mc-0.5.0.mc26.3.jar` | 26.3 | 25 |
| `openziti-mc-0.5.0.mc26.4.jar` | 26.4 | 25 |

The Minecraft Launcher brings the right Java. Releases up to 0.4.1 had one jar per Minecraft version. On 26.x, each
jar needs the Cloth Config built for its own minor (26.4 needs Cloth Config 26.4.173 or newer, and Mod Menu for 26.4 is
a beta), and a world is hosted from the pause menu's **Host on OpenZiti / zrok...** button instead of **Open to LAN**.
NeoForge and Forge are not supported.

## More

- [USAGE.md](docs/USAGE.md): every feature, with a link to the page that shows how.
- [CHANGELOG.md](docs/CHANGELOG.md): what changed in each release.
- [DEVELOPING.md](docs/DEVELOPING.md): build from source, run a dev client and server, repo layout, releases.
- [DESIGN.md](docs/DESIGN.md): how the mod hooks Minecraft's networking.
- [BLOG.md](docs/BLOG.md): a walkthrough for mod developers.
- [GAMES.md](docs/GAMES.md): the same idea for other games, coming soon.
- [TODO.md](docs/TODO.md): planned work.

## Leave a star

OpenZiti MC is built on two open source projects. A star on GitHub helps other people find them.

[![Star OpenZiti](https://img.shields.io/github/stars/openziti/ziti?style=social&label=Star%20OpenZiti)](https://github.com/openziti/ziti)
[![Star zrok](https://img.shields.io/github/stars/openziti/zrok?style=social&label=Star%20zrok)](https://github.com/openziti/zrok)
[![Star OpenZiti MC](https://img.shields.io/github/stars/dovholuknf/openziti-mc?style=social&label=Star%20OpenZiti%20MC)](https://github.com/dovholuknf/openziti-mc)

Want your own business to work like this, reachable only by the people you allow? OpenZiti and zrok are open source,
so you can run them yourself. If you would rather not run them, [NetFoundry](https://netfoundry.io), the company that
builds both and runs the free zrok.io service, runs them for you.

## License

Apache-2.0. See [LICENSE](LICENSE).
