# FAQ

## What is OpenZiti?

[OpenZiti](https://openziti.io) is an open source private network. Every program on it has an identity, and the
network carries a connection only when a policy allows that identity to reach that service. Once a world is
hosted over OpenZiti or zrok, the mod closes Minecraft's own listening port, so nobody on the internet can find it or
knock on it.

## What is zrok, and why `zrok2`?

[zrok](https://zrok.io) is a sharing service built on OpenZiti. It runs the OpenZiti network for you and hands out
shares and accesses through a small API. `zrok2` is its current version; the mod's settings file, the `zrok2`
command line program, and the API all use that name. When you pick **Network: zrok**, the mod calls the `zrok2` API
itself, so you do not install the `zrok2` program.

## Who is it for?

It is for groups of friends who want to play together without renting a server or opening their router.
Every player needs the mod, and with zrok every player needs a zrok account, so it does not suit a public
community server that anyone should be able to join with a plain Minecraft client.

## zrok or OpenZiti?

Use zrok unless you already run an OpenZiti network. zrok needs a zrok account and your account token, pasted once in
the game. OpenZiti gives you full control of the network and its policies, and needs someone to run it. You pick on
**Open to LAN** and **Add Server**, per world and per server entry, so you can use both.

## Do I need to open a port, or know my IP address?

No. The host's computer only makes outgoing connections to the network. Friends connect by name.

## Does everyone need the mod?

Yes. The host and every player need OpenZiti MC, on the same Minecraft version.

## Can I still join normal servers?

Yes. A server entry on **Network: Internet / LAN** works as before, whatever its address. Only entries you set to
OpenZiti or zrok go through the mod. **Direct Connection** and servers added before 0.5.0 have no saved network, so the
mod guesses: `ozmc-<name>` is zrok, a single word with no dot or port is OpenZiti, and anything else is a normal
server ([INSTALL.md](INSTALL.md#step-4-join)).

## Does a friend need a zrok account to join my zrok world?

Yes. Each player's mod uses their own zrok account to get access. **Only These Emails** lets in only the emails you
list; **Anyone Can Join** lets in any zrok account that knows the share name.

## I took a friend off my zrok list. Why can they still join?

zrok checks the list when a friend's game asks for access, not on every connection. A friend who already joined keeps
that access until their game exits (the mod deletes it then) or the share is deleted. To cut them off right away, stop
hosting, delete the share, and host again with the same name: the mod makes it again and only your list gets in. The
steps are in [ZROK2.md](ZROK2.md#who-can-join-and-taking-someone-off).

## Who can reach my world?

Only identities allowed to join can reach it, and only through the share token or service name:

- **zrok, Only These Emails** (the default): you and the zrok accounts whose emails you list.
- **zrok, Anyone Can Join**: any zrok account that knows the share name.
- **OpenZiti**: identities your Dial policy allows.

Minecraft still checks each player's Microsoft account as usual, also on a single player world opened to friends, so
offline or cracked accounts cannot join. A whitelist on your server still applies.

## Is the traffic encrypted?

Yes, end to end, on both networks. On OpenZiti the service requires encryption by default (`ziti edge create
service` sets `encryptionRequired: true`). On zrok, zrok creates the service for a private share with encryption
required.

## Where is my zrok account token kept? Is it secret?

It is secret: anyone with it can use your zrok account. You paste it into the game once. The mod uses it to enable a
`zrok2` environment, which it saves in `~/.zrok2/environment.json`, and keeps no other copy. A dedicated server takes
it in `config/openziti.json` and removes it from there once the environment exists. Don't share
`environment.json`.

## Is there a dedicated server?

Any Fabric server with the mod can host, on either network; see [HOSTING.md](HOSTING.md#a-dedicated-server) and
[ZROK2.md](ZROK2.md#a-dedicated-server), or the step-by-step slides for
[zrok](https://dovholuknf.github.io/openziti-mc/slides/zrok/) and
[OpenZiti](https://dovholuknf.github.io/openziti-mc/slides/openziti/). You don't need one: **Open to LAN** in a
normal game hosts too.

## Does it work with NeoForge, Forge, or Bedrock?

No. The mod supports Fabric on Java Edition only.

## Which router does my game use?

The one with the lowest latency. The mod measures each edge router it may use and logs its pick. If you run an
OpenZiti edge router at home, games on your home network use it by themselves. Press **F3** to see the router and its
latency; **Reconnect** on the pause menu joins again over a fresh connection, which picks again
([TROUBLESHOOTING.md](TROUBLESHOOTING.md#see-the-connection)).

## What about other games?

The same approach is coming soon for other games: see [GAMES.md](GAMES.md).

## What do the words mean?

| Word | Meaning |
| --- | --- |
| identity | Who you are on an OpenZiti network: a file with a certificate and private key. |
| service | A name on the network that a host binds and players dial, such as `openziti-mc`. |
| bind / dial | Host a service / connect to one. Policies say which identities may do each. |
| share (zrok) | A service zrok creates for you. Your world is a private share. |
| share name | The name you pick for your world, such as `my-world`. Players type it as the **Share Name**. |
| share token | zrok's name for the share: `ozmc-` plus the share name, such as `ozmc-my-world`. |
| access (zrok) | The permission zrok gives a player's identity to dial a share. The mod makes it on first join and deletes it when the game exits. |
| environment (zrok) | A computer enabled for your zrok account, with its own identity, kept in `~/.zrok2`. |
