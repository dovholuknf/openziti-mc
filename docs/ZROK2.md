# Play over zrok

zrok is the easy way to host and join worlds with OpenZiti MC. [zrok](https://zrok.io) runs the private network for
you, so you don't run a controller, create services, or write policies. You don't need the `zrok2` program either:
the mod talks to zrok's API itself. (`zrok2` is the current version of zrok; its API, its command line program, and
the mod's settings file use that name.)

Your world gets a fixed share name, such as `my-world`. Friends add it once as a server. By default only you and the
friends you list can join.

**You need:**

- The mod installed: [INSTALL.md](INSTALL.md).
- A zrok account, for you and for every friend who joins. Sign up at [myzrok.io](https://myzrok.io/).
- Your zrok enable token (see [Set up](#set-up)).

[![Video: joining a world over zrok](img/videos/video-zrok.jpg)](https://youtu.be/L9mlgkCLNAo)

Join a friend's Minecraft world over zrok, no open ports (OpenZiti MC)

## Set up

Each computer needs this once, for hosts and for players who join. The game asks for it the first time you pick
**Network: zrok** on the screen you host from or on **Add Server**: a **zrok Enable Token** box shows up under the
share name. You host from **Open to LAN** on Minecraft 1.20 to 1.21.11, and from the pause menu's **Host on OpenZiti /
zrok...** button on 26.x. On zrok.io, a **Get a zrok account** button under the box opens
[myzrok.io](https://myzrok.io/) in your browser, after Minecraft asks.

1. Find your enable token. Sign in to the zrok web console at [myzrok.io](https://myzrok.io/); the token is under
   **Account Token** on your account page, and also in the `zrok2 enable <token>` command the console shows when you
   start. Treat it like a password.
2. Paste it into the **zrok Enable Token** box.
3. On **Add Server**, the mod sets up zrok when you click **Done** and says **zrok is ready**, or **zrok setup
   failed** with the reason, such as a wrong token. On the host screen, it sets up zrok when you start the world.

The mod enables a `zrok2` environment for this computer and saves it in `~/.zrok2`, the same place the `zrok2`
program uses. It does not save the token anywhere else; the environment keeps its own copy. If you already ran
`zrok2 enable` on this computer, the box never shows up: the mod uses that environment.

To check it later, open the mod's settings (**Mods**, **OpenZiti MC**, settings button). A green **zrok2:
environment** line followed by an ID means the computer is set up, and **zrok context: Active** means it is signed
in. A red **zrok2:** line shows what went wrong.

## Host a world

1. Open your world in **Singleplayer**. Press **Esc**, then click **Open to LAN**. On Minecraft 26.x, click
   **Host on OpenZiti / zrok...** instead: the steps below are the same on that screen.
2. Click **Network** until it shows **zrok**.
3. **Share Name**: a name such as `my-world`, with lowercase letters, digits, and dashes, up to 27 characters. zrok
   calls the share `ozmc-my-world`; the mod adds the `ozmc-` in front. Leave it blank and the mod makes a name up the
   first time you host and keeps it.
4. **Who Can Join**:
   - **Only These Emails**: you, plus the zrok accounts whose emails you type in the box below, separated by commas
     (`alex@example.com, sam@example.com`).
   - **Anyone Can Join**: any zrok account whose player knows the share name.
5. Click **Start zrok World**.

Chat shows:

```
zrok: hosting share 'my-world'. Friends add a server with Network: zrok and Share Name: my-world
```

The screen remembers your choices, so next time it opens on zrok with the same name and list. You do not change any
setting or restart Minecraft to host.

Then tell your friends:

- the share name, such as `my-world`;
- that they need the mod, a zrok account, and their enable token the first time;
- to send you the email address of their zrok account, so you can add it to the list (not needed with **Anyone Can
  Join**).

The share name stays the same every time you host, so friends add your server once.

Minecraft still checks each player's Microsoft account when they join your world, so a player needs a real,
signed-in account. Offline or cracked accounts cannot join.

## Join a world

1. Send the host the email address of your zrok account, unless they say anyone can join.
2. Click **Multiplayer**, **Add Server**, and click **Network** until it shows **zrok**.
3. Type any **Server Name**, and the host's share name, such as `my-world`, in **Share Name**. The full token,
   `ozmc-my-world`, works too. The first time, paste your enable token too ([Set up](#set-up)).
4. Click **Done** and join.

The first join to a share after each start of Minecraft takes a few seconds longer: the mod asks zrok for access to
the share and reloads its connection so the new permission takes effect. If the host has not let your account in,
zrok refuses the access and the join fails. If the host is not running the world, Minecraft says **Nobody is hosting
this server right now.**

## Who can join, and taking someone off

**The list.** Each time you host, the mod updates the share's list to match the emails on the host screen. It adds
new emails and removes the ones you deleted. It only removes emails it added itself, and it remembers those per
Minecraft folder. So the list on the screen is not always everyone allowed: an email granted with the `zrok2` CLI,
in the zrok web console, or from another Minecraft folder or instance stays allowed when the screen's list is empty.
Remove it where you added it, or delete the share (below).

**Taking someone off does not kick them.** This is how zrok works: a friend who has already joined holds an access to
your share, and removing their email does not end it. The access ends when their game exits (the mod deletes it), or
when the share is deleted. Until then they can join again. To cut someone off right away:

1. Remove their email from the list.
2. Stop hosting (**Save and Quit to Title**).
3. Delete the share: `zrok2 delete share ozmc-my-world`, or delete it in the zrok web console.
4. Host again with the same share name. The mod makes the share again, and only the emails in the list get in.

Everyone else's mod makes a new access when they join again, which can take up to a minute.

**Switching Who Can Join.** zrok cannot switch an existing share between open and closed. When you change **Who Can
Join** for a share you have hosted before, the game asks first. Say yes and the mod deletes the share and makes it
again with the same name when the world starts. That removes every friend's current access; their mod makes a new
one when they join again, which can take up to a minute. Say no and you go back to the screen.

**Share name.** A new name is a new share, so friends need the new name. The old share stays in your zrok account
until you delete it.

**Remove a share.** The mod never deletes a share except to switch it between open and closed. To remove one, run
`zrok2 delete share ozmc-<name>` or use the zrok web console. Every share the mod makes has the target `openziti-mc`,
which `zrok2 list shares` and the web console show.

**Bring your own share.** A share you made with `zrok2 create share --backend-mode tcpTunnel --share-token
ozmc-<name>` works too, if you made it from the same `zrok2` environment the mod uses. Type `<name>` as the share
name. The token must start with `ozmc-`, and the share must be a private `tcpTunnel` share.

## Voice chat

Simple Voice Chat works through the share with no extra setup: voice travels over the same share as the game, so
the access and grants above cover it too. Host and players need Simple Voice Chat and this mod. See
[DESIGN.md](DESIGN.md#simple-voice-chat).

## A dedicated server

New to Fabric servers? [SERVER-GUIDE.md](SERVER-GUIDE.md) goes step by step, from installing the server to players
joining. The [zrok server slides](https://dovholuknf.github.io/openziti-mc/slides/zrok/) show the same steps.

A dedicated Fabric server has no **Open to LAN** screen, so it reads its choices from its own
`config/openziti.json`:

```json
{
  "serverEnabled": true,
  "serverNetwork": "zrok",
  "zrok2AccountToken": "paste-your-account-token-here",
  "zrok2ShareName": "my-world",
  "zrok2ShareOpen": false,
  "zrok2AccessGrants": ["friend1@example.com", "friend2@example.com"]
}
```

Start the server once to make the file, then stop it, set these keys, and leave the others as the mod wrote them.
The environment goes in `~/.zrok2` of the user that runs the server, and the account token is removed from the file
once it is enabled. The server log shows `zrok: hosting share 'my-world'` once players can join.

There is no screen to ask before an open/closed change, so a mismatch stops hosting with an error that says so. Set
`"zrok2RemakeShare": true` to let the mod delete and remake the share; it sets it back to `false` afterwards.

Leave `online-mode=true` in `server.properties` for real players.

## Settings

All of these are in `config/openziti.json` in your Minecraft folder (or the server folder). A game client sets them
from the host screen (**Open to LAN**, or **Host on OpenZiti / zrok...** on 26.x); a dedicated server reads them as
written. The mod's settings screen has them too, for a dedicated server.

| Setting | Default | Meaning |
| --- | --- | --- |
| `serverNetwork` | blank | Dedicated server: `zrok` hosts on zrok; `openziti` hosts on OpenZiti. Blank follows the legacy `zrok2Mode` key (`true`: zrok). The mod writes `zrok2Mode` as `false` and never changes it; it is only read. |
| `zrok2Root` | blank (`~/.zrok2`) | `zrok2` environment folder. |
| `zrok2AccountToken` | blank | Used only to enable an environment, then removed. |
| `zrok2ApiEndpoint` | blank (like the `zrok2` program) | `zrok2` API used when the mod enables an environment. |
| `zrok2ShareName` | blank (random) | Share name; zrok's token is `ozmc-<name>`. Reused each time you host. |
| `zrok2ShareOpen` | `false` | `true` lets any zrok account that knows the name join. |
| `zrok2AccessGrants` | empty | zrok account emails allowed to join a closed share. |
| `zrok2RemakeShare` | `false` | Lets the next host remake the share to switch open/closed. |
| `lanNetwork` | `internet` | The network **Open to LAN** opens on: `internet`, `openziti`, or `zrok`. On 26.x, the network the host screen opens with (zrok unless it was `openziti`). |

With `zrok2ApiEndpoint` blank, the mod picks the API the way the `zrok2` program does: `ZROK2_API_ENDPOINT`, then
the endpoint set with `zrok2 config set apiEndpoint`, then `https://api-v2.zrok.io`. An environment that is already
enabled always uses the API it was enabled against. The endpoint must use https, because every call includes your
account token.

## How it works

The mod uses the OpenZiti Java SDK for all game traffic, exactly as with OpenZiti. zrok only replaces the setup: the
mod calls the `zrok2` API to get an OpenZiti identity and the permissions for it, then connects with the SDK. The
share token is the name of an OpenZiti service that zrok creates, with end-to-end encryption required.

| When | `zrok2` API calls | OpenZiti SDK |
| --- | --- | --- |
| First use | `POST /enable` creates the environment and identity | loads the identity |
| Host | `GET /detail/share/<token>`; if there is no share, `POST /share` creates it | binds the share token |
| Host, share exists | `GET /shares` checks open or closed; `PATCH /share` updates a closed share's friends | |
| Host, Who Can Join changed | `DELETE /unshare`, then `POST /share` with the same token | reloads, then binds |
| Join | `POST /access` gives your identity permission to dial; refused if the share is closed to you | dials the share token |
| Quit | `DELETE /unaccess` removes the access | |

The mod also writes each access to `config/openziti/zrok2-ledger.json`, so after a crash the next start removes the
ones that crash left behind. It only touches what that file lists, so other games and the `zrok2` program can use
the same environment at the same time.
