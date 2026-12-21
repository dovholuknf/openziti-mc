# Version bands: evidence (2026-12-13)

Code tested: this branch (main + zrok2 work + the 26.x port). Every row is `scripts/compat-test.ps1`, server and
client unless noted, with the target's own Fabric API / Cloth / ModMenu pins. "-nonetty" = the jar without its
bundled Netty, the way the network-screens branch now builds every jar.

## Results

| jar built on | runs on | result | what fails |
|---|---|---|---|
| 1.20 | 1.20 | PASS (client) | |
| 1.20 | 1.20.1, 1.20.2 | FAIL (client) | `ConnectionMixin` @Redirect `Bootstrap.channel`: 0 targets. 1.20.1 moved the Netty bootstrap out of `connectToServer` (method_10753) into a new `connect` (method_52271); a 1.20 build only knows the old name |
| 1.20.1 | 1.20 (client), 1.20.1 to 1.21.10 | PASS | |
| 1.20.1 (bundled Netty 4.1) | 1.21.11 | FAIL (server) | `NoSuchMethodError io.netty.channel.SingleThreadEventLoop.<init>`: the bundled Netty 4.1 overrides Minecraft's 4.2 |
| 1.20.1-nonetty | 1.20, 1.20.1, 1.21.11 | PASS | |
| 1.20.1 | 26.1 | FAIL | every mixin target and 28 refs missing: 26.x has no intermediary names |
| 1.20.5-nonetty | 1.20.5 to 1.21.11 (all 12) | PASS | |
| 26.1-nonetty | 26.1.1, 26.1.2 | PASS | |
| 26.1-nonetty | 26.2, 26.3, 26.4 | FAIL (client) | linkage: `Minecraft.screen` and `Minecraft.setScreen` are gone (moved to `Minecraft.gui` in 26.2); used by the zrok2 share-change confirmation |
| 26.2-nonetty (patched*) | 26.3, 26.4 | PASS | |

\* This tree does not compile for 26.2 and later at all, for the same reason (`ZitiMcModMenu` uses `mc.screen`). The 26.2
jar was built with those three calls switched to `mc.gui` locally, not committed.

