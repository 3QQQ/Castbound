<p align="center"><img src="src/main/resources/castbound.png" width="160" alt="Castbound"></p>

# Castbound / 铸魂

Build a wooden pickaxe, make a gold cast from a spare head, then pour a copper replacement. Keep the handle, binding, upgrades and wear when you swap the head.

**Minecraft Java 1.21.1 · NeoForge 21.1.264 or later in the 21.1 series · Java 21**

[Download the release](https://github.com/3QQQ/Castbound/releases/latest) · [Install or upgrade](docs/INSTALL.md) · [中文玩法指南](docs/WORKSHOP.md) · [Report a problem](https://github.com/3QQQ/Castbound/issues)

Castbound is an independent mod inspired by classic Tinkers’ Construct. It runs without Tinkers’ Construct or Mantle. The core provides patterns, part building, modular equipment, repairs, modifiers, a foundry, casting and in-game manuals. Pack authors can change material inputs, formulas, progression and recipes with data packs.

## First workshop

1. Alternate two planks and two sticks in a square to craft blank patterns. Craft a second batch.
2. Use a blank pattern over a plank, a log and a crafting table in separate recipes to make your three stations.
3. Cut a pickaxe head pattern, a tool rod pattern and a binding pattern. Taking each pattern unlocks its design.
4. Select a design in the Part Builder. Use an oak plank for the head and a stick each for the rod and binding. Assemble the three parts at the Assembly Bench.
5. Craft the first manual with paper and a blank pattern. Craft the book by itself to switch volumes.

| [Part Builder · 部件加工台](docs/screenshots/02-part-builder.png) | [Assembly Bench · 装备装配台](docs/screenshots/04-tool-station.png) |
| --- | --- |
| ![Oak parts and material stats](docs/screenshots/02-part-builder.png) | ![Assembling a copper pickaxe](docs/screenshots/04-tool-station.png) |

[Stencil Table](docs/screenshots/01-stencil.png) · [Pattern Chest](docs/screenshots/03-pattern-chest.png) · [Tool Forge](docs/screenshots/05-tool-forge.png) · [Crafting Station](docs/screenshots/06-crafting-station.png) · [Repair and Modify](docs/screenshots/07-upgrade.png)

## 中文入门

在装备装配台做出第一把木镐后，可另取一个木镐头制模。浇入金液做出铸模，再浇铜液得到铜镐头。换下旧镐头后，手柄、绑定件、强化和磨损都会保留。

用空白模板和纸合成铸魂手册第一册。把手册单独放进合成格即可换册。手册、JEI 和 EMI 按当前世界生效的配方显示原料。普通合成在工艺工作台进行，强化与拆除在装备装配台或工具锻造台的「修复与强化」页进行。

[第一把木镐](docs/WORKSHOP.md#第一把木镐) · [基础冶金](docs/WORKSHOP.md#基础冶金) · [材料计算与预设](docs/material-data.md) · [版本记录](CHANGELOG.md)

## Optional add-ons / 可选附属

Each add-on requires the matching core version. Install the same selection on both client and server.

| Add-on | What it adds |
| --- | --- |
| Progression · 成长 | Equipment experience, training and specialization |
| Metallurgy · 冶金 | Refining, steel production, thermal treatment and deep tanks |
| Arsenal · 兵装 | Advanced equipment variants, heavy armor and tower shields |
| Integration · 联结 | Cross-mod materials, energy cells and equipment interactions |
| Engineering · 机械 | Fluid pumping, continuous casting and die pressing |
| Arcana · 奥术 | Astral gold, runes and soul forging |
| Expedition · 远行 | Climbing, gliding and exploration equipment |
| Agriculture · 农艺 | Harvesting and replanting tools with configurable crop rules |

[成长、冶金、兵装、联结](docs/phase7-addons.md) · [机械、奥术、远行、农艺](docs/phase9-addons.md)

## Build

Use JDK 21. The first build downloads the NeoForge toolchain and dependencies. On Windows use `gradlew.bat` instead of `./gradlew`.

```sh
./gradlew build runtimeBundle sdkBundle sourceBundle
```

Individual runtime JARs are in `build/libs/`. The runtime ZIP, developer SDK and source ZIP are in `build/distributions/`. Run `./gradlew runClient` or the **Castbound Client** configuration in IntelliJ IDEA for the development client with all eight add-ons. The separate `qaJar` task is for [disposable server checks](docs/dedicated-checks.md) only.

## Compatibility and development

The original project name was Forgebound. To keep existing worlds working, registry IDs, commands such as `/forgebound`, file names used by data packs and the Java API namespace `dev.forgebound.api.v1` remain unchanged. Remove older builds before upgrading.

[Java SDK and data packs](docs/sdk/README.md) · [Material rules](docs/material-engine.md) · [Example Java add-on](examples/sdk-java-addon) · [Data-only example](examples/sdk-data-pack)

[Release checks and limits](docs/VERIFICATION.md)

## Credits

Original project code is distributed under the [MIT license](LICENSE), credited to Forgebound Contributors. Third-party artwork and adapted material retain their [credits and license terms](THIRD_PARTY_NOTICES.md). See the [asset register](docs/asset-licenses.md). Castbound is independent of the upstream projects and their teams.
