# CameraMixin headless harness

Verifies — without a display or a running game — that the mod's `CameraMixin`
(`src/main/java/kat/respect/b2/mixin/CameraMixin.java`) actually applies to Minecraft 26.1.2's
`net.minecraft.client.Camera`.

```bash
./gradlew :compileJava            # produce build/classes/java/main/.../CameraMixin.class
bash scratch/mixin-harness/run.sh # boots Fabric Loader headlessly, prints the result
```

Expected output ends with:

```
[ OK ] handler$...$respectB2$beginCameraFrame private merged into net.minecraft.client.Camera
[ OK ] handler$...$respectB2$captureEyeAnchor private merged into net.minecraft.client.Camera
[ OK ] handler$...$respectB2$captureEyeAnchorRiding private merged into net.minecraft.client.Camera
[ OK ] handler$...$respectB2$applyFreeCamera private merged into net.minecraft.client.Camera
[ OK ] captureEyeAnchor private merged into net.minecraft.client.Camera
RESULT: 5/5 CameraMixin handlers present on net.minecraft.client.Camera
```

## How it works

* Fabric Loader is started in its no-game-provider mode (`-Dfabric.skipMcProvider=true`) with a stub
  `GameProvider` (`provider/harness/HarnessGameProvider.java`), so no game window, GL context or
  display is required.
* The real Minecraft jar is handed to Knot via `-Dharness.gameJar`, therefore Knot loads *and
  mixin-transforms* the game classes itself instead of delegating to the app class loader.
* `mod/` holds a cut-down Fabric mod (`fabric.mod.json` + `harness.mixins.json`) that declares only
  `CameraMixin`, plus the compiled `CameraMixin`/`FreeLookBridge` classes copied out of
  `build/classes`.
* `mod-src/harness/MixinApplyHarness.java` loads `net.minecraft.client.Camera` through Knot and
  asserts the mixin handlers were merged into the target class.

Because the config uses `"injectors": { "defaultRequire": 1 }`, a wrong method name, descriptor,
`@Shadow` or injection point makes the mixin fail and the class load throws — so a PASS means the
injections resolved and were applied against the real game class.

This harness checks mixin application only. In-game behaviour (smooth camera while walking, the
rendered player body in FreeCam) still needs a real client run.
