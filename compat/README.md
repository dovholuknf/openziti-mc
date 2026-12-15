# Version-compatibility harness

Runs one built openziti-mc jar on other Minecraft versions and says whether it works there. Dev-only: nothing here
ships in a release jar.

```
# Gradle needs a Java 25 JVM (Loom 1.19). OPENZITI_COMPAT_JDKS lists extra JDK homes for the 26.x toolchain.
$env:JAVA_HOME = "C:\path\to\jdk-25"
$env:OPENZITI_COMPAT_JDKS = "C:/path/to/jdk-25"
./scripts/compat-test.ps1 -JarVersion 1.21.4 -Targets 1.21.4,1.21.5 -StripNetty
./scripts/compat-test.ps1 -Jar some.jar -Targets 26.4 -Sides client -Pin cloth_config_version=26.4.173
```

Each target is a Loom production run (a real Fabric install with intermediary names at runtime, not the dev
environment). The jar under test runs with the target's own Fabric API, Cloth Config and ModMenu, taken from
`mc-<target>/gradle.properties`, plus a probe mod (`src/`). The jar's `minecraft`, `fabricloader` and `cloth-config`
ranges are relaxed in a copy so the code is tested where it does not yet claim to run. Its `java` floor is kept.

What fails a run:

| check | how |
|---|---|
| mixins apply | every mixin target class is force-loaded (`require` 1 makes a miss fatal), then Mixin's own audit runs, with `-Dmixin.debug.verify` and `-Dmixin.checks` |
| linkage | every class, method and field the mod and the SDK's Netty glue reference outside themselves is resolved against what is loaded, so a removed or re-signatured API fails now, not as a `NoSuchMethodError` on first use |
| server | the dedicated server starts (`nogui`) |
| client | title screen reached; the mod's config screen and the multiplayer screen open and render; a bare service name resolves through the resolver mixin |
| logs | any Mixin error, `NoSuchMethodError` and the like, a crash report, a missing result, or a timeout |

Every game exits by itself once its checks finish; the script kills one that runs past `-TimeoutMinutes`. Test
clients are muted, created hidden and unfocused, and never grab the mouse (probe mixins, test-only).

`-StripNetty` drops the bundled `io/netty/**` from the copy, so the jar runs on the Netty Minecraft ships. Jars that
still bundle Netty override Minecraft's, which is what breaks a Netty 4.1 bundle on 1.21.11 (Netty 4.2).

Results go to `compat/results/` (`summary.tsv`, each run's `result.txt` and game log).

## Live hosting

`-ServerHost` has the target's dedicated server host the world and a client of the same version join it; `-LanHost`
has one client Open to LAN and a second client join. Both host on zrok by default (`-Zrok2Root <dir>/.zrok2` points
at a zrok2 environment other than `~/.zrok2`, so a test account can be used without touching your own). With
`-Network openziti` they host and join an OpenZiti service instead:

```
./scripts/compat-test.ps1 -JarVersion 1.21.11 -Targets 1.21.11 -ServerHost -LanHost `
    -Network openziti -ZitiService my-service -ZitiHostIdentity C:/ids/host.json -ZitiJoinIdentity C:/ids/join.json
```

The host identity needs Bind on the service and the join identity Dial. Result names get `+ziti`.

## Voice chat

`-Voicechat <Modrinth version>` (e.g. `fabric-1.21.1-2.6.28`) installs Simple Voice Chat in every game. The probe
then plays a test tone from the host to each voice player, and the joiner must report `voice-connected` and receive
at least 50 audio frames (`voice-audio-in`) within 90 s of joining. `voice-over-tunnel` fails the run if the joiner's
voice connected without datagrams through the share's tunnel (plain UDP: both games run on one machine, so UDP would
otherwise pass too). Test clients skip Simple Voice Chat's onboarding, which keeps playback off until done.

```
./scripts/compat-test.ps1 -JarVersion 1.20.5 -Targets 1.21.1 -LanHost -Voicechat fabric-1.21.1-2.6.28 -Zrok2Root D:/zrok-test/.zrok2
```

## Other mods

`-ExtraMods <dir>` puts every jar in that directory into `mods/` next to the jar under test, and `-Label <name>`
tags the results with it. `scripts/fetch-mods.ps1` fills such a directory from Modrinth: the newest Fabric build of
each project for a Minecraft version, plus the projects it requires (Fabric API, Cloth Config and ModMenu are left
out, since the harness installs the target's own).

```
./scripts/fetch-mods.ps1 -Mc 1.21.11 -Mods e4mc -OutDir mods/1.21.11/e4mc
./scripts/compat-test.ps1 -JarVersion 1.21.11 -Targets 1.21.11 -ExtraMods mods/1.21.11/e4mc -Label e4mc -ServerHost -LanHost
```

With extra mods, `-Dmixin.debug.countInjections` is left off: it turns other mods' deliberately optional
(`require = 0`) injectors for other Minecraft versions into crashes. This mod's own injectors still fail the run
when they miss (`defaultRequire` 1, and the probe loads every target). The log scan also ignores Mixin warnings that
name only another mod's mixin config. See [docs/COMPATIBILITY.md](../docs/COMPATIBILITY.md) for the results.
