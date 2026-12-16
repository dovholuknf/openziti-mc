# Run OpenZiti MC on a dedicated server

This guide sets up an always-on Minecraft server that players reach over zrok or OpenZiti, with no open port and no
port forwarding. It is written for someone who has never run a Fabric server. It covers OpenZiti MC 0.5.0.

If you only want to host a world from your own game now and then, you do not need a server: use **Open to LAN** (on
26.x, **Host on OpenZiti / zrok...**) as in [ZROK2.md](ZROK2.md#host-a-world) or [HOSTING.md](HOSTING.md).

[![Video: hosting a server over zrok](img/videos/video-server.jpg)](https://youtu.be/vYlTKOqJ4MA)

Host a Minecraft server over zrok, no open ports (OpenZiti MC)

## Example: a 26.4 server over zrok on Linux

You need Java 25 installed. Then change the three values at the top of the block, copy the whole block, and paste it
into a terminal. It sets up the server and starts it.

- `ZROK_TOKEN`: your zrok account token, from your account page at [myzrok.io](https://myzrok.io/).
- `SHARE_NAME`: the name players type to join, such as `myserver`.
- `PLAYER`: your Minecraft player name, so the server lets you in.

> **Versions as of December 2026.** The block pins Fabric, Fabric API, Cloth Config, and OpenZiti MC versions that
> were current then. **<span class="grad">Before you copy it, check each one for a newer release for your Minecraft
> version</span>**, and change the file names and URLs to match.

```sh
# 0. Change these three values, then paste this whole block into a terminal.
ZROK_TOKEN='<your zrok account token>'
SHARE_NAME='myserver'
PLAYER='<your Minecraft name>'

# 1. Make the server folder.
mkdir -p "$HOME/mc-server" && cd "$HOME/mc-server"

# 2. Download the Fabric server and accept the EULA.
#    The first run stops at the EULA.
JAR=fabric-server-mc.26.4-loader.0.20.1-launcher.1.1.2.jar
curl -L -o $JAR https://meta.fabricmc.net/v2/versions/loader/26.4/0.20.1/1.1.2/server/jar
java -Xmx2G -jar $JAR nogui
sed -i 's/eula=false/eula=true/' eula.txt

# 3. Download Fabric API, Cloth Config, and OpenZiti MC into mods/.
mkdir -p mods
curl -L -o mods/fabric-api-0.169.4+26.4.1.jar "https://cdn.modrinth.com/data/P7dR8mSH/versions/KQPTsS3l/fabric-api-0.169.4%2B26.4.1.jar"
curl -L -o mods/cloth-config-fabric-26.4.173.jar https://cdn.modrinth.com/data/9s6osm5g/versions/FFM7lJli/cloth-config-fabric-26.4.173.jar
curl -L -o mods/openziti-mc-0.5.0.mc26.4.jar https://github.com/dovholuknf/openziti-mc/releases/download/v0.5.0/openziti-mc-0.5.0.mc26.4.jar

# 4. Write the OpenZiti MC settings.
mkdir -p config
cat > config/openziti.json <<EOF
{
  "serverEnabled": true,
  "serverNetwork": "zrok",
  "zrok2AccountToken": "$ZROK_TOKEN",
  "zrok2ShareName": "$SHARE_NAME",
  "zrok2ShareOpen": true
}
EOF

# 5. Start the server and add your player to the whitelist.
#    Wait for: Ziti listener bound on service 'ozmc-<SHARE_NAME>'
#    Players: Multiplayer, Add Server, Network zrok,
#    then type your SHARE_NAME as the Share Name.
#    To stop: type stop, press Enter, then press Enter again.
(echo "whitelist add $PLAYER"; cat) | java -Xmx2G -jar $JAR nogui
```

For other Minecraft versions, take the jars from the table in step 1. The numbered steps below explain each part.

**Steps:**

1. [Pick your Minecraft version and Java](#1-pick-your-minecraft-version-and-java)
2. [Install the Fabric server](#2-install-the-fabric-server)
3. [Put the mods in `mods/`](#3-put-the-mods-in-mods)
4. [Start it once](#4-start-it-once)
5. [Edit `config/openziti.json`](#5-edit-configopenzitijson): [zrok](#over-zrok) or [OpenZiti](#over-openziti)
6. [Restart and check the log](#6-restart-and-check-the-log)
7. [How players join](#7-how-players-join)
8. [Common errors](#common-errors)

## 1. Pick your Minecraft version and Java

The server runs the same Minecraft version as the players. Each OpenZiti MC jar covers a band of versions, and each
band needs a Java version. The Minecraft Launcher brings Java for players, but a server needs Java installed on the
machine itself.

| Minecraft | OpenZiti MC jar | Java |
| --- | --- | --- |
| 1.20 to 1.20.4 | `openziti-mc-0.5.0.mc1.20-1.20.4.jar` | 17 or newer |
| 1.20.5 to 1.21.11 | `openziti-mc-0.5.0.mc1.20.5-1.21.11.jar` | 21 or newer |
| 26.1 to 26.1.2 | `openziti-mc-0.5.0.mc26.1-26.1.2.jar` | 25 or newer |
| 26.2 | `openziti-mc-0.5.0.mc26.2.jar` | 25 or newer |
| 26.3 | `openziti-mc-0.5.0.mc26.3.jar` | 25 or newer |
| 26.4 | `openziti-mc-0.5.0.mc26.4.jar` | 25 or newer |

Check with `java -version`. Any Java build works; [Adoptium Temurin](https://adoptium.net/) is a common choice.

## 2. Install the Fabric server

1. Make an empty folder for the server, for example `mc-server`.
2. Open [fabricmc.net/use/server](https://fabricmc.net/use/server/), pick your **Minecraft version**, leave **Loader
   version** and **Installer version** on the newest, and download the **Executable Server (.jar)**. Put it in the
   folder. Its name looks like `fabric-server-mc.1.21.11-loader.0.20.1-launcher.1.1.2.jar`. Take the newest
   loader: OpenZiti MC needs a recent one, and Fabric says so at start if yours is too old.
3. Run it once from that folder:

   ```sh
   java -Xmx2G -jar fabric-server-mc.1.21.11-loader.0.20.1-launcher.1.1.2.jar nogui
   ```

   It downloads Minecraft and the Fabric libraries, then stops and asks you to accept the EULA.
4. Open `eula.txt`, change `eula=false` to `eula=true`, and save. On Linux or macOS, `sed -i 's/eula=false/eula=true/' eula.txt` does the same; on Windows, open it
   in Notepad.

Put that `java` line in a `start.sh` (Linux, macOS) or `start.bat` (Windows) so you can start the server the same
way each time. `-Xmx2G` gives it 2 GB of memory; raise it for more players.

## 3. Put the mods in `mods/`

The first run made a `mods` folder. Put three jars in it, each built for your Minecraft version:

| Jar | Needed on the server | Where |
| --- | --- | --- |
| OpenZiti MC, from the table in step 1 | yes | [Modrinth](https://modrinth.com/mod/openziti-mc/versions), [GitHub Releases](https://github.com/dovholuknf/openziti-mc/releases) |
| Fabric API | yes | [Modrinth](https://modrinth.com/mod/fabric-api/versions) |
| Cloth Config (Fabric) | **yes, the server will not start without it** | [Modrinth](https://modrinth.com/mod/cloth-config/versions) |

**Cloth Config is required on the server too.** OpenZiti MC lists it as a dependency (not only for the client), and
the mod reads and writes `config/openziti.json` through it when the server starts. Without it, Fabric stops at start
with an error saying the mod requires `cloth-config`. On 26.x take the Cloth Config built for your exact minor (26.4
needs 26.4.173 or newer).

Mod Menu is not needed on a server: it only adds a button to the game's title screen.

A working 1.21.11 server's folder looks like this:

```
mc-server/
  fabric-server-mc.1.21.11-loader.0.20.1-launcher.1.1.2.jar
  eula.txt
  server.properties
  mods/
    cloth-config-21.11.169-fabric.jar
    fabric-api-0.141.7+1.21.11.jar
    openziti-mc-0.5.0.mc1.20.5-1.21.11.jar
```

## 4. Start it once

Start the server with your `java` line. It loads the mods, makes the world, and the mod writes its settings file,
`config/openziti.json`. The server is still a normal TCP server at this point: OpenZiti MC is off on a server until
you turn it on. Type `stop` in the server console once it says `Done`.

The file it wrote holds every setting with its default:

```json
{
  "identityPath": "config/openziti/identity.json",
  "serverEnabled": false,
  "serviceName": "openziti-mc",
  "serverNetwork": "",
  "zrok2Mode": false,
  "zrok2Root": "",
  "zrok2AccountToken": "",
  "zrok2ApiEndpoint": "",
  "zrok2ShareName": "",
  "zrok2ShareOpen": false,
  "zrok2AccessGrants": [],
  "zrok2RemakeShare": false,
  "networkDebug": false,
  "zrok2RemakeConfirmed": "",
  "lanNetwork": "internet"
}
```

Vanilla servers 26.3 and 26.4 write `white-list=true` in a new `server.properties`, so even you are refused with
`You are not white-listed on this server!` until you are on the list. Before the first join, run
`whitelist add <player>` in the server console, or set `white-list=false` in `server.properties` and restart.
Vanilla 1.20.1, 1.21.11, 26.1 and 26.2 write `white-list=false` and need neither.

## 5. Edit `config/openziti.json`

Edit the server stopped. Change only the keys below and leave the rest as the mod wrote them. Pick one network.

`serverEnabled: true` is what turns hosting on. Then the server listens only on zrok or OpenZiti, and Minecraft's
TCP port (`server-port`, 25565 by default) is never opened. Which network is picked by `serverNetwork` (`"zrok"` or
`"openziti"`); when it is blank, as the mod writes it, the server hosts on OpenZiti. The mod also writes the legacy `"zrok2Mode":
false` key into a new file and keeps it there. It is a read-only fallback, used only when `serverNetwork` is blank
(`true` hosts on zrok); the mod never changes its value, and `serverNetwork` wins when it is set.

### Over zrok

zrok runs the private network for you. You need a zrok account; sign up at [myzrok.io](https://myzrok.io/) and copy
your **Account Token** from your account page there. Treat it like a password. Every player needs their own zrok
account too. More about zrok in [ZROK2.md](ZROK2.md).

```json
{
  "serverEnabled": true,
  "serverNetwork": "zrok",
  "zrok2AccountToken": "paste-your-account-token-here",
  "zrok2ShareName": "my-server",
  "zrok2ShareOpen": false,
  "zrok2AccessGrants": ["alex@example.com", "sam@example.com"]
}
```

| Key | Default | Set it to |
| --- | --- | --- |
| `serverEnabled` | `false` | `true`, to host. |
| `serverNetwork` | blank | `"zrok"`, to host on zrok. |
| `zrok2AccountToken` | blank | Your zrok account token, the first time only. On the next start the mod sets up a zrok environment in `~/.zrok2` of the user running the server and empties this key; the environment keeps its own copy. If that user already ran `zrok2 enable`, leave it blank. |
| `zrok2ShareName` | blank | The name players type, such as `my-server`: lowercase letters, digits and dashes, up to 27 characters. zrok calls the share `ozmc-my-server`. Blank makes up a random name on first start and saves it here. The same name is reused every start, so players add the server once. |
| `zrok2ShareOpen` | `false` | `false`: only your zrok account and the emails in `zrok2AccessGrants` can join. `true`: any zrok account that knows the name can join. |
| `zrok2AccessGrants` | `[]` | The zrok account emails of your players, for a closed share. The share's list is updated to match on every start. Not used when `zrok2ShareOpen` is `true`. |
| `zrok2RemakeShare` | `false` | Leave `false`. Set `true` once only when you change `zrok2ShareOpen` on a share that already exists (see [Common errors](#common-errors)). The mod sets it back to `false` after remaking the share. |

Other zrok keys, rarely needed: `zrok2Root` (blank: `~/.zrok2`) moves the environment folder, and
`zrok2ApiEndpoint` (blank: like the `zrok2` program, which ends at `https://api-v2.zrok.io`) points at a
self-hosted zrok. Both are in [ZROK2.md](ZROK2.md#settings).

### Over OpenZiti

On your own OpenZiti network you need a service, and an identity for the server that is allowed to **Bind** it.
[SETUP.md](SETUP.md) creates both: the service `openziti-mc` and the identity `server-mc`. Copy the server identity
to `config/openziti/identity.json` in the server folder. A one-time `.jwt` works too: the mod enrolls it on first
start and saves the `.json` next to it.

```json
{
  "serverEnabled": true,
  "serverNetwork": "openziti",
  "serviceName": "openziti-mc",
  "identityPath": "config/openziti/identity.json"
}
```

| Key | Default | Set it to |
| --- | --- | --- |
| `serverEnabled` | `false` | `true`, to host. |
| `serverNetwork` | blank | Leave blank, or set `"openziti"`. |
| `serviceName` | `openziti-mc` | The OpenZiti service the server binds. Players type this name. |
| `identityPath` | `config/openziti/identity.json` | The server's identity file, relative to the server folder or a full path. A `.jwt` is enrolled on first start and this key then points at the saved `.json`. |

The identity file holds a private key. Keep it readable only by the user that runs the server. More in
[HOSTING.md](HOSTING.md#a-dedicated-server).

### Both networks

- Leave `online-mode=true` in `server.properties`. Minecraft still checks every player's Microsoft account on top of
  zrok or OpenZiti, so offline or cracked accounts cannot join.
- `server-port` no longer matters and you forward no port. A firewall can block every incoming connection: the
  server only makes outgoing ones.
- The whitelist, ops and bans work as usual.
- `"networkDebug": true` logs every OpenZiti router the server measured and the one it picked, to
  `logs/latest.log` and `logs/openziti-mc.log`. Turn it on when asking for help.

## 6. Restart and check the log

Start the server again. The mod binds to the network instead of the TCP port. Over zrok, the log shows:

```
Binding Minecraft server to zrok service 'ozmc-my-server' (no TCP listener)
Ziti listener bound on service 'ozmc-my-server'
```

Over OpenZiti:

```
Binding Minecraft server to OpenZiti service 'openziti-mc' (no TCP listener)
Ziti listener bound on service 'openziti-mc'
```

Once `Ziti listener bound` and `Done` show, players can join. The same lines are in `logs/openziti-mc.log`. If the mod
cannot bind, nothing listens and the server stops with the reason: it fails closed, never falling back to the TCP
port.

Over zrok, open `config/openziti.json` again: `zrok2AccountToken` is empty now, and `zrok2ShareName` holds the name
(the random one, if you left it blank).

## 7. How players join

Every player needs the same Minecraft version, Fabric Loader, and on their game: OpenZiti MC (the same jar band),
Fabric API, and Cloth Config. Mod Menu is recommended so they can open the mod's settings. [INSTALL.md](INSTALL.md)
walks through it.

**Over zrok**, tell each player the share name (`my-server`). Each player:

1. Sends you the email of their zrok account, so you add it to `zrok2AccessGrants` and restart the server. Not
   needed if `zrok2ShareOpen` is `true`.
2. Clicks **Multiplayer**, **Add Server**, then **Network** until it shows **zrok**.
3. Types any **Server Name** and the share name, `my-server`, in **Share Name**. The first time on their computer,
   they paste their own zrok enable token in the box that shows up.
4. Clicks **Done** and joins. The first join after each start of their game takes a few seconds longer.

**Over OpenZiti**, give each player their own identity file allowed to **Dial** the service, and the service name.
They click **Multiplayer**, **Add Server**, **Network: OpenZiti**, pick their identity file, type the service name in
**Service Name**, and join.

To take a player off, remove their email from `zrok2AccessGrants` and restart, or on OpenZiti delete their identity.
On zrok, a player who already joined keeps their access until their game exits; to cut them off at once, delete and
remake the share as in [ZROK2.md](ZROK2.md#who-can-join-and-taking-someone-off).

## Common errors

The server log names the problem. Search `logs/latest.log` for `Failed to bind Ziti listener` or `zrok2`.

**The server will not start, and Fabric says a mod requires `cloth-config` or `fabric-api`.**
Put both in `mods/` ([step 3](#3-put-the-mods-in-mods)), built for your Minecraft version.

**Fabric says OpenZiti MC is incompatible with this Minecraft version, or Java says `UnsupportedClassVersionError`.**
Take the jar whose band holds your Minecraft version, and run the server with the Java that band needs
([step 1](#1-pick-your-minecraft-version-and-java)).

**The server starts but listens on port 25565, and the log has no `Binding Minecraft server` line.**
`serverEnabled` is still `false`, or the edit did not save (check the file is valid JSON: a broken file is read as
all defaults). Stop the server, edit, start.

**It binds on the wrong network.**
A blank `serverNetwork` hosts on OpenZiti, or on zrok when the legacy `zrok2Mode` is `true`. A config upgraded from 0.4.x has `"serverNetwork": "openziti"`,
which wins over `zrok2Mode`; change it to `"zrok"` to host on zrok.

**`zrok is not set up on this computer. Enter your zrok enable token ...`**
No zrok environment exists for the user that runs the server, and `zrok2AccountToken` is blank. Paste the token
into `zrok2AccountToken` and start again. A server run as a service user has its own `~/.zrok2`.

**`zrok2 share 'ozmc-my-server' is closed but the setting says open. zrok2 cannot change this on an existing share ...`**
zrok cannot switch a share between open and closed. Either set `zrok2ShareOpen` back, or set
`"zrok2RemakeShare": true` and start again: the mod deletes the share and makes it again with the same name, and
every player's mod makes a new access when they next join.

**`zrok2 share 'ozmc-my-server' was made outside this game ...`**
The share exists but this server did not make it, so the mod will not remake it. Delete it with
`zrok2 delete share ozmc-my-server` (or in the zrok web console at [myzrok.io](https://myzrok.io/)) and start again.
In 0.5.0 this error stops the whole server with a crash report; 0.5.1 will keep the server running.

**`zrok2 share 'ozmc-my-server' belongs to another environment ...`**
The name is held by another computer or folder of your account. Host it from there, delete it there, or pick another
`zrok2ShareName`.

**`zrok2 share token 'ozmc-my-server' is taken or not allowed ...`**
Someone else has that name. Pick another `zrok2ShareName`.

**`'...' is not an email address ...`**
Every entry in `zrok2AccessGrants` must be the email of a zrok account, in quotes, separated by commas.

**`No OpenZiti router accepted the bind on '...'`**
The server reached the network but no router took the bind. On OpenZiti, check that the server identity has a
**Bind** policy for the service and that an edge router policy and service edge router policy cover it ([SETUP.md](SETUP.md),
[TROUBLESHOOTING.md](TROUBLESHOOTING.md#check-permissions-with-policy-advisor)). On zrok, check the server's internet
connection and start again.

**`OpenZiti server is enabled but serviceName is empty`**
Set `serviceName`, or set `serverNetwork` to `zrok`.

**A player sees `Nobody is hosting this server right now.`**
The server is not running, or it failed to bind. Check the log for `Ziti listener bound`.

**A player on zrok cannot join a closed share.**
Their zrok account email is not in `zrok2AccessGrants`, or you did not restart after adding it. The email must be
the one their zrok account uses, not their Minecraft account.

More in [TROUBLESHOOTING.md](TROUBLESHOOTING.md) and [FAQ.md](FAQ.md).
