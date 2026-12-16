# Host a world over OpenZiti

Host a Minecraft world on your own OpenZiti network, so friends connect by service name and your computer opens no
port to the internet. To host without running an OpenZiti network, use [zrok](ZROK2.md#host-a-world) instead.

This guide starts after the network exists. [SETUP.md](SETUP.md) creates the service, the identities, and the
policies. Installing the mod is in [INSTALL.md](INSTALL.md).

## What hosting does

When you start a world on **Network: OpenZiti**, the mod binds your server to the OpenZiti service in place of
Minecraft's normal TCP listener, which is never opened: the world is not on any port, not even while the bind runs.
Only identities allowed to **Dial** the service can reach the world, and only identities allowed to **Bind** it can
host it. If the mod cannot bind the service, nothing is listening and the world is not opened: it fails closed, and
chat says why.

You do not need a dedicated server. Minecraft's own **Open to LAN** button starts the same server code, and the mod
binds it to OpenZiti.

## You need

- An identity allowed to **Bind** the service: `server-mc.json` from SETUP.md, or any identity with the
  `minecraft-server` role attribute. An enrolled `.json` or a one-time `.jwt` both work.
- The service name (`openziti-mc` in SETUP.md).
- The mod installed on the host ([INSTALL.md](INSTALL.md)).

## Open the world

1. Start Minecraft with the Fabric profile and open a world in **Singleplayer**.
2. Press **Esc** and click **Open to LAN**. On Minecraft 26.x, click **Host on OpenZiti / zrok...** instead: the
   steps below are the same on that screen.
3. Click **Network** until it shows **OpenZiti**.
4. Click **Choose Identity File...** and pick the host identity, or drop the file on the window. A `.jwt` is enrolled
   on the spot and saved as a `.json` in `config/openziti/`; pick that `.json` next time, because a `.jwt` works only
   once.
5. Type the service name in **Service Name**. The screen shows **Friends join with:** and the name.
6. Click **Start OpenZiti World**.

Chat shows:

```
OpenZiti: hosting service 'openziti-mc'. Friends add a server with Network: OpenZiti and Service Name: openziti-mc
```

and `logs\openziti-mc.log` shows:

```
[ziti-minecraft] Binding Minecraft server to OpenZiti service 'openziti-mc' (no TCP listener)
[ziti-minecraft] Ziti listener bound on service 'openziti-mc'
```

The screen remembers the network, identity, and service, so next time it opens ready to start. You do not change any
setting or restart Minecraft to host. The choice applies to that one world: **Network: LAN** opens a world on the
local network as usual. On 26.x the **Host on OpenZiti / zrok...** screen has no LAN choice: for plain LAN, use
vanilla's **Open to LAN**, which the mod leaves as it is.

Start the host before your friends start Minecraft. A player whose game started before the service was bound may
not see it for about a minute; see [TROUBLESHOOTING.md](TROUBLESHOOTING.md).

The identity file holds a private key, so move it by USB stick or a file share you trust. The identity you host with
does not have to be the one you join other worlds with: each server entry on **Add Server** keeps its own identity
file.

## Tell your friends

Each friend needs:

- Their own identity allowed to **Dial** the service (`minecraft-clients` role attribute in SETUP.md). Give every
  player a separate identity rather than one shared file.
- The service name.
- The mod, installed with [INSTALL.md](INSTALL.md).

They join with **Multiplayer**, **Add Server**, **Network: OpenZiti**, their identity file, and the service name.

Minecraft still checks each player's Microsoft account when they join your world, so a player needs a real,
signed-in account. Offline or cracked accounts cannot join.

## Routers

The mod measures the latency to each edge router it may use, for a short window (about a second when joining, three
when hosting). A joining game connects through the one with the lowest latency it measured. A hosting game binds on every router it can reach, or on the 1.20 to 1.20.4 jar, on the one with the lowest
latency. Both log what they picked. If you run an edge router at home, games on your home network pick it by
themselves, so a player in the same house stays on your LAN. Press **F3** in game to see the router you are connected
through; see [TROUBLESHOOTING.md](TROUBLESHOOTING.md#see-the-connection).

## A dedicated server

New to Fabric servers? [SERVER-GUIDE.md](SERVER-GUIDE.md) goes step by step, from installing the server to players
joining, over OpenZiti or zrok. The [OpenZiti server slides](https://dovholuknf.github.io/openziti-mc/slides/openziti/)
show the same steps.

A dedicated Fabric server has no **Open to LAN** screen, so it reads its choices from its own
`config/openziti.json`. Put the mod and Fabric API in the server's `mods` folder (Cloth Config too, which the mod
requires), and the bind identity at `config/openziti/identity.json` under the server folder. Start the server once to
make the settings file, stop it, and set:

```json
{
  "identityPath": "config/openziti/identity.json",
  "serverEnabled": true,
  "serviceName": "openziti-mc"
}
```

Leave the other keys as the mod wrote them. The mod binds when the server starts. `/publish` in a single player world
follows the same settings.

Leave `online-mode=true` in `server.properties` for real players. Minecraft still checks each player's Microsoft
account on top of the OpenZiti identity check.

## Voice chat

With Simple Voice Chat installed on the host and the players, voice goes over the same OpenZiti service as the
game: no extra service, intercept or policy. Voice is no wider open than the game: while the host listens on
OpenZiti only, Simple Voice Chat's UDP port takes the host's own loopback traffic only, and the mod's voice socket
replaces any other Simple Voice Chat plugin's (the log names it). If the mod can't hold that socket on the
host's Simple Voice Chat version, voice is off on the host and the log says so. Voice needs a single hosting
instance on the service: with several hosts bound to it for failover, a player's voice can reach a host they are not
playing on, and stays off. See [DESIGN.md](DESIGN.md#simple-voice-chat).

## Settings

The OpenZiti keys in `config/openziti.json`. The mod's settings screen (**Mods**, **OpenZiti MC**, settings button)
has all but `identityPath`. The zrok keys are in [ZROK2.md](ZROK2.md#settings).

| Setting | Default | Meaning |
| --- | --- | --- |
| `identityPath` | `config/openziti/identity.json` | Identity a dedicated server or `/publish` hosts with, and the one new server entries start from. A `.jwt` here is enrolled on first use and the key then points at the saved `.json`. |
| `serverEnabled` | `false` | Dedicated server and `/publish`: host over OpenZiti (over zrok with `serverNetwork`: `zrok`) with no TCP port. **Open to LAN** picks its own network. |
| `serviceName` | `openziti-mc` | Service a dedicated server or `/publish` binds. |
| `networkDebug` | `false` | Logs the OpenZiti SDK at DEBUG, including every router measured and the one picked. Takes effect when you save; the others need a restart. |

## Remove a player

A player can join only while their identity is allowed to **Dial** the service. To stop someone joining, on the
machine where you run the `ziti` CLI, either delete their identity:

```powershell
ziti edge delete identity <their identity name>
```

or take away the role attribute the Dial policy matches (`minecraft-clients` in SETUP.md). `--role-attributes`
replaces the whole list, so name only the attributes they should keep:

```powershell
ziti edge update identity <their identity name> --role-attributes <attributes to keep>
```

To check what an identity may do, see [Check permissions with
policy-advisor](TROUBLESHOOTING.md#check-permissions-with-policy-advisor).
