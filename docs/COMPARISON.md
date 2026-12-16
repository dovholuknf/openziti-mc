# OpenZiti MC compared with port forwarding, Hamachi, playit.gg, e4mc, and Essential

You want friends to join your Minecraft world without you renting a server. There are several ways to do it, and each
trades something. This page lists what each one asks of you and of your friends, so you can pick. It describes how
these tools work in general; their prices, limits, and features change, so check each project's own page before you
commit. Nothing here is a benchmark: we did not measure latency or throughput across them.

## Which one should I use?

- **Your router allows it, you have a public IP, and you are fine opening a port:** port forwarding. It is free and
  direct, and friends use a plain Minecraft client.
- **Friends should join with a normal Minecraft client and no mod:** playit.gg or e4mc.
- **Everyone is happy to install something and you want a private world nobody else can find:** OpenZiti MC.
- **You want a virtual LAN for several games, not only Minecraft:** Hamachi or a similar VPN.

## How do they differ?

| | Port forwarding | Hamachi | playit.gg | e4mc | OpenZiti MC |
| --- | --- | --- | --- | --- | --- |
| Host opens a router port | Yes | No | No | No | No |
| Host needs a public IP | Yes | No | No | No | No |
| What friends install | Nothing | The Hamachi client | Nothing | Nothing | OpenZiti MC |
| Friends need an account | No | Yes | No | No | zrok: yes. OpenZiti: an identity file |
| Who can try to join | Anyone with your IP and port | Members of your Hamachi network | Anyone with the address | Anyone with the address | Only identities you allow |
| Games supported | Any | Any | Minecraft and others | Minecraft | Minecraft, plus [other games](GAMES.md) |

Essential is not in the table because we have not tested it. "Anyone with the address" means the address works as
a front door: Minecraft's own whitelist and online-mode checks are what keep strangers out. With OpenZiti MC the network turns a stranger away before Minecraft is involved, and
Minecraft's own login still applies on top.

## Port forwarding

You tell your router to send an incoming port to your computer. It is free, it adds no middleman, and it works with
every Minecraft version and every client. The costs: you need access to the router, a public IP address (many home
and mobile connections sit behind carrier-grade NAT and do not have one), and you leave a game port open to the
internet, where scanners find it.

## Hamachi

Hamachi makes a virtual LAN over the internet. Everyone installs its client and joins one Hamachi network, then plays
over LAN as if in the same room. It works with any game, and Minecraft needs no mod. The costs: every player runs a
system-level VPN client and holds an account, and the free tier has a cap on network size that you should check on
Hamachi's site. It is a general VPN, so it is not built around Minecraft.

## playit.gg

You run the playit agent next to your server or world, and playit gives you a public address that relays to it.
Friends join with a plain Minecraft client and no mod. The costs: you run an extra program, your world is reachable
at a public address, and your traffic passes through playit's relays. Free and paid tiers differ; check their site.

## e4mc

e4mc is a mod. When you click Open to LAN it gives your world a public domain name and relays traffic to you.
Friends need nothing installed. The costs: the address is public, and your traffic passes through the e4mc relay. The
mods work side by side: while OpenZiti MC hosts a world, it stops e4mc from also publishing that world
([COMPATIBILITY.md](COMPATIBILITY.md)).

## Essential

Essential is a mod with built-in invites for friends. We have not tested it against OpenZiti MC. Read its own
documentation for what it needs from you and your friends, and for how it handles your data.

## OpenZiti MC

OpenZiti MC is a Fabric mod. Your game makes only outgoing connections to an [OpenZiti](https://openziti.io) network,
through [zrok](https://zrok.io) or one you run. Friends find your world by a name, and the network lets in only
the identities you allow. No router setting, no public IP, and no open game port. The costs, stated plainly:

- Every player needs the mod, on the same Minecraft version.
- With zrok, every player needs a zrok account. With OpenZiti, someone runs the network and gives each player an
  identity file.
- It supports Fabric on the Minecraft versions listed in [INSTALL.md](INSTALL.md), not NeoForge, Forge, or Bedrock.
- It is newer and has fewer users than most tools above.

To start, read the [easy guide](QUICKSTART.md) or the [install guide](INSTALL.md). Common questions are in the
[FAQ](FAQ.md).
