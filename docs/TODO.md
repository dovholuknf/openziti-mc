# OpenZiti MC: planned work

Work planned but not built, or built but not released yet. Nothing here works in a release today.

## In progress

- **Clearer zrok messages.** A join that zrok refuses (the host's list does not include you) should say so in plain
  words instead of failing like any other connection. The **Share Name** on **Open to LAN** should start out filled
  with 8 random characters. The hosting chat line should say who can join. On zrok.io, a **Get a zrok account**
  button should open https://myzrok.io/. Docs to follow once it lands.
- **One 26.x jar (0.5.1).** 0.5.0 ships four 26.x jars (26.1 to 26.1.2, 26.2, 26.3, 26.4) because the screen code,
  dialogs and render calls differ by minor (`mc26-ui-*`, `mc26-dialog-*`, `mc26-render-*`, `mc26-f3-*`). Cut them to
  one jar that picks those at run time (reflection or a switch on the running version), then make it one band and
  test every minor with `scripts/compat-test.ps1`.

- **A refused zrok share remake must not crash a dedicated server (0.5.1).** With `zrok2ShareOpen` changed and
  `zrok2RemakeShare: true`, a share the mod did not make (no record of who may join) makes `Zrok2Mode.reserveShare`
  throw "was made outside this game ... Delete it with `zrok2 delete share`". On a dedicated server that bind failure
  fails server start ("Failed to initialize server", crash report). It should keep hosting the share as it is (still
  closed), or not host on zrok and keep running, and log what to do. Seen on oldmini 2026-12-14 with ozmc-zstyrijx.

## UX

- **Show Dial and Bind permissions.** Show whether the chosen identity can Dial or Bind the service on the Add Server
  and Open to LAN screens, so a policy mismatch shows before you click Join.
- **Log level in the settings screen.** TRACE to ERROR for the mod and the OpenZiti SDK. Today **Network Debug**
  switches only the SDK between INFO and DEBUG.

## zrok

- **Cut off a removed friend at once.** Removing an email from the list stops new accesses, but an access a friend
  already holds lasts until their game exits or the share is deleted. zrok has no call to end someone else's access,
  so today the host deletes and remakes the share ([ZROK2.md](ZROK2.md#who-can-join-and-taking-someone-off)). A
  button that does that in one step would help.

## Reliability

- **Refresh the service list on dial.** On OpenZiti, a client that started before the host bound the service keeps
  an empty service list until the SDK's next poll (about 60 seconds), longer than the mod's 30 second wait for the
  service. Asking the SDK to refresh on dial would fix the first join. zrok already reloads after it makes an access.
- **One identity hosting twice.** Find out what happens when the same identity hosts two worlds at once, and prevent
  it or explain it.

## Polish

- **Stop the LAN broadcast when hosting over OpenZiti or zrok.** Minecraft still announces the world on the local
  network every 1.5 seconds. Harmless but noisy.

## Done

See the git history and [GitHub Releases](https://github.com/dovholuknf/openziti-mc/releases). In 0.5.0: the
**Network** choice on **Open to LAN** and **Add Server**, `.jwt` enrollment in the game, one jar per band of
Minecraft versions (1.20 to 1.21.11 in two jars, 26.1 to 26.4 in four), the patched SDK that picks the router by latency, F3 connection
lines, **Reconnect**, and **Network Debug**.
