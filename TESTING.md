# Testing JEO - Client 1.2.0 Alpha

## Reproduce a build

Use a matching JDK in each project directory. Run `./gradlew test build` on Unix or `gradlew.bat test build` on Windows. The Gradle wrapper downloads development dependencies. To include the local Oritech compatibility checks, supply the actual mod files as test inputs.

- In `26.1.2` use `-Djeo.oritech.exp17.jar=/path/to/oritech-2.0.0-exp17.jar`. For multi-version tests, set `-Djeo.prism.instances=/path/to/fixtures` with instance subfolders containing their respective game and mods directories.
- In `1.21.1` use `-Djeo.oritech.jar=/path/to/oritech-neoforge-1.21.1-1.2.14.jar`.

These properties are for tests only. No game installation path is needed by the distributed JAR.

## Alpha checks

Tested with two game processes connected over loopback. The host ran Oritech and its dependencies without either JEO edition. Each English guest loaded the assembled JAR and one recipe viewer.

| Minecraft | Viewer | Oritech | Result |
| --- | --- | --- | --- |
| 26.1.2 | JEI 29.53.0.115 | 2.0.0-exp17 | Passed |
| 1.21.1 | JEI 19.44.0.403 | 1.2.14 | Passed |
| 1.21.1 | EMI 1.1.24 | 1.2.14 | Passed |

1. Connect with English selected. Confirm the current recipes contain fuels, coolants, acceleration targets and steam data. The test worlds exposed four fuels, three coolants and eleven collision recipes.
2. Open the reactor planner in the recipe viewer. Open the accelerator, switch between Simple and Advanced, then open the steam planner.
3. Save a station in the local library and load it back into the viewer.
4. Project the station, rotate it by 90 degrees, lock it, select a layer and clear it. Check the English key labels. Start and clear the other two projections.
5. Check that the client JAR contains the expected mod ID and Java class version, without block or item registrations, data packs or a custom network channel.

The in-game checks exercised the actual game screens with scripted input. Automated tests also cover simulation, camera controls, geometry, layout generation, local storage, client session resets and language key coverage. This is an alpha. Dedicated public servers, every modpack, every possible input binding and long-running worlds have not been validated. Server-specific Oritech settings may change the outcome of a real build.

Please include your Minecraft, NeoForge, viewer and Oritech versions when reporting a problem. A screenshot or a copied design helps reproduce planner issues.