Mixins all apply and audit clean wherever a row passes; linkage covers 345 references (mod + the SDK's Netty glue).

## Dependencies

- Fabric API, ModMenu: every pinned version worked on its own MC version.
- Cloth Config: the 26.4 pin (26.3.161) crashes on 26.4 rendering its own screen (`AbstractMethodError
  AbstractButton.extractContents`). Cloth 26.4.173 exists and passes. Bump `mc-26.4` to it.
- Netty: never bundle it. A bundled 4.1 breaks the 1.21.11 server; without it the SDK glue links against the Netty
  each version ships (4.1 up to 1.21.10, 4.2 from 1.21.11) and passes.
- ziti-sdk-jvm: 0.28.1 (Java 17) runs on every 1.20 to 1.21.11 version, so Java 17 vs 21 is a choice of SDK, not a
  runtime break. Java 21 bands should take 0.36.1 (v2 controllers), as network-screens does.

## Bands for this code

| band | built on | `minecraft` range | Java | covers |
|---|---|---|---|---|
| A | 1.20.1 | `>=1.20 <1.20.5` | 17 | 1.20 to 1.20.4 (ziti 0.28.1) |
| B | 1.20.5 | `>=1.20.5 <=1.21.11` | 21 | 1.20.5 to 1.21.11 |
| C | 26.1 | `>=26.1 <26.2` | 25 | 26.1 to 26.1.2 |
| D | 26.2, 26.3, 26.4 | one jar per minor, see below | 25 | 26.2 to 26.4: the network-screens code needs a jar per minor |

25 jars become 6.

## Not final

The network-screens branch adds mixins and per-version source (`common/src/compat/*`) that split 1.20 to 1.21.11
further: identical variant sets are 1.20 to 1.20.2, 1.20.3 to 1.20.4, 1.20.5 to 1.21.1, 1.21.2 to 1.21.4, 1.21.5 to
1.21.8, 1.21.9 to 1.21.11. Those are compile-time splits; whether an older variant still runs on a later version is
what this harness answers. Re-run it on that branch's jars (with the probe extended to open its screens) before
setting the final layout.

## 26.x on the network-screens code (branch claude/mc-26x)

The network-screens code (screens, Host World screen, identity file dialog) breaks binary compat at every 26.x minor,
so 26.x takes one jar per minor. All four compile with no reflection.

| jar | `minecraft` range | built from compat dirs | what changed from the jar before |
|---|---|---|---|
| 26.1 | `>=26.1 <26.2` | mc26, mc26-ui-mc, mc26-render-args, mc26-dialog-tinyfd, mc26-f3-lines | (26.1, 26.1.1, 26.1.2 identical for every class used) |
| 26.2 | `>=26.2 <26.3` | mc26, mc26-ui-gui, mc26-render-args, mc26-dialog-tinyfd, mc26-f3-lines | `Minecraft.screen/setScreen/getToastManager` moved to `mc.gui`; chat is `mc.gui.hud.getChat()`; `ShareToLanScreen` gone; `publishServer(MultiplayerScope,int)` |
| 26.3 | `>=26.3 <26.4` | mc26, mc26-ui-gui, mc26-render-args, mc26-dialog-sdl, mc26-f3-lines-y | F3 `extractLines` gained an int argument; lwjgl-glfw and lwjgl-tinyfd replaced by lwjgl-sdl (file dialog is `SDL_ShowOpenFileDialog`); `getMainRenderTarget` moved to `GameRenderer` |
| 26.4 | `>=26.4 <=26.4.1` | mc26, mc26-ui-gui, mc26-render-g, mc26-dialog-sdl, mc26-f3-groups | F3 has no `extractLines`: it lays out `DebugGroupContents` in two `DebugColumn`s; `PauseScreen.disconnectButton` gone; `extractRenderState(G,int,int,float)` became `extractRenderState(G)`; `AbstractWidget.setVisible`; `CycleButton.Builder` methods moved to `AbstractCycleButton$Builder` |

A single 26.2-26.4 jar is possible only by picking dialog, render path, CycleButton and widget visibility at runtime
through reflection, as the <26 band jars do.

Text drawn with alpha 0 is skipped on 26.x (`GuiGraphicsExtractor.text` checks `ARGB.alpha`), so the 26.x screens use
`0xFF......` colors. The <26 code passes `0xA0A0A0`-style colors; whether 1.21.6+ skips those too was not checked.

### Results

| target | jar | server boot | client boot | live host + join | pause-menu host |
|---|---|---|---|---|---|
| 26.1 | 26.1 | PASS | PASS | PASS | not run |
| 26.1.2 | 26.1 | PASS | PASS | not run | not run |
| 26.2 | 26.2 | PASS | PASS | PASS | not run |
| 26.3 | 26.3 | PASS | PASS | PASS* | not run |
| 26.4 | 26.4 | PASS | PASS | PASS | PASS (second client joined) |
| 26.4.1 | 26.4 | PASS | PASS | not run | not run |

\* The 26.3 client died natively at startup (0xC0000005, once 0xC0000374, no hs_err) while the jar bundled JNA:
3 of 8 boots with the mod, 0 of 3 without it, 0 of 4 with the mod minus its JNA (warm-up off made no difference).
26.x ships JNA itself, so the 26.x jars no longer bundle it; 26.3 and 26.4 then pass live host + join. The <26 jars
still bundle it. 26.3 servers also default `white-list=true` (false through 26.2); the harness writes
`white-list=false`, and real 26.3+ servers need players whitelisted or the list off.

Each 26.x jar needs the Cloth Config built for its own minor: 26.4 needs Cloth Config 26.4.x (26.4.173 or newer);
Cloth Config 26.3.x crashes on 26.4. ModMenu for 26.4 is beta-only so far.
