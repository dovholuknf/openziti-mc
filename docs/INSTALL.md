# Install OpenZiti MC and join a world

This guide takes you from a plain Minecraft install to playing in a friend's world. Hosting is in
[ZROK2.md](ZROK2.md#host-a-world) (zrok) and [HOSTING.md](HOSTING.md) (OpenZiti).

Tested on Windows 11 with the official Minecraft Launcher. Other launchers (Modrinth App, Prism, MultiMC) should work
too, but are not tested. With one of them, put the jars in that launcher's instance `mods` folder instead.

## What you need

- Minecraft Java Edition. The launcher brings its own Java, so you do not need to install one.
- The Minecraft version your friend plays on. Every player and the host must use the same version.

What else you need depends on the network your friend hosts on:

<!-- mode-cards -->

### zrok (Easiest)

- The share name your friend gives you, such as `my-world`.
- Your own zrok account. Sign up at [myzrok.io](https://myzrok.io/).
- Send the host the email address of that account so they can let you in, unless their world is set to **Anyone
  Can Join**.

### OpenZiti (Full control)

- The service name, such as `openziti-mc`.
- An identity file that is allowed to dial it, either an enrolled `.json` or a one-time `.jwt` token.
- Whoever runs the OpenZiti network makes the identity for you ([SETUP.md](SETUP.md)).

<!-- /mode-cards -->

## Step 1: install Fabric Loader

1. Download the installer from https://fabricmc.net/use/installer and run it.
2. On the **Client** tab, pick your Minecraft version and the latest stable loader. Leave the install location at
   the default and keep **Create profile** checked.
3. Click **Install**. The Minecraft Launcher now has a `fabric-loader-<version>` profile. Don't start it yet.

## Step 2: install the mods

You need four jars in the `mods` folder inside your Minecraft folder:

| System | Minecraft folder |
| --- | --- |
| Windows | `%APPDATA%\.minecraft` |
| macOS | `~/Library/Application Support/minecraft` |
| Linux | `~/.minecraft` |

Download these mods:

| Mod | Why | Where |
| --- | --- | --- |
| OpenZiti MC | the mod | [GitHub Releases](https://github.com/dovholuknf/openziti-mc/releases) or [Modrinth](https://modrinth.com/mod/openziti-mc) |
| Fabric API | required | [Modrinth](https://modrinth.com/mod/fabric-api) |
| Cloth Config | required, draws the settings screen | [Modrinth](https://modrinth.com/mod/cloth-config) |
| Mod Menu | recommended, adds the Mods button that opens the settings | [Modrinth](https://modrinth.com/mod/modmenu) |

### The fast way (Windows)

The install script does the downloading for you. It asks for your Minecraft version (type yours; leave it blank for the
newest one OpenZiti MC supports), looks up the OpenZiti MC jar whose band holds that version and the matching jar of
each other mod on GitHub Releases and Modrinth, shows the list, and downloads them into `%APPDATA%\.minecraft\mods`
after you confirm. It removes older OpenZiti MC jars from that folder once the new one is in place. It then offers to
copy an OpenZiti identity `.json` into place; you can skip that, because the game lets you choose the file later. You
can [read the script](../scripts/install-mods.ps1) first.

Run this in PowerShell after Step 1:

```powershell
iwr https://raw.githubusercontent.com/dovholuknf/openziti-mc/main/scripts/install-mods.ps1 | iex
```

`iwr ... | iex` runs the script without saving it, which avoids Windows' block on downloaded scripts. To save it and
pass options instead:

```powershell
iwr https://raw.githubusercontent.com/dovholuknf/openziti-mc/main/scripts/install-mods.ps1 -OutFile install-mods.ps1
Unblock-File .\install-mods.ps1
.\install-mods.ps1 -MinecraftVersion 1.21.4 -IdentityFile C:\path\to\my-identity.json
```

Other options: `-ModsDir`, `-ConfigDir`, `-OpenZitiVersion`, and `-NonInteractive`.

### By hand

For each mod in the table, open its page, go to **Versions**, filter by your Minecraft version (and **Fabric**),
download the top file, and move it into `mods`. For OpenZiti MC from GitHub Releases, pick the jar whose band holds
your version: `openziti-mc-0.5.0.mc1.20-1.20.4.jar` for 1.20 to 1.20.4, `openziti-mc-0.5.0.mc1.20.5-1.21.11.jar` for
1.20.5 to 1.21.11, `openziti-mc-0.5.0.mc26.1-26.1.2.jar` for 26.1 to 26.1.2, and `openziti-mc-0.5.0.mc26.2.jar`,
`.mc26.3.jar` or `.mc26.4.jar` for 26.2, 26.3 or 26.4. On 26.x, take the Cloth Config built for your exact minor
(26.4 needs 26.4.173 or newer; a 26.3 build crashes on 26.4).

The OpenZiti MC jar is about 30 MB because it includes the OpenZiti SDK. If yours is under 5 MB, you downloaded the
`-sources` jar; get the one without a suffix.

## Step 3: check that the mod loaded

1. In the Minecraft Launcher, pick the `fabric-loader-<version>` profile and click **Play**.
2. Click **Multiplayer**, then **Add Server**. The screen has a **Network** button at the top. If it does, the mod
   is loaded.

The mod's settings screen (**Mods**, **OpenZiti MC**, settings button) shows the status at the top: whether the
identity file was found, whether the OpenZiti and zrok connections are signed in, and any zrok error in red. It does
not refresh by itself; reopen it to see the latest.

## Step 4: join

1. Click **Multiplayer**, then **Add Server**.
2. Click **Network** until it shows the one your friend hosts on:
   - **zrok**: type the share name your friend gave you, such as `my-world`, in **Share Name**. The full token,
     `ozmc-my-world`, works too. The first time you use zrok on this computer, a **zrok Enable Token** box shows
     up as well; paste your token from your account page at zrok.io
     ([where to find it](ZROK2.md#set-up)). The mod sets up zrok in the background and says **zrok is ready**.
   - **OpenZiti**: click **Choose Identity File...** and pick your `.json` or `.jwt`, or drop the file on the
     window. A `.jwt` is enrolled on the spot and saved as a `.json` in `config/openziti/`. Type the service name,
     such as `openziti-mc`, in **Service Name**.
3. Type any **Server Name**, click **Done**, then join the server.

The first join after starting Minecraft can take a few seconds while the mod signs in. With zrok, the first join to
a share also asks zrok for your access to it. If the host is not running the world, Minecraft says **Nobody is
hosting this server right now.**

Each server entry keeps its own network and, for OpenZiti, its own identity file, so you can join worlds on
different OpenZiti networks from one game. Normal servers keep **Network: Internet / LAN** and work as before.

An address typed in **Direct Connection**, or a server you added before 0.5.0, has no saved network. The mod then
judges the address: `ozmc-` followed by a share name is zrok, a single word with no dot or port (other than
`localhost`, `local`, and `lan`) fails to join with "This server has no Network chosen. Edit the server and pick a
Network.", and anything else, like `play.example.com` or `192.168.1.20:25565`, is
a normal server. Edit the entry to set its network for good.

The identity file can hold a private key. Move it by USB stick or a file share you trust; don't email it or post it.

### The server list

OpenZiti entries are pinged over OpenZiti like any server: MOTD, players, and ping bars. A zrok entry is not pinged
until you join it once after starting Minecraft, because a ping would ask zrok for an access just for opening the list.
Until then it says **Join once to see this world's status.** in red, with the red icon of a server that did not answer.
After the first join it pings like any other entry, over the access the join made. If the host has remade the share
since, that access no longer works and a ping asks zrok for a new one, as a join would.

Not working? See [TROUBLESHOOTING.md](TROUBLESHOOTING.md).

## Several Minecraft versions on one computer

The Minecraft Launcher shares one `mods` folder across profiles, and each OpenZiti MC jar covers one band of
Minecraft versions. A jar from the other band, or another mod's jar built for another version, stops the game with
"Incompatible mods". To keep versions apart, give each profile its own game directory:

1. Run the Fabric installer once per version, leaving the launcher location at the default.
2. In the launcher, edit each profile, open **More Options**, and set **Game directory** to its own folder, such as
   `%APPDATA%\.minecraft-1.21.4`.
3. Point the installer at that folder:

   ```powershell
   .\install-mods.ps1 -MinecraftVersion 1.21.4 `
       -ModsDir "$env:APPDATA\.minecraft-1.21.4\mods" `
       -ConfigDir "$env:APPDATA\.minecraft-1.21.4\config"
   ```

Each profile then has its own mods, settings, identity, and worlds.

## Upgrading from 0.4.x

Replace the 0.4.x jar in `mods/` with the 0.5.0 jar and start the game or server. You don't need to do anything else.
On the first start the mod copies your 0.4.x config, identity and server list unchanged to
`config/openziti/backup-0.4.x-<date>-<time>/`, then upgrades the config and marks your saved OpenZiti servers. A
toast names the backup folder. To go back, copy the backup over the upgraded files and put the 0.4.x jar back. See
[CHANGELOG.md](CHANGELOG.md#upgrading-from-04x) for each file.
