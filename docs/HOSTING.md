# Host a world over OpenZiti

Host a Minecraft world on your own OpenZiti network, so friends connect by service name and your computer opens no
port to the internet. To host without running an OpenZiti network, use [zrok](ZROK2.md#host-a-world) instead.

This guide starts after the network exists. [SETUP.md](SETUP.md) creates the service, the identities, and the
policies. Installing the mod is in [INSTALL.md](INSTALL.md).

## What hosting does

When you start a world on **Network: OpenZiti**, the mod binds your server to the OpenZiti service when it starts
listening, and then closes Minecraft's normal TCP listener, so the world does not stay open on any port. Only
identities allowed to **Dial** the service can reach the world, and only identities allowed to **Bind** it can host
it. If the mod cannot bind the service, it closes the TCP listener anyway and the world is not opened: it fails
closed, and chat says why.

You do not need a dedicated server. Minecraft's own **Open to LAN** button starts the same server code, and the mod
binds it to OpenZiti.

## You need

- An identity allowed to **Bind** the service: `server-mc.json` from SETUP.md, or any identity with the
  `minecraft-server` role attribute. An enrolled `.json` or a one-time `.jwt` both work.
- The service name (`openziti-mc` in SETUP.md).
- The mod installed on the host ([INSTALL.md](INSTALL.md)).

## Open the world

1. Start Minecraft with the Fabric profile and open a world in **Singleplayer**.
2. Press **Esc** and click **Open to LAN**.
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
[ziti-minecraft] Binding Minecraft server to OpenZiti service 'openziti-mc'
[ziti-minecraft] Ziti listener bound on service 'openziti-mc'
[ziti-minecraft] Closing vanilla TCP listener(s) -- Ziti-only mode
```

The screen remembers the network, identity, and service, so next time it opens ready to start. You do not change any
setting or restart Minecraft to host. The choice applies to that one world: **Network: LAN** opens a world on the
local network as usual.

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

The mod measures the latency to each edge router it may use. A joining game connects through the one with the lowest
latency. A hosting game binds on every router it can reach, or on the 1.20 to 1.20.4 jar, on the one with the lowest
latency. Both log what they picked. If you run an edge router at home, games on your home network pick it by
themselves, so a player in the same house stays on your LAN. Press **F3** in game to see the router you are connected
through; see [TROUBLESHOOTING.md](TROUBLESHOOTING.md#see-the-connection).

## A dedicated server

New to Fabric servers? The [OpenZiti server slides](https://dovholuknf.github.io/openziti-mc/slides/openziti/) walk
through it from an empty folder.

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
