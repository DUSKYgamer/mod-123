# Gamma Utility (Fabric 1.21.11)

A fresh client-side Fabric project containing:

- `G` Gamma brightness toggle (restores the previous gamma value when toggled off).
- `Right Alt + G + R` (all three held together) opens the Macro Studio. Left Alt does not open it. The shortcut is polled directly and is not registered in Minecraft Controls; only `G` is registered there.
- Multiple saved macro profiles, with create/edit/delete.
- Keyboard actions plus left/right mouse-button actions.
- Per-macro activation key, single/random delay, and once/repeat modes.
- Purple/black custom screen styling and a custom non-crown icon resource.

## Build

Requires JDK 21. The included GitHub Actions workflow builds the project with Gradle 8.14.3 and uploads the JAR as an artifact. Locally, run `gradle build` from this folder if Gradle 8.14.3 is installed. The output will be in `build/libs/`.

## Timing note

The delay fields accept decimal milliseconds down to 0.5 ms. However, this implementation advances actions from Minecraft's client tick loop (normally 20 ticks/second), so actual playback timing is quantized to roughly 50 ms. A 0.5 ms setting is stored/displayed but cannot be guaranteed as real 0.5 ms input timing by this tick-driven implementation.

## Notes

This is a source project, not a prebuilt JAR. It needs to be compiled against the target Minecraft/Fabric environment before installing. The UI and mappings should be validated by running the included build workflow; if the build reports an API mismatch, share the complete build log so the exact version-specific call can be corrected.
