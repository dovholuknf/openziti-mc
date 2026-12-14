# OpenZiti MC

Play with friends without port forwarding. Host and join worlds over OpenZiti or zrok.

OpenZiti MC carries Minecraft's network traffic over [OpenZiti](https://openziti.io), a private network that only lets
in the people you allow, or over [zrok](https://zrok.io), which runs that network for you. No public IP and no server
rental. Friends add your world by a name, and while it is hosted, the mod closes Minecraft's normal port.

## Two ways to play

- **zrok**: use a [zrok account](https://myzrok.io/). Paste your account token once, in the game. The mod calls the
  `zrok2` API itself to host your world as a private share, such as `my-world`, and to let friends join it. No
  OpenZiti network to run and no extra program. Choose who can join: only the zrok account emails you list, or any
  zrok account that knows the name.
- **OpenZiti**: bring your own OpenZiti network. Choose an identity file (`.json`, or a `.jwt` the mod enrolls for
  you) and host or join by service name.

## How to use it

- **Host**: open a world, click **Open to LAN**, and click **Network** until it shows **zrok** or **OpenZiti**. Fill
  in the share name, or the identity file and service name, and click **Start**. The mod binds the world to the
  network and closes the normal TCP listener, so the world does not stay open on any port. A dedicated Fabric server
  works too.
- **Join**: **Multiplayer**, **Add Server**, the same **Network** button, and the share name or service name. Normal
  servers keep working.
- **See the connection**: press **F3** for the router you are on and its latency. **Reconnect** on the pause menu
  joins again over a fresh connection.

Minecraft still checks each player's Microsoft account, so offline accounts cannot join.

Guides: [website](https://dovholuknf.github.io/openziti-mc/),
[install and join](https://github.com/dovholuknf/openziti-mc/blob/main/docs/INSTALL.md),
[zrok](https://github.com/dovholuknf/openziti-mc/blob/main/docs/ZROK2.md),
[OpenZiti network setup](https://github.com/dovholuknf/openziti-mc/blob/main/docs/SETUP.md),
[troubleshooting](https://github.com/dovholuknf/openziti-mc/blob/main/docs/TROUBLESHOOTING.md).

## Requirements

- Minecraft Java Edition 1.20 to 1.21.11 with Fabric Loader. One file covers 1.20 to 1.20.4, another 1.20.5 to
  1.21.11.
- [Fabric API](https://modrinth.com/mod/fabric-api) and [Cloth Config](https://modrinth.com/mod/cloth-config).
- [Mod Menu](https://modrinth.com/mod/modmenu), recommended: it adds the button that opens the settings.
- A zrok account, or an OpenZiti network.

## Limitations

- Fabric only. NeoForge, Forge, and Bedrock are not supported.
- Every player needs the mod, on the same Minecraft version as the host.
- The OpenZiti SDK is bundled, so each jar is about 30 MB.

## How it works

Two Mixins hook Minecraft's Netty `Bootstrap` and `ServerBootstrap` and swap in the OpenZiti SDK's channel; a third
skips DNS for OpenZiti names. The game's packets are untouched. The SDK picks the edge router with the lowest latency.
Details in [DESIGN.md](https://github.com/dovholuknf/openziti-mc/blob/main/docs/DESIGN.md).

## Credits

- [openziti/ziti-sdk-jvm](https://github.com/openziti/ziti-sdk-jvm): its `ziti-netty` module made this a small mod.
- [vgskye/e4mc-minecraft-architectury](https://github.com/vgskye/e4mc-minecraft-architectury): the Mixin shapes for
  `Connection` and `ServerConnectionListener`, and the placeholder `InetSocketAddress` pattern.

Apache-2.0. Source at [github.com/dovholuknf/openziti-mc](https://github.com/dovholuknf/openziti-mc).
