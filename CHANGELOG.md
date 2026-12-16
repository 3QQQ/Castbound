# Castbound 0.1.2

**Upgrade the core and any installed Progression and Metallurgy add-ons together.** Back up the world and remove the previous Castbound JARs on both client and server before installing this set.

- Arsenal, Integration, Engineering, Arcana, Expedition and Agriculture now ship in the core. A full install uses three JARs. Installing the six old standalone files alongside this core will prevent startup.
- Existing equipment, blocks, recipes and saved components keep their IDs. For pack scripts, check the relevant registry entry instead of looking for the former six mods.
- The workshop notes link to each of the six features, with examples for training, charging, runes, surveying and harvesting.
- Progression and Metallurgy 0.1.2 require Castbound 0.1.0 or newer. Both have independent versions and no upper bound on the core version. [Upgrade guide](docs/INSTALL.md)

**请先备份存档，移出旧文件，客户端与服务端同步更新。** 兵装、联结、机械、奥术、远行、农艺已随本体提供，切勿再装六个旧独立包。使用成长或冶金 0.1.0、0.1.1 的玩家，这次需更新已装的附属。新版成长、冶金独立编号，依赖本体 0.1.0 起，不限本体版本上限。全套由九个文件减至三个。

物品、方块、配方和存档数据沿用原 ID。整合包脚本请按实际注册条目判断功能是否存在。《工匠札记》补充专精、通量、符文、测绘和收割用法，并可查阅连续铸造配方。

# Castbound 0.1.1

**Upgrade all installed add-ons before replacing the 0.1.0 core.** The 0.1.1 add-ons accept Castbound 0.1.0 or 0.1.1. The older 0.1.0 add-ons require the old core. Keep one JAR per module and the same selection on both sides. Old saves keep their item and block IDs.

- **Core** — Connect a comparator to a casting table or basin. Only cooled products generate a signal. Taking the last item clears it.
- **Progression** — Sneak and use the training manual to check XP remaining, practice and the next focus without resetting progress.
- **Metallurgy** — Read finished stock in a high oven or refining furnace with a comparator. Fuel and unfinished batches do not count.
- **Arsenal** — Sneak and use a Field Manual to preview a specialization and its effect. Checking trained gear costs no additional manual.
- **Integration** — Sneak to preview a material trait or charge a cell with up to four redstone per use. Each dose needs room for 250 FE.
- **Engineering** — Comparators read output slots on presses, collectors and continuous casting machines. A metering pump reports its fluid buffer.
- **Arcana** — Use a Soul Forge with Mana Dust in your main hand and inscribed gear in your off hand to load several doses. Reverse hands for one dose. Only whole doses fit.
- **Expedition** — The Survey Compass gives eight-way bearings, vertical distance and an arrival notice within the marked dimension.
- **Agriculture** — After four successful harvests, sneak with a field hoe for a three-block row along your facing. The sickle keeps its 3×3 area. Both report successful harvests.

## 升级须知

**旧附属只接受 0.1.0 本体。请先更新已装附属，再换本体，或一次替换全套。** 新版八个附属可分别配合本体 0.1.0 或 0.1.1。客户端和服务端的组合保持一致，每个模块只留一个 JAR，旧档不用改注册 ID。

- **本体** — 比较器可以读取浇铸台和浇铸盆的成品。冷却完成才有信号，收走成品后归零。
- **成长、兵装** — 持对应手册潜行右键，可先查升级差额和专精熟练度，或预览训练效果。预览不切换专精，也不消耗手册。
- **冶金、机械** — 比较器可读取高炉、精炼炉、锻压机、浇铸收集器和连续铸造控制器的成品槽。定量泵报告暂存液量。
- **联结** — 材料识别仪潜行右键可预览特性。通量电池潜行充电每次最多用四份红石，容量不足时不浪费红石。
- **奥术** — 在灵魂锻炉旁，主手持魔力粉、副手持已刻印的装备可批量充能。交换双手仍能每次只用一份。
- **远行** — 测绘罗盘显示八方位、高差和抵达提示。跨维度只显示标记坐标。
- **农艺** — 田锄成功收获四次后，潜行右键沿朝向收一行三格。收割镰仍可收割 3×3，两种工具都能显示实际收获数。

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
