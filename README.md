# OpenZiti MC

[![CI](https://github.com/dovholuknf/openziti-mc/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/dovholuknf/openziti-mc/actions/workflows/ci.yml)
[![Website](https://github.com/dovholuknf/openziti-mc/actions/workflows/pages.yml/badge.svg?branch=main)](https://dovholuknf.github.io/openziti-mc/)
[![Release](https://img.shields.io/github/v/release/dovholuknf/openziti-mc)](https://github.com/dovholuknf/openziti-mc/releases/latest)
[![Modrinth downloads](https://img.shields.io/modrinth/dt/openziti-mc?logo=modrinth)](https://modrinth.com/mod/openziti-mc)
[![License](https://img.shields.io/badge/license-Apache--2.0-blue)](LICENSE)

Play with friends without port forwarding. Host and join worlds over OpenZiti or zrok.

OpenZiti MC is a Fabric mod for Minecraft Java Edition. It sends the game's network traffic over
[OpenZiti](https://openziti.io), a private network that only lets in the people you allow, or over
[zrok](https://zrok.io), which runs that network for you. You pick the network on the screens you already use:
**Open to LAN** and **Add Server** get a **Network** button with **LAN**, **OpenZiti**, and **zrok**. Friends add your
world by a name, such as `my-world`, instead of an IP address and port. While a world is hosted over OpenZiti or zrok,
the mod closes Minecraft's normal network port, so there is nothing for strangers to find.

- **Website**: https://dovholuknf.github.io/openziti-mc/
- **Modrinth**: https://modrinth.com/mod/openziti-mc
- **Releases**: https://github.com/dovholuknf/openziti-mc/releases

## Two ways to play

| | zrok | OpenZiti |
| --- | --- | --- |
| You need | a [zrok account](https://myzrok.io/) | your own OpenZiti network |
| Setup | paste your zrok account token once, in the game | create a service, identities, and policies |
| Host | **Open to LAN**, **Network: zrok**, a share name such as `my-world` | **Open to LAN**, **Network: OpenZiti**, an identity file and a service name |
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

On Windows, after installing Fabric Loader, one PowerShell line downloads the mods (see [INSTALL.md](docs/INSTALL.md) for
what it does first):

```powershell
iwr https://raw.githubusercontent.com/dovholuknf/openziti-mc/main/scripts/install-mods.ps1 | iex
```

Something not working? See [TROUBLESHOOTING.md](docs/TROUBLESHOOTING.md). Questions: [FAQ.md](docs/FAQ.md).

## Supported Minecraft versions

The mod supports Fabric only. From 0.5.0, each release has one jar per band of Minecraft versions, named
`openziti-mc-<version>.mc<first>-<last>.jar`. Every version in a band is tested with that band's jar, hosting and
joining included. Pick the jar whose band holds your Minecraft version.

| Jar | Minecraft | Java |
| --- | --- | --- |
| `openziti-mc-0.5.0.mc1.20-1.20.4.jar` | 1.20, 1.20.1, 1.20.2, 1.20.3, 1.20.4 | 17 |
| `openziti-mc-0.5.0.mc1.20.5-1.21.11.jar` | 1.20.5, 1.20.6, 1.21, 1.21.1 through 1.21.11 | 21 |

The Minecraft Launcher brings the right Java. Releases up to 0.4.1 had one jar per Minecraft version. Minecraft 26.1
and later are in progress; see [TODO.md](docs/TODO.md). NeoForge and Forge are not supported.

## More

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
