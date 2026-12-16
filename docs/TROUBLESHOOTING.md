# Troubleshooting

<!-- issue-form -->
**Still stuck? [File a GitHub issue](https://github.com/dovholuknf/openziti-mc/issues/new?template=bug.yml)** with your
Minecraft version, the network, what you see, and `logs/openziti-mc.log`.
<!-- /issue-form -->

Start with three things: what Minecraft says on screen, the status at the top of the mod's settings screen (**Mods**,
**OpenZiti MC**, settings button), and the mod's log, `logs/openziti-mc.log` in your Minecraft folder. In a world,
**F3** shows the connection ([below](#see-the-connection)).

## Joining

| What you see | Why | Fix |
| --- | --- | --- |
| "Incompatible mods" when Minecraft starts, or a crash naming OpenZiti MC | The OpenZiti MC jar is for another band of Minecraft versions | Use the jar whose band holds your version ([INSTALL.md](INSTALL.md#by-hand)). |
| No **Network** button on **Add Server** | The mod did not load | Check that the jar is in `mods` and that you started the Fabric profile. |
| **Done** stays grey | Something is missing | Hover over **Done**: it says what, such as "Choose an identity file first" or "Enter your zrok account token". |
| **Nobody is hosting this server right now.** | The name is right and you may join, but the host's world is not open | Ask the host to open the world, then join again. |
| zrok: the join fails, and the log shows `zrok2 access to '...' failed` | The host's world is set to **Only These Emails** and your account is not on the list, or the share name is wrong | Send the host your zrok account email, or check the name. After the host adds you and hosts again, wait 30 seconds before you join: the mod does not ask zrok again sooner. |
| OpenZiti: "Couldn't connect" right away | Wrong service name, or your identity may not dial the service | Check the spelling, then run [policy-advisor](#check-permissions-with-policy-advisor). |
| The identity file shows "(not found)" or an enrollment error | The file moved, or the `.jwt` was used before | Choose the file again. A used `.jwt` cannot be enrolled twice; choose the `.json` it made, in `config/openziti/`, or ask for a new `.jwt`. |
| **zrok setup failed** | The account token is wrong, or zrok could not be reached | Copy the token again from your account page at zrok.io. The reason is also on the settings screen's red **zrok2:** line. |
| Join waits about 30 seconds, then fails | Your game started before the host was up and has not seen the service yet | Wait a minute and join again, or restart Minecraft. Start the host first next time. |
| Joins, then is kicked during login | The host checks Microsoft accounts and yours did not pass | Sign in to the launcher with a real account. Offline accounts cannot join. Dev clients: see [DEVELOPING.md](DEVELOPING.md). |
| `This server has no Network chosen` | It has no saved network and its address is one word, which 0.4.x dialed over OpenZiti | Edit it and set **Network**: OpenZiti, or Internet / LAN for a normal server. |
| `You are not white-listed on this server!` | The server has its whitelist on. Vanilla servers 26.3 and 26.4 write `white-list=true` in a new `server.properties` (1.20.1, 1.21.11, 26.1 and 26.2 write `false`), so even the owner is refused | In the server console run `whitelist add <player>`, or set `white-list=false` in `server.properties` and restart. |
| OpenZiti servers vanished or stopped working in the Modrinth app | The app's **Multiplayer servers** sync shares one server list across instances. Quitting an instance that does not have the mod can strip the OpenZiti settings from the shared list, and an identity path that points into one instance breaks in the others | In the Modrinth app, turn off **Multiplayer servers** sync for that instance, then add the server again. |
| Lag, or a far-away router | The connection went through a slow router | Press **F3** to see it. **Reconnect** on the pause menu joins again and picks again. |

## Hosting

| What you see | Why | Fix |
| --- | --- | --- |
| **Start OpenZiti World** or **Start zrok World** stays grey | Something is missing | Hover over it: it says what. A share name may use lowercase letters, digits, and dashes, up to 27. |
| Chat: `OpenZiti hosting failed: ...` | The identity may not bind the service, or the service does not exist | Run [policy-advisor](#check-permissions-with-policy-advisor) on the host identity; it needs `Bind: Y`. |
| Chat: `zrok hosting failed: ...` | See the `zrok2` table below | |
| Log shows `Binding Minecraft server to ... (no TCP listener)` | Expected | The world listens only on OpenZiti or zrok. Pick **Network: LAN** to open it on the local network instead. |
| Dedicated server: `OpenZiti server is enabled but serviceName is empty` | No service name | Set `serviceName` in `config/openziti.json`. |

## zrok

| What you see | Fix |
| --- | --- |
| `no zrok2 environment at ...` | Paste your account token on **Open to LAN** (on 26.x, **Host on OpenZiti / zrok...**) or **Add Server** with **Network: zrok**. A dedicated server takes `zrok2AccountToken` in `config/openziti.json`. See [ZROK2.md](ZROK2.md#set-up). |
| `share ... belongs to another environment` | The share was made on another computer. Host it there, or pick another share name. |
| `share token ... is taken or not allowed` | Someone has that name. Pick another one. |
| `is open but the setting says closed` (or the reverse) | Dedicated server only: `zrok2` cannot change this on an existing share. Change the setting back, or set `zrok2RemakeShare` to `true` ([ZROK2.md](ZROK2.md#a-dedicated-server)). |
| `zrok2 refused the friend list` | Every entry in the email list must be a zrok account email. |
| A friend cannot join after you switched **Who Can Join** | Their old access was removed with the share. Their mod makes a new one on the next join, which can take up to a minute. |
| A friend you took off the list can still join | Their access lasts until their game exits or the share is deleted. See [ZROK2.md](ZROK2.md#who-can-join-and-taking-someone-off). |

### zrok "share not found"

![zrok's "share not found" page](images/shot-zrok-share-not-found.png)

This page comes from zrok, not from the game. zrok has no live share with that name, which means the host is not
sharing right now. Check, in order:

1. The host's world is open and the game is still running. A share lasts only while the host's game runs.
2. The name is the one the host sees on **Open to LAN** (on 26.x, **Host on OpenZiti / zrok...**) or in
   `zrok2ShareName`. It is not case sensitive, but a typo gives this page.
3. The host chose **Network: zrok**. With **Network: OpenZiti** or **LAN** there is no zrok share to find.
4. Ask the host to close the world and open it again. The share is made again and can take up to a minute to show up.

## See the connection

Press **F3** while you play. Below the left column, lines starting with `[Ziti]` show:

- joining: the network and the service or share, the entry router's latency, and its address;
- hosting: the service or share, and the routers it is bound on (`Terminators on 2 routers:`), each with its latency.

A plain TCP connection shows no `[Ziti]` lines.

**Reconnect**, in the top left corner of the pause menu while you are on an OpenZiti or zrok server, disconnects and
joins the same server again over a new connection, which picks the router again.

**Network Debug**, in the mod's settings, logs the OpenZiti SDK at DEBUG, including every router it measured and the
one each connection picked. It takes effect when you save. Turn it off again when you are done; the log grows fast.

## Check permissions with policy-advisor

OpenZiti only. On the machine with the `ziti` CLI:

```powershell
ziti edge policy-advisor identities -q <identity-name>
```

```
OKAY : client-mc (1) -> openziti-mc (1) Common Routers: (1/1) Dial: Y Bind: N
```

- `Dial: N` on a player, or `Bind: N` on the host: the identity lacks the role attribute the policy wants. Fix with
  `ziti edge update identity <name> --role-attributes <attribute>`.
- `Common Routers: (0/1)`: the identity cannot reach any edge router the service uses. Check the edge router
  policies (`mc-erp`, `mc-serp` in [SETUP.md](SETUP.md)).
- Players connect but the host is not found: `ziti edge list terminators` should list your service while the world
  is open.

## Logs

The mod writes its lines, and the OpenZiti SDK's, to `logs/openziti-mc.log` in the Minecraft folder. Minecraft's
`logs/latest.log` has them too, with everything else.

Before you post a log, remove your friends' emails (the mod logs who it granted and revoked on a zrok share) and,
for an Only These Emails share, the share name.

| Launcher | Minecraft folder |
| --- | --- |
| Minecraft Launcher, Windows | `%APPDATA%\.minecraft` |
| Minecraft Launcher, macOS | `~/Library/Application Support/minecraft` |
| Minecraft Launcher, Linux | `~/.minecraft` |
| Modrinth App, Prism, MultiMC | the instance folder; see the launcher's "open folder" button |
| Dedicated server | the server folder |

Watch the log while you play (Windows):

```powershell
Get-Content -Wait "$env:APPDATA\.minecraft\logs\openziti-mc.log"
```
