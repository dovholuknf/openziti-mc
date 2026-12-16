# Other games

<div class="soon" role="note">
<p class="soon-status">In the works</p>
<p class="soon-title">8 more games. <span class="grad">Same trick.</span></p>
<p class="soon-copy">Companion mods and tools that carry each game over OpenZiti, so the host opens no port. They are
not released yet, and their code is not on this repo's main branch.</p>
<ul class="soon-games">
<li><b>Terraria</b><code>ozte-</code></li>
<li><b>Valheim</b><code>ozvh-</code></li>
<li><b>7 Days to Die</b><code>oz7d-</code></li>
<li><b>RimWorld</b><code>ozrw-</code></li>
<li><b>Stardew Valley</b><code>ozsv-</code></li>
<li><b>Project Zomboid</b><code>ozpz-</code></li>
<li><b>Factorio</b><code>ozfa-</code></li>
<li><b>Don't Starve Together</b><code>ozds-</code></li>
</ul>
</div>

The idea behind OpenZiti MC works for other multiplayer games too: carry the game's traffic over OpenZiti, so the host
opens no port, and let `zrok2` do the setup for people who don't run an OpenZiti network.

Each has the same two modes as the Minecraft mod: **OpenZiti mode** with your own network, and **`zrok2` mode**, where
the mod calls the `zrok2` API itself (the Factorio and Don't Starve Together programs instead need `zrok2 enable` run
once on each computer). Where a game lets mods use the network, the mod plugs in; players type a share
token or service name where the game asks for an address. Where it doesn't, a small companion program does the same
outside the game.

| Game | How | Players type | `zrok2` token prefix |
| --- | --- | --- | --- |
| Terraria | tModLoader mod | Join via IP | `ozte-` |
| Valheim | BepInEx plugin | the server list's Add server box | `ozvh-` |
| 7 Days to Die | code mod (`IModApi`) | Join a Game, Connect to IP | `oz7d-` |
| RimWorld | add-on to the Multiplayer mod | Multiplayer's Direct tab | `ozrw-` |
| Stardew Valley | SMAPI mod | Co-op, Join LAN Game | `ozsv-` |
| Project Zomboid | Java agent | the server IP field | `ozpz-` |
| Factorio | companion program `ozfa`, or the `zrok2` command line | a local address the program listens on, such as `127.0.0.1:34200` | `ozfa-` |
| Don't Starve Together | companion program `ozds`, or the `zrok2` command line | a local address the program listens on | `ozds-` (`ozds-<name>-<port>`) |

Factorio and Don't Starve Together mods cannot open network connections, so they use a companion program on each
computer instead of a mod.
