# zrok works with any OpenZiti app: Minecraft as the worked example

<!-- DRAFT. Reworked 2026-12-13 around one point: zrok works with any OpenZiti SDK app. zrok claims are checked
against openziti/zrok main (e41bf4e); mod claims against claude/website (ffbf6e4). Items marked [live] need a real
run on zrok.io before this goes out. -->

Most people meet zrok as a command line program. Run `zrok2 share private` next to a server, run
`zrok2 access private` next to a client, and the client gets a local port that reaches the server. That works for
almost anything, and it is how most people would put a Minecraft world on zrok.

This post is about a less obvious way to use zrok: as the control plane for an app that already speaks OpenZiti.
zrok hands out an OpenZiti identity and the permissions for it. The app loads that identity with any OpenZiti SDK, in
any language, and binds or dials the share token as a service name. No `zrok2` process runs, no local port opens,
and nothing in zrok needs to know what the app is.

[OpenZiti MC](../README.md), a Fabric mod that carries Minecraft over OpenZiti, is the worked example. Its `zrok2`
mode calls the zrok API a handful of times from Java and then gets out of the way.

## The key fact: a share token is a service name

When you create a private share, the zrok controller creates three OpenZiti objects
(`allocatePrivateResources` in `controller/share.go`):

- a **service** whose name is the share token, with `EncryptionRequired: true`;
- a **Bind policy** that lets the share's environment identity (`@<envZId>`) bind that service;
- a service edge router policy, so the service can use the routers.

When someone creates a private access to that share (`controller/access.go`), the controller checks they may join,
then adds a **Dial policy** for their environment identity on the same service.

The environment identity is an ordinary enrolled OpenZiti identity file. `zrok2 enable` saves it as
`~/.zrok2/identities/environment.json`.

So the share token is not only a zrok concept. It is the name of a real OpenZiti service, and the identity in
`~/.zrok2` is allowed to bind it (on the host) or dial it (on the joiner). Any OpenZiti SDK can do the rest.

## zrok's own SDKs do exactly this

zrok's Go SDK hosts a share like this (`sdk/golang/sdk/listener.go`, trimmed):

```go
func NewListenerWithOptions(shrToken string, root env_core.Root, opts *ziti.ListenOptions) (edge.Listener, error) {
	zif, err := root.ZitiIdentityNamed(root.EnvironmentIdentityName())  // identities/environment.json
	zcfg, err := ziti.NewConfigFromFile(zif)
	zctx, err := ziti.NewContext(zcfg)
	return zctx.ListenWithOptions(shrToken, opts)                         // bind the share token
}
```

`NewDialer` in `dialer.go` is the mirror image: same identity, `zctx.DialWithOptions(shrToken, ...)`. The Python SDK
(`sdk/python/src/zrok2/listener.py`) does the same with `openziti.load(...)` and `ztx.bind(shrToken)`.

There is no zrok-specific transport. The SDKs are a thin layer over the OpenZiti SDK: load the environment identity,
use the share token as the service name. Which means any OpenZiti SDK, not only the ones zrok ships, can host or join
a zrok share.

## The worked example: Minecraft in Java

Minecraft Java Edition already runs on Netty, and `ziti-sdk-jvm` has a Netty transport. OpenZiti MC swaps Minecraft's
socket for an OpenZiti channel with two Mixins, and a third skips DNS for OpenZiti names ([BLOG.md](../BLOG.md)
covers how). That part is the same in both
of the mod's modes. In OpenZiti mode the identity file and service come from your own network. In `zrok2` mode they
come from zrok:

```java
// Host: reserve the share, then bind its token.
String token = client.sharePrivateTcp(envZId, "ozmc-my-world", "openziti-mc", open, grants);
serverBootstrap.bind(new ZitiAddress.Bind(token));

// Joiner: get an access, then dial the token the player typed as the server address.
client.access(envZId, "ozmc-my-world", "openziti-mc");
bootstrap.connect(new ZitiAddress.Dial("ozmc-my-world"));
```

The identity is the one in `~/.zrok2/identities/environment.json`, loaded with the same `Ziti.newContext` call the
mod uses for any identity file.

| Step | zrok API (control plane) | OpenZiti SDK (game traffic) |
| --- | --- | --- |
| First start | `POST /enable`, returns the identity | loads the identity |
| Host, first time | `POST /share` | binds the share token |
| Host, later | `GET /detail/share/{token}`, `GET /shares`, `PATCH /share` | binds the share token |
| Join | `POST /access` | dials the share token |
| Quit | `DELETE /unaccess` | nothing |

