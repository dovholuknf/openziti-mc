# Modrinth page: what is set, and where it comes from

https://modrinth.com/mod/openziti-mc. Most of this page is edited by hand in the Modrinth web form, and Modrinth keeps
no history of it. This file records each setting and its source in the repo, so the page can be rebuilt or checked.

Read back from `https://api.modrinth.com/v2/project/openziti-mc` on 2026-12-15, right after the 0.5.0 release.
To check the live page against this file, fetch that URL again and compare.

## General

| Setting | Value | Source |
| --- | --- | --- |
| Name | OpenZiti MC | `mod_name` in `gradle.properties` |
| URL slug | `openziti-mc` | |
| Project id | `hPzUhj1u` | `MODRINTH_PROJECT_ID` secret |
| Summary | see below | this file |
| Icon | the lightning-bolt ring | `assets/modrinth/modrinth-logo.png` (same art as `assets/openziti/icon.png` in the jar) |
| Visibility | Public | |
| Monetization | off (`demonetized`) | |

Summary (Modrinth's limit is 256 characters):

```text
Host and join Minecraft worlds over zrok or OpenZiti. Friends join by a name like my-world, with a free zrok account or an OpenZiti identity. No port forwarding, no public IP, nothing opened.
```

The live summary has two spaces in "nothing  opened". Paste the text above to fix it.

## Description

Source: [`assets/modrinth/modrinth-description.md`](../assets/modrinth/modrinth-description.md). Paste the whole file
into the Description tab. Its images load from `raw.githubusercontent.com/.../main/assets/modrinth/banners/`, so the
banners must be on `main` before the description that uses them is pasted. The banners are made from the HTML in that
folder with `render.mjs`; `preview.html` shows the description as Modrinth renders it.

## Tags, license, links

| Setting | Value |
| --- | --- |
| Categories | Social, Utility |
| Additional categories | none |
| Client side / server side | not set (API says `unknown`). Should be client **required**, server **optional**. |
| License | Apache-2.0 (matches `LICENSE` and `fabric.mod.json`) |
| Source | https://github.com/dovholuknf/openziti-mc |
| Issues | https://github.com/dovholuknf/openziti-mc/issues |
| Wiki | not set. Candidate: https://dovholuknf.github.io/openziti-mc/ |
| Discord, donations | none |

## Gallery

On 2026-12-15 the three 0.3-era images ("Add Server", "Join Server", "Connected to server over OpenZiti") were
removed and replaced with these. The banner is the image Modrinth shows on search results and at the top of the page.

| Order | File | Title | Description |
| --- | --- | --- | --- |
| 0 (banner) | `assets/modrinth/banners/hero.png` | OpenZiti MC | Play together, open nothing. Host and join worlds over zrok or OpenZiti. |
| 1 | `assets/modrinth/gallery-0.5.0-host-zrok.webp` | Host a world over zrok | Open to LAN, Network: zrok, name the world, and list the zrok accounts allowed to join. |
| 2 | `assets/modrinth/gallery-0.5.0-join-zrok.webp` | Join by name | Add Server, pick zrok, and type the share name your friend sent. |
| 3 | `assets/modrinth/gallery-0.5.0-server-list-zrok.webp` | In your server list | A zrok world shows its MOTD, player count and ping like any other server. |
| 4 | `assets/modrinth/gallery-0.5.0-host-openziti.webp` | Host over OpenZiti | Bring your own OpenZiti network: pick an identity file and a service name for ultimate control for self-hosters. |

Modrinth bans gallery images and icons made with generative AI (rule 6.2). The screenshots are real game captures.

## Versions

`release.yml` (on a `v*.*.*` tag) runs `scripts/publish.ps1`, which uploads one version per band jar. Nothing on the
version list is edited by hand. 0.5.0 uploaded these six on 2026-12-15 05:32 UTC:

| Version | Game versions |
| --- | --- |
| `0.5.0.mc1.20-1.20.4` | 1.20 to 1.20.4 |
| `0.5.0.mc1.20.5-1.21.11` | 1.20.5 to 1.21.11 |
| `0.5.0.mc26.1-26.1.2` | 26.1 to 26.1.2 |
| `0.5.0.mc26.2` | 26.2 |
| `0.5.0.mc26.3` | 26.3 |
| `0.5.0.mc26.4` | 26.4 |

Each has the dependencies Fabric API (`P7dR8mSH`) and Cloth Config (`9s6osm5g`) as required, and Mod Menu
(`mOgUt4GM`) as optional. The Modrinth App installs only required dependencies, so Cloth Config must stay required.
The SHA-256 of each jar is in [CHANGELOG.md](CHANGELOG.md).

The version changelog is the one line `release.yml` passes to `publish.ps1` ("Release 0.5.0. See ..."), not the
CHANGELOG.md section. Paste the 0.5.0 section into each version by hand, or change `release.yml` to pass it.

## History

- 2026-12-15: 0.5.0. New summary and description (zrok, banners, 26.x). Credits name OpenZiti, zrok and NetFoundry.
  Gallery replacement and the side settings still to do.
