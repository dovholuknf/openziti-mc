# Set up an OpenZiti network for Minecraft

This guide is for whoever runs the OpenZiti network that players host and join on with **Network: OpenZiti**. It
creates one service for the world, one identity for the host, one for each player, and the policies that connect
them. Players and hosts then follow [INSTALL.md](INSTALL.md) and [HOSTING.md](HOSTING.md).

No OpenZiti network and don't want one? Use [zrok](ZROK2.md); zrok does all of this for you.

[![Video: joining a server over OpenZiti](img/videos/video-openziti.jpg)](https://youtu.be/G3fw_0wscF8)

Join a Minecraft server protected by OpenZiti (OpenZiti MC)

## You need

1. An OpenZiti controller and at least one edge router with the `public` role attribute, reachable from the host and
   every player. For a quick test network, `ziti edge quickstart` runs both in one process. To set up a lasting one,
   see the [OpenZiti getting started guide](https://netfoundry.io/docs/openziti/get-started/network/).
   More routers are fine: each game picks the one with the lowest latency. A router at the host's home, with the
   `public` attribute, keeps players in the same house on the LAN ([HOSTING.md](HOSTING.md#routers)).
2. The `ziti` CLI, logged in: `ziti edge login <controller>:1280 -u admin -p <password>`.

## The quick way

[`setup-ziti.ps1`](../setup-ziti.ps1) runs steps 1 to 4 below. It asks for the controller and admin password, then
creates the `server-mc` and `client-mc` identities, the `openziti-mc` service, the policies, and the enrolled
`server-mc.json` and `client-mc.json` files in the current folder.

```powershell
powershell -ExecutionPolicy Bypass -File .\setup-ziti.ps1
```

## Step 1: create identities

Tag each identity with a role attribute. The policies grant access by attribute, so adding a player later is one
command and no policy change.

```powershell
# The host
ziti edge create identity server-mc --role-attributes minecraft-server -o server-mc.jwt
# A player; repeat with a new name for each player
ziti edge create identity client-mc --role-attributes minecraft-clients -o client-mc.jwt
```

Each command writes a one-time enrollment token (`.jwt`).

## Step 2: create the service

```powershell
ziti edge create service openziti-mc
```

The mod dials and binds the service by name, so the service needs no intercept or host config. Keep the default
`encryptionRequired: true` for end-to-end encryption.

## Step 3: create the policies

```powershell
# minecraft-server identities may host (Bind) the service
ziti edge create service-policy mc-bind Bind `
    --service-roles '@openziti-mc' --identity-roles '#minecraft-server'
# minecraft-clients identities may join (Dial) it
ziti edge create service-policy mc-dial Dial `
    --service-roles '@openziti-mc' --identity-roles '#minecraft-clients'
# Both may use the public edge routers
ziti edge create edge-router-policy mc-erp `
    --edge-router-roles '#public' --identity-roles '#minecraft-server,#minecraft-clients'
# The service may use the public edge routers
ziti edge create service-edge-router-policy mc-serp `
    --service-roles '@openziti-mc' --edge-router-roles '#public'
```

A network made by `ziti edge quickstart` already has catch-all router policies, so `mc-erp` and `mc-serp` change
nothing there. They keep this setup complete on any network.

A host that should also join other worlds needs Dial too: give it both attributes,
`--role-attributes minecraft-server,minecraft-clients`.

## Step 4: enroll the identities

The mod enrolls a `.jwt` itself when a player picks it with **Choose Identity File...**, and saves the `.json` in
their `config/openziti/`. So you can hand each player their `.jwt` and let the game do it. To enroll them yourself
instead, for a dedicated server or to send a ready `.json`:

```powershell
ziti edge enroll --jwt server-mc.jwt -o server-mc.json
ziti edge enroll --jwt client-mc.jwt -o client-mc.json
```

A `.jwt` works once, whoever enrolls it. A `.json` holds a private key and a `.jwt` can make one: give each only to
its owner, by USB stick or a file share you trust, never by email or chat.

## Step 5: check

```powershell
ziti edge policy-advisor identities -q client-mc
```

```
OKAY : client-mc (1) -> openziti-mc (1) Common Routers: (1/1) Dial: Y Bind: N
```

The host identity shows `Dial: N Bind: Y`. Anything else is explained in
[TROUBLESHOOTING.md](TROUBLESHOOTING.md#check-permissions-with-policy-advisor).

## Next

- The host: [HOSTING.md](HOSTING.md), with `server-mc.json` or `server-mc.jwt`.
- Each player: [INSTALL.md](INSTALL.md), with their own `.json` or `.jwt` and the service name `openziti-mc`.

To add a player later, repeat steps 1 and 4 with a new name and the `minecraft-clients` attribute.
