# Castbound 0.1.3

Core 0.1.3 and Progression 0.1.3 are updated. Metallurgy 0.1.2 remains compatible. Back up the world before changing versions and use the same modules on both sides.

## Progression

- Choose from 53 specialization paths for eligible tools, melee and ranged weapons, shields, armor, farming and travel equipment. The training manual shows four stages, their effects, material affinities and the price of changing paths.
- The default elected mastery target starts at 128 practice. The equipped materials' acquisition tiers raise the floor by 25% per effective tier. The equipment growth curve can raise the target further, with square-root compression above 512 and a configurable ceiling of 4096.
- Four stages unlock at 25%, 50%, 75% and 100% of the target. The maximum practice per matching action defaults to four points. Changing an elected path costs 3, 5, 10, 20 or 30 player levels depending on the highest attained stage; by default half of the practice is retained, rounded up.
- Configure mastery costs, stage rewards, switch prices, practice retention and combined training bonuses in the server configuration. Data packs can replace route options and affinity lists. Existing equipment XP, earned modifier slots, parts, wear and upgrades are carried forward, and the first elected path inherits previously earned practice.
- The specialization layer includes conditional work, combat and movement actions. Growth and Arsenal share configurable offensive and defensive budgets. Core material traits and existing upgrades keep their own effects.

## Core

- Farm tools use the common compatible accessory catalog while preserving their dedicated heads. Treated wood supports tough handles and bindings. Compatible high-tier alloys can also make shield cores.
- Throwing a cactus dagger applies its actual projectile properties and self-damage. Quickdraw and loadout use the affinity snapshot of the gear and ammunition that were fired.
- Leather shield faces receive their actual leather trait. Guard sharing respects the intended paid cooldown and damage limit; landing uses the feather-falling upgrade for boots.
- Reviewed material and upgrade eligibility across 180 configured specialization associations. Fixed travel-equipment slot conflicts and use existing paid upgrades for appropriate travel paths, including optional Aquaculture integration. Custom data packs retain their authority.

## 铸魂 0.1.3

- 成长加入 53 条可选路线和四阶段专精，涵盖采掘、近战、远程、防御、农艺与旅行装备。训练手册提供选修、阶段效果、材料联动和改选预览。
- 默认精通最低 128 点。培养门槛随实际部件造价档位及装备成长曲线调整，默认压缩拐点 512、上限 4096。单次有效动作最多获得 4 点熟练度。
- 改选默认根据最高达到的阶段花费 3、5、10、20 或 30 级玩家经验，按 50% 向上取整保留熟练度。装备原有经验、部件、强化槽、强化和磨损照常保存。
- 支持服务端配置与数据包自定义。成长及兵装共用攻防专精倍率预算，材料与强化沿用实际装备效果。
- 修复农艺部件匹配、木质坚韧部件、高阶盾芯、仙人掌匕首投掷、弹药词条联动、皮革盾面、守护冷却和旅行装备强化槽位问题。当前 180 项默认关联均有累计实际样品验收记录。
- 本体与成长更新为 0.1.3，冶金 0.1.2 可继续使用。详情见[安装指南](docs/INSTALL.md)、[专精训练指南](docs/specializations.md)及[后台验收记录](docs/VERIFICATION.md)。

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
