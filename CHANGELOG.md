# Castbound 0.1.0

First public release for Minecraft Java 1.21.1 and NeoForge 21.1.x.

- Cut a pattern once, then choose the unlocked part shape at the builder. Metal casting uses reusable casts.
- Assemble and maintain tools, weapons and protective gear. Modifier recipes accept grouped or separate payments and explain battery limits.
- Melt stock, alloy liquids, cast parts and automate production with optional machines.
- Customize material properties, recipes, part restrictions and traits. Unit-cost details run in the background.
- Eight optional add-ons and API 1.5 support independent extensions. The Java API can query slot-specific material contributions and active heating and pressing routes.

### Upgrade notes

Replace previous Forgebound development JARs. Registry IDs, player data, commands, configuration paths and the Java package remain compatible. Keep a backup before opening an existing world.

### 首个正式版

- 工位支持解锁模板、装配、换件、维修、强化和拆除。电池不适配时会说明容量及耐久要求。
- 提供材料引擎、分册手册、熔融、合金、浇铸，以及八个可选附属。材料明细支持后台查询。
- 沿用原有 `forgebound` 注册 ID。升级前备份世界并替换旧版文件。
- 大型整合包首次加载和资源重载可能短时停顿。不同整合包的可用材料和造价以实际加载的数据为准。
