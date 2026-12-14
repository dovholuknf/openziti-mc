# Other games

The idea behind OpenZiti MC works for other multiplayer games too: carry the game's traffic over OpenZiti, so the host
opens no port, and let `zrok2` do the setup for people who don't run an OpenZiti network. Companion mods and tools for
eight more games are **coming soon**. They are not released yet, and their code is not on this repo's main
branch.

Each has the same two modes as the Minecraft mod: **OpenZiti mode** with your own network, and **`zrok2` mode**, where
the mod calls the `zrok2` API itself (the Factorio and Don't Starve Together programs instead need `zrok2 enable` run
once on each computer). Where a game lets mods use the network, the mod plugs in; players type a share
token or service name where the game asks for an address. Where it doesn't, a small companion program does the same
outside the game.

| Game | Status | How | Players type | `zrok2` token prefix |
| --- | --- | --- | --- | --- |
| Terraria | **Coming soon** | tModLoader mod | Join via IP | `ozte-` |
| Valheim | **Coming soon** | BepInEx plugin | the server list's Add server box | `ozvh-` |
| 7 Days to Die | **Coming soon** | code mod (`IModApi`) | Join a Game, Connect to IP | `oz7d-` |
| RimWorld | **Coming soon** | add-on to the Multiplayer mod | Multiplayer's Direct tab | `ozrw-` |
| Stardew Valley | **Coming soon** | SMAPI mod | Co-op, Join LAN Game | `ozsv-` |
| Project Zomboid | **Coming soon** | Java agent | the server IP field | `ozpz-` |
| Factorio | **Coming soon** | companion program `ozfa`, or the `zrok2` command line | a local address the program listens on, such as `127.0.0.1:34200` | `ozfa-` |
| Don't Starve Together | **Coming soon** | companion program `ozds`, or the `zrok2` command line | a local address the program listens on | `ozds-` (`ozds-<name>-<port>`) |

Factorio and Don't Starve Together mods cannot open network connections, so they use a companion program on each
computer instead of a mod.
