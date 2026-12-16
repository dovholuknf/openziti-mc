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

## Who is OpenZiti MC for?

It is for groups of friends who want to play together without renting a server or opening their router.
Every player needs the mod, and with zrok every player needs a zrok account, so it does not suit a public
community server that anyone should be able to join with a plain Minecraft client.

## Should I use zrok or OpenZiti?

Use zrok unless you already run an OpenZiti network. zrok needs a zrok account and your zrok enable token, pasted once in
the game. OpenZiti gives you full control of the network and its policies, and needs someone to run it. You pick on
**Open to LAN** (on 26.x, **Host on OpenZiti / zrok...**) and **Add Server**, per world and per server entry, so you
can use both.

## Can I play Minecraft with friends without port forwarding or a public IP?

No. The host's computer only makes outgoing connections to the network. Friends connect by name.

## Does everyone need the mod to join?

Yes. The host and every player need OpenZiti MC, on the same Minecraft version.

## Can I still join normal servers?

Yes. A server entry on **Network: Internet / LAN** works as before, whatever its address. Only entries you set to
OpenZiti or zrok go through the mod. **Direct Connection** and servers added before 0.5.0 have no saved network, so the
mod judges the address: `ozmc-<name>` is zrok, a single word with no dot or port is refused until you edit the server
and pick a Network, and anything else is a normal server ([INSTALL.md](INSTALL.md#step-4-join)).

## Does a friend need a zrok account to join my zrok world?

Yes. Each player's mod uses their own zrok account to get access. **Only These Emails** lets in only the emails you
list; **Anyone Can Join** lets in any zrok account that knows the share name.

## I took a friend off my zrok list. Why can they still join?

zrok checks the list when a friend's game asks for access, not on every connection. A friend who already joined keeps
that access until their game exits (the mod deletes it then) or the share is deleted. To cut them off right away, stop
hosting, delete the share, and host again with the same name: the mod makes it again and only your list gets in. The
steps are in [ZROK2.md](ZROK2.md#who-can-join-and-taking-someone-off).

## Who can reach my world, and can strangers find it?

Only identities allowed to join can reach it, and only through the share token or service name:

- **zrok, Only These Emails** (the default): you and the zrok accounts whose emails you list.
- **zrok, Anyone Can Join**: any zrok account that knows the share name.
- **OpenZiti**: identities your Dial policy allows.

Minecraft still checks each player's Microsoft account as usual, also on a single player world opened to friends, so
offline or cracked accounts cannot join. A whitelist on your server still applies.

## Is Minecraft traffic over OpenZiti encrypted?

Yes, end to end, on both networks. On OpenZiti the service requires encryption by default (`ziti edge create
service` sets `encryptionRequired: true`). On zrok, zrok creates the service for a private share with encryption
required.

## Where is my zrok enable token kept? Is it secret?

It is secret: anyone with it can use your zrok account. You paste it into the game once. The mod uses it to enable a
`zrok2` environment, which it saves in `~/.zrok2/environment.json`, and keeps no other copy. A dedicated server takes
it in `config/openziti.json` and removes it from there once the environment exists. Don't share
`environment.json`.

## Can I run a dedicated server with OpenZiti MC?

Any Fabric server with the mod can host, on either network; see [HOSTING.md](HOSTING.md#a-dedicated-server) and
[ZROK2.md](ZROK2.md#a-dedicated-server), or the step-by-step slides for
[zrok](https://dovholuknf.github.io/openziti-mc/slides/zrok/) and
[OpenZiti](https://dovholuknf.github.io/openziti-mc/slides/openziti/). You don't need one: **Open to LAN** in a
normal game hosts too.

## Why does zrok say I hit a limit?

zrok (myzrok.io, the hosted service) limits what a free account can do. The numbers below are from
https://zrok.io/pricing/ and the zrok documentation; zrok can change them, and a self-hosted zrok sets its own.

| Limit | Free plan | When you hit it, the mod says |
| ----- | --------- | ----------------------------- |
| Environments (one per computer you set up) | 25 | "your account is at its environment limit": delete an old environment in the zrok web console |
| Shares (the mod makes one, named by `zrok2ShareName`, and reuses it for every world) | 50 | "your account is at its share limit": delete shares you no longer use (`zrok2 delete share`) |
| Private accesses (a friend joining a share) | 50 | "this share already has the most private accesses it allows": each account removes its own old accesses (`zrok2 delete access`), so the host cannot do it for friends |
| Data per rolling 24 hours | 5 GB | "over its data limit for the last 24 hours": zrok switches your shares off until usage drops; wait |
| Request rate | not published for private shares | "zrok is rate limiting requests": try again after the time shown |

A friend joining someone else's share cannot be told apart from a wrong name: zrok answers 404 for both, and for a host-side limit, and the mod can only say "not found, or the host is over a limit". The specific messages appear for limits on your own account and your own shares.

How the mod knows: zrok does not send a readable error for most limits. It answers HTTP 401 (environment, share
or data limit) or 404 (access limit or data limit) with an empty body, and 503 with a Retry-After header for rate
limiting. The mod asks zrok a second question to tell a limit from a wrong enable token or a missing share, then
shows the message above. The mod makes one share (the name in `zrok2ShareName`) and one access per share you join. If you change the name, the old share stays in your account until you delete it.

## What does the mod clean up after a crash?

A crash or a killed game can leave accesses, and rarely a share, in your zrok account. On the next start the mod
lists what zrok has for your environment (`GET /overview`) and removes what an earlier run of this game made:

- Accesses listed in `zrok2-ledger.json`.
- Accesses a crash left unlisted, such as a crash right between zrok making the access and the mod writing it down.
  Every access carries the bind address `openziti-mc:<run id>`, and the ledger remembers this folder's earlier run ids.
- A share the mod started to create and never saved: the mod does not delete shares on its own (zrok cannot confirm it is the same share at the moment of deleting). It shows a short notice, and `logs/latest.log` has the exact command, `zrok2 delete share <name> --envzid <environment id>`. Run it against the zrok account and controller the mod used (the notice names the controller), or delete the share in that account's web console.

It does not touch accesses or shares made by another game folder, the `zrok2` program or the web console, and it
keeps the reserved share named in your config. When it removes anything, it shows a short notice ("zrok: removed 2 leftover items from an earlier game that did not exit cleanly.")

More in [ZROK2.md](ZROK2.md).

## Does Simple Voice Chat work over OpenZiti or zrok?

Yes, with nothing to set up. When
[Simple Voice Chat](https://modrinth.com/plugin/simple-voice-chat) is installed, its voice rides the same OpenZiti
service or zrok share as the game, so anyone who can join can talk, and no second service, share or grant is
needed. Host and players need both mods (Simple Voice Chat 2.4.0 API or newer, which every current release has).
Voice of a player who joined over OpenZiti or zrok never falls back to plain UDP: if the tunnel cannot be used,
voice is off, and no other Simple Voice Chat plugin can change that. Tested with Simple Voice Chat 2.6.28; should a
later version move the classes the mod holds to the tunnel, voice over OpenZiti or zrok is off and the log says so.
Against a host on an older openziti-mc, the game works and voice does not connect. One hosting
instance per service: voice does not work with several hosts bound to the same OpenZiti service. Players who join
by plain IP keep using UDP as before. Details in [DESIGN.md](DESIGN.md#simple-voice-chat).

## What's next

Planned v0.4.0+ work tracked in [TODO.md](TODO.md). Highlights: service
Dial/Bind permissions in the UI, a log-level dropdown, force-refresh of the
service catalog on dial, and a Loom bump to enable the seven 1.21.5+ targets
currently scaffolded but commented out in `settings.gradle`.

## License

Apache-2.0. See [LICENSE](LICENSE).


## Does OpenZiti MC work with NeoForge, Forge, or Bedrock?

No. The mod supports Fabric on Java Edition only.

## Which OpenZiti router does my game use?

The one with the lowest latency among those that answer within a short window (about a second when joining, three
when hosting). The mod measures each edge router it may use and logs its pick. If you run an
OpenZiti edge router at home, games on your home network use it by themselves. Press **F3** to see the router and its
latency; **Reconnect** on the pause menu joins again over a fresh connection, which picks again
([TROUBLESHOOTING.md](TROUBLESHOOTING.md#see-the-connection)).

## Can I use it for games other than Minecraft?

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