Every call goes to `<api endpoint>/api/v2` with the account token in an `x-token` header. The client is one small
class over `java.net.http.HttpClient`, with no generated code and no extra dependencies.

A share also has `target` and an access has `bindAddress`, which the CLI uses for its local proxy. Nothing reads them
here, so the mod writes `openziti-mc` into both, which tells its shares apart from yours in `zrok2 list shares`.
**[live: confirm it shows in the list and the web console]**

<!-- D2: two-lane diagram. Top lane: mod to zrok controller, REST. Bottom lane: host mod to OpenZiti network to
joiner mod, game traffic. -->

## Why not wrap the CLI

**A second program to ship.** The mod runs on Windows, macOS, and Linux. Wrapping the CLI means bundling the right
`zrok2` build per platform, starting it, watching it, and cleaning up when the game crashes.

**A local port.** `zrok2 access private` opens a port on the joiner's machine, and any program on that machine can
connect to it. For a game that many players run on a family computer, that is a door nobody asked for.

**A window where the world is on TCP.** With the CLI, the host's world listens on a normal port so `zrok2 share` can
forward to it. In the mod, the world binds the share token and then closes Minecraft's TCP listener. If the bind
fails, it closes the TCP listener anyway and the world does not open: it fails closed.

## Lifecycle details

**First start.** The mod uses the environment in `~/.zrok2` if `zrok2 enable` already ran. If not, it calls
`POST /enable` with the account token from its settings and writes the result in the CLI's layout, so the CLI and the
mod share one environment. It then removes the account token from its own settings file; the environment keeps the
copy. The API endpoint is picked the way the CLI picks it: the mod's setting, then `ZROK2_API_ENDPOINT`, then
`zrok2 config set apiEndpoint`, then `https://api-v2.zrok.io`. The mod only talks to an https endpoint, because every
call carries the account token.

**Hosting.** A world gets a reserved share with a fixed token, `ozmc-` plus a name, so friends add the server once. A
token allows lowercase letters, digits, and dashes, 32 at most, so a name has up to 27. On each host the mod looks
the share up, checks that it belongs to this environment and is a private `tcpTunnel` share, and brings its friend
list in line with the settings. zrok cannot switch an existing share between open and closed, so the mod asks before
it deletes and remakes the share with the same token.

**Joining.** Before the first dial to a token, the mod calls `POST /access`. The OpenZiti SDK learns about new
services by polling, about once a minute, and the mod waits at most 30 seconds for a service to appear. So after a
new access the mod reloads its OpenZiti context, which fetches the service list at once. The first join after each
start takes a few extra seconds. **[live: measure]**

**Leaving.** On exit the mod removes its accesses with `DELETE /unaccess`, waiting at most five seconds. A crash
skips that, so the mod also records each access in `config/openziti/zrok2-ledger.json` and removes exactly those on
the next start. Only removing what it made is what lets the mod share an environment with the CLI and other games.

## Security

**Private shares only.** The mod never creates a public share. Nothing it hosts has a URL.

**Closed by default.** A closed share lets in the owner's account and the accounts listed as access grants
(`checkAccessGrants` in `controller/access.go`). An open share lets in any account on the same zrok instance that
knows the token.

**Encrypted end to end.** The service zrok creates for a private share requires end-to-end encryption.

**The account token is a real credential.** It can create and delete shares on your account. It lives in
`~/.zrok2/environment.json`, as it does for the CLI.

**What zrok can see.** **[TODO: wording to check with the zrok team before publishing. Control-plane facts are
clear: zrok knows which accounts have access to which shares and when accesses are made. Claim nothing about game
traffic beyond what the zrok and OpenZiti docs state.]**

## Limits

- Every player needs a zrok account on the same instance, and the friend list takes their account emails.
- zrok instance limits apply to environments, shares, and accesses. **[live: what zrok.io's free tier allows]**
- Switching a share between open and closed drops current accesses.
- This post's pattern needs an app you can change: something that can load an OpenZiti identity and call bind and
  dial by name. For an app you cannot change, the `zrok2` CLI and its local port are still the answer.

## Try it

For Minecraft, see [ZROK2.md](../ZROK2.md). For your own app: run `zrok2 enable`, create a private share with
`zrok2 create share`, point your OpenZiti SDK at `~/.zrok2/identities/environment.json`, and bind the share token.
On the other side, create an access with `POST /access` and dial the token. The CLI has no command that only
creates an access: `zrok2 access private` makes one but also runs its local proxy. **[live: walk through this with
`zrok2 create share` on zrok.io]** The API is in zrok's
[OpenAPI spec](https://github.com/openziti/zrok/blob/main/specs/zrok.yml).
