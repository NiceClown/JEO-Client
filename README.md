<img src="branding/jeo-client.png" width="145" align="right" alt="JEO - Client logo">

# JEO - Client

**Just Enough Oritech, client edition** · NeoForge · Alpha · by NiceClown

Plan a reactor, particle accelerator or steam station while playing on an Oritech server. Inspect the build in 3D, save a design and follow a hologram as you place the blocks yourself. The server needs Oritech and its normal dependencies. It needs no JEO installation for this edition.

## Installation

Install the matching JAR from [Releases](https://github.com/NiceClown/JEO-Client/releases) in your client's mods folder. Use one edition per client. If a server requires [the original Just Enough Oritech](https://www.curseforge.com/minecraft/mc-mods/just-enough-oritech), keep the original edition for that server.

| Minecraft | Java | NeoForge tested | Oritech tested | Recipe viewer tested |
| --- | --- | --- | --- | --- |
| 26.1.2 | 25 | 26.1.2.109 | 2.0.0-exp17 | JEI 29.53.0.115 |
| 1.21.1 | 21 | 21.1.262 | 1.2.14 | JEI 19.44.0.403 or EMI 1.1.24 |

## Start planning

Press **K** in a world to open the planner. Aim at or hold a steam engine or boiler to open the station planner directly. You can also browse the Oritech categories in your recipe viewer.

- **Reactor** — edit the core and ports, run a heat simulation and compare layouts for a target output.
- **Accelerator** — choose a collision target in Simple mode or edit the track, motors and timing in Advanced mode.
- **Steam station** — choose a steam budget or power target. Inspect engines, boilers, fluid pipes, water return and the inlet in the assembled model.

![Steam station in JEI](docs/steam.png)

Choose the projection action to see the design in your world. Use **R** to rotate, **Y** to lock the origin, **V** to toggle layers, **[** and **]** to step through layers, and **N** to clear. The editor, rotate, lock, layer and clear keys can be rebound in Controls.

![A locked steam station hologram](docs/ghost.png)

## How the client edition works

Recipes and tags come from normal game synchronization. The **Local** label means that simulation settings are read from your local Oritech instance. A server with different settings can produce different results. Treat output and safety estimates as planning aids.

Your library is stored in `config/just_enough_oritech_client/blueprints.json`. Share a design with the library's copy and paste controls. Holograms are visible only to you. This edition adds no blocks, items, crafting recipes, paper blueprints or automatic construction. It cannot change machine settings on the server.

## Development

Each Minecraft version is an independent Gradle project. Enter the version directory with its matching JDK and run `./gradlew build` or `gradlew.bat build`. The JAR is written to that directory's `build/libs`. See [testing](TESTING.md) for optional integration fixtures.

[Changelog](CHANGELOG.md) · [Report a problem](https://github.com/NiceClown/JEO-Client/issues) · [MIT license](LICENSE)

An independent add-on by NiceClown. AI tools assisted development, testing, documentation and the project icon. Oritech is developed by Rearth and contributors.
