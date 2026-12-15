# Video plan: OpenZiti MC 0.5.0

One overview (2-3 min) and six short videos (30-90 s), one feature each. Every shot is something 0.5.0 really does;
the steps match the pages [USAGE.md](USAGE.md) links to. Keep it real: two real players on two real home networks, no
port forwarding, free zrok accounts.

The overview is filmed on Minecraft **26.4**, the newest version, where a world is hosted from the pause menu. The
short videos are filmed on **1.21.11**, where hosting starts from **Open to LAN** and F3 names the router.

## Shared setup (do once, reuse for every video)

**People and accounts**

- **Host** (player A) and **Friend** (player B). Two Microsoft accounts that own Minecraft Java Edition. No offline
  accounts: Minecraft still checks them, and that is one of the claims.
- Two free zrok accounts, one each, made at [myzrok.io](https://myzrok.io/). Note both account emails. B's is made
  before recording. A's is made on camera in video 1, so record video 1 first, with an email that has no zrok account
  yet.
- For video 3 (who can join) only: a third zrok account (player C, "Stranger"), or reuse B before B's email is on the
  list.

**Machines and networks**

- Two computers on two different internet connections. Best: A on home Wi-Fi, B on a phone hotspot. Say which on
  screen; it proves there is no shared LAN.
- Neither router has a port forward. Before recording, screenshot A's router port-forwarding page showing none. Keep
  it for the overview.
- Two Fabric profiles on each machine, the same versions on A and B:
  - **26.4** for the overview: Fabric Loader, Fabric API, Cloth Config for 26.4 (26.4.173 or newer; a 26.3 build
    crashes on 26.4), Mod Menu for 26.4 (a beta, optional), and `openziti-mc-0.5.0.mc26.4.jar`. Java 25, which the
    Minecraft Launcher brings.
  - **1.21.11** for the short videos: Fabric Loader, Fabric API, Cloth Config, Mod Menu, and
    `openziti-mc-0.5.0.mc1.20.5-1.21.11.jar`.
  - For video 4 only: Simple Voice Chat **2.6.28** (the version the mod is tested with), Modrinth version
    `fabric-1.21.11-2.6.28`, in the 1.21.11 profile on both machines, with a headset or microphone each. (26.4 has
    `fabric-2.6.28+26.4`, should the voice video move to 26.4.)
- No zrok environment on either machine, so the first-run token box shows on camera. A fresh `.minecraft` profile is
  not enough: the mod uses `~/.zrok2`, shared by every profile. Back it up and move it away (or set `zrok2Root` to an
  empty folder) before each video that shows the token box, and restore it afterwards.

**Recording**

- 1920x1080, 60 fps, GUI scale 3 so the mod's screens are readable on a phone. Record each machine separately (OBS)
  and cut between them; a split screen for the join moment.
- Blur or crop every zrok account token and every email except the two you show on purpose. Never show
  `~/.zrok2/environment.json`. In video 1, also blur the password and any verification link on myzrok.io.
- Pick the share name now and use it everywhere: `my-world`. Check it is free by hosting once off camera, then delete
  nothing: the share is reused.
- On-screen text: bottom third, white on a dark band, at most 8 words, on screen at least 2 s.

**Claims you may say** (all true for 0.5.0; do not add others)

- No port forwarding, no public IP, no server rental.
- Free zrok account; paste the token once, in the game. No extra program to install.
- While the world is hosted over zrok or OpenZiti, Minecraft's normal port is closed.
- Friends join by a name, not an IP address.
- Closed by default: only the zrok accounts you list can join. Or open it to anyone with the name.
- Traffic is encrypted end to end (zrok private shares and OpenZiti services require encryption).
- Minecraft still checks every player's Microsoft account.
- Simple Voice Chat goes over the same share as the game: no extra port.
- On 1.20 to 1.21.11, the game picks the lowest-latency router; F3 shows which and how fast. (Not on 26.x: say
  nothing about routers in the overview.)
- Works on Minecraft 1.20 to 1.21.11 and 26.1 to 26.4, Fabric.

**Do not say**: "zero lag", "faster than direct", "works on Bedrock/Forge/NeoForge", or a player limit.

---

## Video 0: Overview (2-3 min, Minecraft 26.4)

**Goal**: a viewer who has never heard of OpenZiti understands what the mod does and plays with a friend tonight.

**Setup**: both machines on the 26.4 profile. Move `~/.zrok2` away on both so the token boxes show.

| # | Shot | On-screen text | Say |
| --- | --- | --- | --- |
| 1 | A and B on a voice call, each at their own desk (webcam inset), 5 s | "Two friends. Two houses." | "My friend and I want to play on my world. No server, no port forwarding." |
| 2 | A's router page: port forwarding list empty | "No port forwards" | "My router has no port forwards, and it stays that way." |
| 3 | B's laptop: Wi-Fi menu shows the phone hotspot | "Friend: phone hotspot" | "My friend is on a phone hotspot, a different network." |
| 4 | Mod Menu list shows OpenZiti MC 0.5.0, Fabric API, Cloth Config | "Fabric + OpenZiti MC" | "Both of us installed Fabric and OpenZiti MC from Modrinth." |
| 5 | A: single player world, Esc; the pause menu's **Host on OpenZiti / zrok...** button, bottom left; click it | "Host on OpenZiti / zrok..." | "I open my world and click Host on OpenZiti / zrok." |
| 6 | **Host World over OpenZiti / zrok** screen; click **Network** to show **OpenZiti**, back to **zrok** | "Network: zrok" | "I pick zrok." |
| 7 | A types share name `my-world`, leaves **Who Can Join** on **Only These Emails**, types B's email | "Only these emails" | "I name the world and list my friend's zrok email. Nobody else gets in." |
| 8 | A pastes the zrok token (blurred) in the **zrok Enable Token** box; the **Get a zrok account** button below it | "Token: once, from myzrok.io" | "First time only: my free zrok account token. No account yet? That button makes one." |
| 9 | A clicks **Start zrok World**; chat line "zrok: hosting share 'ozmc-my-world'. Friends add a server with Network: zrok and Share Name: my-world. Closed share. ..." | | "That's it. The chat tells me what my friend types." |
| 10 | A: Esc; under the title, "Hosting over zrok: share ozmc-my-world" | "Hosting over zrok" | "The pause menu says how my world is hosted." |
| 11 | B: Multiplayer, Add Server, Network: zrok, Share Name `my-world`, pastes own token (blurred), Done | "Friend: Add Server" | "My friend adds a server, picks zrok, types my-world." |
| 12 | B: server list shows "Join once to see this world's status." | | "zrok servers are pinged after you join once." |
| 13 | B joins; loading; B appears next to A in the world (split screen) | "Joined. No port forwards." | "And we're in." |
| 14 | B presses F3; zoom on the `[Ziti] zrok share ozmc-my-world` line | "Over zrok" | "F3 shows the game goes over zrok." |
| 15 | A on a terminal: `Get-NetTCPConnection -State Listen -OwningProcess (Get-Process javaw).Id` (or `lsof -iTCP -sTCP:LISTEN -a -c java`), no Minecraft TCP listener; then the log line "Binding Minecraft server to zrok service 'ozmc-my-world' (no TCP listener)" | "No port" | "Minecraft's normal port is never opened while I host." |
| 16 | A: **Host on OpenZiti / zrok...** again: **Hosting This World**, **Stop Hosting** | "Stop any time" | "To stop, Stop Hosting, or leave the world." |
| 17 | Montage: the host screen on **Network: OpenZiti** with **Choose Identity File...**; a dedicated server log line; the 1.21.11 **Open to LAN** screen with its **Network** button | "Or your own OpenZiti network" | "Run your own OpenZiti network? Pick OpenZiti instead. Dedicated servers and Minecraft 1.20 to 1.21.11 work too." |
| 18 | End card: Modrinth page, website URL | "modrinth.com/mod/openziti-mc" | "OpenZiti MC, free on Modrinth. Links below." |

Shot 15: check the listener on A itself. A probe from outside proves nothing (A's router has no port forward, so it
fails either way), and the mod's host screen picks a random port, not 25565. For contrast, record the same command
on a world opened with vanilla's **Open to LAN** first: it shows `java` listening on the port chat names.

Shot 16: **Stop Hosting** is on 26.2 and later. On 26.1 to 26.1.2 the world stays open until you leave it.

---

## Video 1: Host over zrok, from no account (75-90 s, Minecraft 1.21.11)

**Goal**: go from no zrok account to a hosted world.

**Setup**: A only, on the 1.21.11 profile, with an email that has no zrok account yet. `~/.zrok2` moved away so the
token box shows. A world already created.

| # | Shot | On-screen text | Say |
| --- | --- | --- | --- |
| 1 | In the world, Esc, **Open to LAN** | "Host: Open to LAN" | "To host, open your world to LAN." |
| 2 | Click **Network** to zrok; the title changes to **Open to Friends over zrok** | "Network: zrok" | "Switch the network to zrok." |
| 3 | Type `my-world` in **Share Name**; type `MY WORLD` first to show the red text and tooltip, then fix | "lowercase, digits, dashes" | "Name your world. Lowercase, digits and dashes." |
| 4 | **Who Can Join** stays **Only These Emails**; type B's email in **Friends' Emails** | "Closed by default" | "Only the emails you list can join." |
| 5 | **zrok Enable Token** box empty; hover **Start zrok World**: "Enter your zrok enable token" | "Needs a zrok account" | "The first time, it needs your zrok account token. I don't have an account yet." |
| 6 | Click **Get a zrok account**; Minecraft asks before opening the link; confirm; the browser opens myzrok.io | "Get a zrok account" | "This button opens zrok's sign-up page." |
| 7 | myzrok.io: sign up with A's email, through to the signed-in console (blur password and links). Film what the site shows on the day | "Free account" | "Sign up. It's free." |
| 8 | The account page: **Account Token**; copy it (blurred) | "Copy your account token" | "Copy the account token. Treat it like a password." |
| 9 | Back in the game, paste it in **zrok Enable Token** (blurred) | "Paste it once" | "Paste it. It's kept in your zrok environment, not in the mod's config." |
| 10 | **Start zrok World**; chat line in full | "Tell friends: my-world" | "The chat line is what your friend needs." |
| 11 | Quit to title, reopen the world, Open to LAN: screen opens on zrok with `my-world` filled in, no token box | "Same name next time" | "Next time it remembers. The share is kept, so friends add it once." |

Closing card: "On 26.x: pause menu, **Host on OpenZiti / zrok...**".

---

## Video 2: Join a friend's zrok world (45-60 s, Minecraft 1.21.11)

**Goal**: join with only a share name.

**Setup**: A hosting `my-world` with B's email on the list. B with a fresh `~/.zrok2`.

| # | Shot | On-screen text | Say |
| --- | --- | --- | --- |
| 1 | B: **Multiplayer**, **Add Server** | | "Your friend sent you a name: my-world." |
| 2 | **Network** to zrok; Server Name "A's world"; Share Name `my-world` | "Network: zrok" | "Pick zrok and type the name." |
| 3 | Paste own token (blurred); **Done**; toast **zrok is ready** | "Your own free zrok account" | "You need your own free zrok account. Paste the token once." |
| 4 | Server list entry: red icon, "Join once to see this world's status." Hover the icon for the same words | "Not pinged yet" | "zrok servers aren't pinged until you join, so opening the list doesn't touch your account." |
| 5 | Join; in the world | "Joined" | "Join, and you're in." |
| 6 | Back to the list after leaving: now MOTD, players, ping bars | "Pings after first join" | "After that it shows up like any server." |

---

## Video 3: Who can join (60-90 s, Minecraft 1.21.11)

**Goal**: show that a closed share keeps strangers out, and how to let a friend in.

**Setup**: A hosts `my-world` with **Only These Emails** and B's email not on the list. B has the entry saved.

| # | Shot | On-screen text | Say |
| --- | --- | --- | --- |
| 1 | B joins; error screen with the zrok refusal | "Not on the list: refused" | "My friend isn't on my list yet, so zrok refuses them." |
| 2 | A: quit to title, reopen, **Open to LAN**, add B's email, **Start zrok World** | "Add their zrok email" | "I add their zrok account email and host again. The mod updates the list." |
| 3 | B waits (on-screen timer 30 s), joins, gets in | "Wait 30 s, join again" | "They try again after half a minute, and they're in." |
| 4 | A: Open to LAN later, switch **Who Can Join** to **Anyone Can Join**, start; **Change who can join?** dialog | "Open to anyone with the name" | "Or open it to any zrok account that knows the name. zrok can't switch an existing share, so the mod asks before it remakes it." |
| 5 | Text card | "Removing an email doesn't kick. Delete the share to cut off." | "Taking someone off stops new access. To cut them off now, delete the share and host again. Steps in the guide." |

Shot 1: record what the screen really says on the day and put it in the on-screen text; do not script it.

---

## Video 4: Voice chat over zrok (45-60 s, Minecraft 1.21.11)

**Goal**: two players talk with Simple Voice Chat over the same zrok share, with no extra port.

**Setup**: Simple Voice Chat 2.6.28 on both machines. A hosts `my-world` over zrok with B on the list; B has the
entry saved. Microphones set up in Simple Voice Chat's own settings before recording.

| # | Shot | On-screen text | Say |
| --- | --- | --- | --- |
| 1 | Mod Menu on both: OpenZiti MC and Simple Voice Chat | "+ Simple Voice Chat" | "Add Simple Voice Chat on the host and every player. Nothing else to set up." |
| 2 | A hosts as in video 1 (chat line only) | "Hosting over zrok" | "I host over zrok as usual." |
| 3 | B joins; split screen; both talk, Simple Voice Chat's speaking icon shows over each player | "Talking over zrok" | "And we can talk." |
| 4 | B's `logs/openziti-mc.log`: "Voice chat goes over zrok service 'ozmc-my-world'" and "Voice chat tunnel up over zrok service 'ozmc-my-world'" | "Same share as the game" | "Voice goes through the same zrok share as the game." |
| 5 | A's log: "Voice tunnel 127.77.x.y:port opened"; the router page with no port forwards | "No extra port" | "No extra port, no second share, no extra grant. Who can play is who can talk." |

The client's lines name the share token (`ozmc-my-world`), the address Add Server saves. The host's line names
the tunnel's local address (`127.77.x.y:port`), not the player.

---

## Video 5: F3 and Reconnect (30-45 s, Minecraft 1.21.11)

**Goal**: show the router and latency, and how to get a better one.

**Setup**: B joined A's zrok world (from video 2). On 1.21.11: the 26.x jars do not name routers in F3.

| # | Shot | On-screen text | Say |
| --- | --- | --- | --- |
| 1 | B presses F3; zoom on `[Ziti] zrok share ozmc-my-world`, entry router, latency, address | "Your router + latency" | "F3 shows which router you entered through and how fast it is." |
| 2 | A presses F3; zoom on `[Ziti] Hosting zrok share ozmc-my-world` and the terminator lines | "Host: routers you're reachable on" | "The host sees the routers the world is reachable on." |
| 3 | B: Esc, **Reconnect** button top left; hover tooltip | "Reconnect" | "Laggy? Reconnect picks the router again." |
| 4 | B back in, F3 again | | "The game picks the lowest-latency router it can reach." |

Do not promise a lower number after Reconnect; show whatever happens.

---

## Video 6: Dedicated server over zrok (60-90 s, Minecraft 1.21.11)

**Goal**: an always-on server with no open port.

**Setup**: a Fabric server (1.21.11) on a small box or a spare PC behind NAT, no port forwards. A separate zrok
account or A's. B's email for the list.

| # | Shot | On-screen text | Say |
| --- | --- | --- | --- |
| 1 | `mods` folder: openziti-mc, fabric-api, cloth-config | "Server mods" | "Put the mod, Fabric API and Cloth Config in the server's mods folder." |
| 2 | Start once, stop; open `config/openziti.json` | | "Start it once so the mod writes its config." |
| 3 | Set `serverEnabled`, `zrok2Mode`, token (blurred), `zrok2ShareName: "my-server"`, `zrok2AccessGrants` | "Five settings" | "Turn the server on, pick zrok, paste the token, name the share, list your friends." |
| 4 | Start; log lines `Binding Minecraft server to zrok service 'ozmc-my-server' (no TCP listener)` and `zrok: hosting share ...` | "No port 25565" | "The server binds to zrok instead of its normal port." |
| 5 | Reopen the config: `zrok2AccountToken` now empty | "Token moved out of the config" | "The token moves into the zrok environment." |
| 6 | B: Add Server, zrok, `my-server`, join | "Join by name" | "Friends join by name, same as before." |

---

## After recording

- Check every frame for an unblurred token, email, password, or public IP.
- Upload the overview to the Modrinth page (description embed or gallery link) and the website; the short ones as
  YouTube Shorts / clips.
- If a screen differs from this plan on the day, film what the release really shows and update the on-screen text.
