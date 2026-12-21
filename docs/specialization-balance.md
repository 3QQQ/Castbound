# 专精 R4 联动及平衡审查

R5 的材料档位门槛、高档上限、混搭与实际触发的修复及复测见[专精材料矩阵](specialization-material-matrix.md)。本页保留 R4 的原始规则与验收记录。

R6 修正守护与原版无敌帧的冲突，以及落定的靴子羽落词条，详见[实际词条联动验收](specialization-affinity-matrix.md)。

本地 0.1.3 候选版。各表为默认配置与当前包的后台实测样品。经典样例取后台加载的装备成长曲线，其他整合包可调整材料属性、曲线和配方。

## 成长与改选

新选修的精通门槛默认至少 128 点。旧 Focus 的最低门槛仍按 minimumPractice 读取。首次选定、迁移、换件及改选保留实际熟练度点数及装备等级数据。已达到的最高阶段继续用于报价，因此旧试用装备可能在新门槛下显示较低阶段，同时保留原改选费用。

首阶成长费用乘 practiceScale，记为 C。specializationKnee 默认 512。当 C 大于拐点 K，调整值为 2 × √(C × K) − K，其余直接使用 C。最终与两个配置下限取大值并四舍五入。K 设为 0 时使用原始装配成长费用。公式在拐点处连续，一阶斜率为 1，高阶增长逐步放缓。

| 示例首次费用 | 新精通目标 |
| ---: | ---: |
| 16 | 128 |
| 32 | 128 |
| 128 | 128 |
| 252 | 252 |
| 512 | 512 |
| 840 | 800 |
| 1766 | 1390 |
| 10000 | 4013 |
| 100000000 | 452036 |

以下每个代表装备都实际执行了五个阶段的手册报价，首选免费，全熟改选 30 级并带走一半点数，装备经验与已领强化槽保持。动作数为一次主动作获得 1 至 4 点的公式区间，缺少合格动作时可能需要更久。每件装备的实际门槛使用当前预设和材料计算。默认线性四阶为 32 / 64 / 96 / 128 点。

| 专精 | 经典曲线样品 | 线性目标 | 经典目标 | 经典有效动作区间（公式） |
| --- | --- | ---: | ---: | ---: |
| 巧作 | forgebound:alumite_shovel | 128 | 651 | 163–651 |
| 扎根 | forgebound_arsenal:heavy_helmet | 128 | 128 | 32–128 |
| 破甲 | forgebound:alumite_broadsword | 128 | 1327 | 332–1327 |
| 垦种 | forgebound:copper_axe_oak_shovel_mattock | 128 | 306 | 77–306 |
| 滑降 | forgebound:travel_wings | 128 | 128 | 32–128 |
| 投刃 | forgebound:dagger | 128 | 336 | 84–336 |
| 推挡 | forgebound:frying_pan | 128 | 661 | 166–661 |
| 对刺 | forgebound:alumite_broadsword | 128 | 1327 | 332–1327 |
| 脱围 | forgebound_arsenal:heavy_helmet | 128 | 128 | 32–128 |
| 处决 | forgebound:alumite_broadsword | 128 | 1327 | 332–1327 |
| 复植 | forgebound:alumite_hatchet | 128 | 363 | 91–363 |
| 转火 | forgebound:shortbow | 128 | 673 | 169–673 |
| 牧剪 | forgebound:iron_shears | 128 | 906 | 227–906 |
| 狂战 | forgebound:alumite_broadsword | 128 | 1327 | 332–1327 |
| 归集 | forgebound:alumite_pickaxe | 128 | 549 | 138–549 |
| 拒进 | forgebound:frying_pan | 128 | 661 | 166–661 |
| 落定 | forgebound_arsenal:heavy_boots | 128 | 128 | 32–128 |
| 平整 | forgebound:alumite_shovel | 128 | 651 | 163–651 |
| 预装 | forgebound:crossbow | 128 | 940 | 235–940 |
| 突进 | forgebound:alumite_longsword | 128 | 1327 | 332–1327 |
| 远射 | forgebound:shortbow | 128 | 673 | 169–673 |
| 值夜 | forgebound:travel_goggles | 128 | 128 | 32–128 |
| 定样 | forgebound:chisel | 128 | 252 | 63–252 |
| 截击 | forgebound:shortbow | 128 | 673 | 169–673 |
| 留矿 | forgebound:hammer | 128 | 1421 | 356–1421 |
| 采脉 | forgebound:alumite_pickaxe | 128 | 549 | 138–549 |
| 守护 | forgebound:travelers_shield | 128 | 128 | 32–128 |
| 追投 | forgebound:throwing_knife | 128 | 128 | 32–128 |
| 快射 | forgebound:shortbow | 128 | 673 | 169–673 |
| 护阵 | forgebound_arsenal:heavy_chestplate | 128 | 128 | 32–128 |
| 测距 | forgebound:javelin | 128 | 128 | 32–128 |
| 撤步 | forgebound:alumite_longsword | 128 | 1327 | 332–1327 |
| 反击 | forgebound:battlesign | 128 | 336 | 84–336 |
| 轮作 | forgebound_agriculture:harvest_sickle | 128 | 378 | 95–378 |
| 顺垄 | forgebound_agriculture:field_hoe | 128 | 350 | 88–350 |
| 截矢 | forgebound:battlesign | 128 | 336 | 84–336 |
| 选收 | forgebound_agriculture:field_hoe | 128 | 350 | 88–350 |
| 听风 | forgebound_arsenal:heavy_helmet | 128 | 128 | 32–128 |
| 横移 | forgebound_arsenal:heavy_leggings | 128 | 128 | 32–128 |
| 精工 | forgebound:hammer | 128 | 1421 | 356–1421 |
| 潜行 | forgebound:travel_vest | 128 | 128 | 32–128 |
| 登阶 | forgebound:travel_boots | 128 | 128 | 32–128 |
| 剥皮 | forgebound:alumite_hatchet | 128 | 363 | 91–363 |
| 压制 | forgebound:crossbow | 128 | 940 | 235–940 |
| 分阵 | forgebound:alumite_broadsword | 128 | 1327 | 332–1327 |
| 游渡 | forgebound:travel_vest | 128 | 128 | 32–128 |
| 护田 | forgebound:copper_axe_oak_shovel_mattock | 128 | 306 | 77–306 |
| 落台 | forgebound:travel_wings | 128 | 128 | 32–128 |
| 勘查 | forgebound:travel_goggles | 128 | 128 | 32–128 |
| 开沟 | forgebound:hammer | 128 | 1421 | 356–1421 |
| 掘进 | forgebound:alumite_pickaxe | 128 | 549 | 138–549 |
| 涉渡 | forgebound:travel_boots | 128 | 128 | 32–128 |
| 壁垒 | forgebound:battlesign | 128 | 336 | 84–336 |

## 强化和兵装叠加

伤害预算默认 25%，减伤预算默认 15%。此预算针对成长和兵装自己的专精倍率。材料、部件、强化、外部属性与状态的原有计算继续参与最终结果。服务端先求成长请求，再给兵装已经提供的倍率留出空间。例如兵装近战训练 12%，成长处决及反击合计最多增加 1.25 / 1.12 − 1，约 11.61%。减伤按剩余伤害计算预算，兵装减伤 10% 时成长最多再减原剩余伤害的约 5.56%。旧版未迁入新专精的常驻倍率也使用这个预算。

| 后台样品 | 数值 |
| --- | --- |
| 石英强化 + 兵装训练 | 12.325601 |
| 处决在条件成立时 | 13.6256 |
| 同一击再加反击 | 13.6256 |
| 兵装防御 + 扎根，初始承伤 10 | 8.55 |
| 强化后的拉弓要求 | 16 刻 |
| 快射最多提前 | 4 刻 |
| 守护预算测试 | 10 点来袭，队友 8.80，守护者实际损失 1.20 |

掘进连续成功三格后，仅对当前装备、合格岩层和原有位置窗口提供额外挖速。默认精通上限 15%，材料条件可延长转向连续性。红石、原挖速和状态先进行正常计算，专项测试用 10 的事件输入得到 11.5，随后更换无选修的工具测得 10。快射最多提前实际拉弓要求的四分之一，凿刻连作与当前使用时长共用四分之一上限。

守护以持盾者实际损失的生命和吸收生命为分摊上限，其他材料与护甲产生的保护自然影响实际分摊。精通处决击杀后标记一个附近可见的活敌，保持原来击杀后加速的战斗用途。同一刻同一把新选修武器的多次直接命中只计一次专项练习及特殊奖励，等级经验保留现有本体回调规则。

## 材料联动覆盖

53 个路线文件包含 203 项候选，105 个不同 ID。其中 99 个来自先前静态材料绑定审查中的 132 个词条，另有 6 个确切的原强化特性。每项按成品实际词条等级大于零判定，列表第一个有效项被选中。不同配装可能命中不同词条，增加的效果仍只发生一次。测试逐项检查匹配、零等级、多个同时具备以及真实石缚材料的转向连续性。

| 路线 | 配置文件名 | 候选词条 ID，均属于 forgebound 命名空间 |
| --- | --- | --- |
| 掘进 | `tunnel` | `cobalt_momentum`、`stonebound`、`precipitate`、`brass_moderate`、`redstone_link`、`undergarden_forgotten_mining`、`aridiculous`、`heat_resist` |
| 采脉 | `prospect` | `magnetic`、`chrysophilite`、`twilit`、`starlight` |
| 精工 | `sort` | `petramor`、`reinforced`、`dense_wear`、`inverted_endurance`、`transcendent` |
| 归集 | `gather` | `magnetic`、`essence`、`established`、`experienced`、`fiery_smelting` |
| 复植 | `fell` | `deciduous`、`ecological`、`preserved`、`steeleaf_refill` |
| 处决 | `execute` | `insatiable`、`coldblooded`、`hellish`、`undergarden_forgotten_edge`、`holy`、`fire` |
| 破甲 | `breach` | `knightmetal_valiant`、`sharp`、`conductive`、`undergarden_utherium` |
| 狂战 | `frenzy` | `jagged`、`insatiable`、`splintering`、`fractured`、`flamestance` |
| 远射 | `marksman` | `keen`、`woodwind`、`crystalbound`、`quantum`、`crystal`、`splitting` |
| 截击 | `pin` | `spiny`、`spiny_throw`、`fins_ammo`、`upgrade_fins`、`frost`、`toxic` |
| 扎根 | `brace` | `stalwart`、`shulker_crouch`、`dense`、`blast_protection`、`corrosion_resist`、`frostshield` |
| 脱围 | `escape` | `entwined`、`lightweight`、`slimey` |
| 壁垒 | `wall` | `cactus_spikes`、`reinforced`、`spiky`、`warded` |
| 反击 | `riposte` | `twilight_stalwart`、`cactus_spikes`、`consecrated` |
| 守护 | `protect` | `reinforced`、`tanned`、`tempered_protection`、`transcendent` |
| 顺垄 | `row` | `reinforced`、`ecological`、`ductile` |
| 选收 | `select` | `ecological`、`tanned`、`preserved` |
| 轮作 | `rotate` | `ecological`、`essence`、`preserved` |
| 垦种 | `cultivate` | `ecological`、`tanned`、`ductile`、`solar_powered` |
| 牧剪 | `flock` | `reinforced`、`lightweight`、`tanned` |
| 巧作 | `artisan` | `reinforced`、`ductile`、`cheapskate`、`resin_patch`、`steeleaf_refill` |
| 分阵 | `sweep` | `prickly`、`splintering`、`spiky` |
| 突进 | `lunge` | `lightweight`、`aether`、`charged` |
| 撤步 | `retreat` | `jagged`、`soft`、`lightweight` |
| 拒进 | `intercept` | `heavy`、`spike`、`neutronium_punt` |
| 对刺 | `duel` | `knightmetal_valiant`、`crude`、`sharp`、`crystal`、`void_sapping` |
| 推挡 | `drive` | `dense`、`heavy`、`neutronium_punt`、`bedrockium_weight` |
| 快射 | `quickdraw` | `unburdened`、`entangled_bowstring`、`woodwind` |
| 测距 | `rangefinder` | `woodwind`、`keen`、`crystalbound` |
| 追投 | `pursuit` | `spiny_throw`、`splintering`、`spike` |
| 转火 | `flank` | `keen`、`erratic`、`crystalbound` |
| 听风 | `sentry` | `warded`、`blast_protection`、`luminous` |
| 护阵 | `rally` | `stalwart`、`twilight_stalwart`、`consecrated` |
| 横移 | `sidestep` | `entwined`、`lightweight`、`slimey` |
| 落定 | `landing` | `skyfall`、`upgrade_feather_fall`、`slimey` |
| 截矢 | `screening` | `enderclearance`、`spiky`、`cactus_spikes`、`enderference` |
| 开沟 | `trench` | `dense_wear`、`stonebound`、`duritos_wear` |
| 留矿 | `preserve` | `petramor`、`reinforced`、`ecological` |
| 勘查 | `trail` | `upgrade_traveler_night_vision`、`starlight`、`luminous` |
| 值夜 | `nightwatch` | `upgrade_traveler_night_vision`、`luminous`、`starlight` |
| 潜行 | `stealth` | `upgrade_traveler_stealth`、`entwined`、`dark` |
| 游渡 | `swimmer` | `upgrade_traveler_dodge`、`turtles_grace`、`aqua`、`aquadynamic` |
| 滑降 | `descent` | `upgrade_feather_fall`、`skyfall`、`lightweight` |
| 落台 | `touchdown` | `upgrade_double_jump`、`skyfall`、`slimey` |
| 涉渡 | `wading` | `upgrade_waterwalk`、`turtles_grace`、`neptunium_water_powered`、`aqua`、`corrosion_resist` |
| 登阶 | `stepper` | `upgrade_double_jump`、`lightweight`、`entwined`、`solar_powered` |
| 平整 | `leveling` | `dense_wear`、`reinforced`、`ductile` |
| 护田 | `tending` | `ecological`、`reinforced`、`preserved` |
| 剥皮 | `stripwood` | `reinforced`、`deciduous`、`ecological` |
| 定样 | `pattern` | `ductile`、`reinforced`、`cheap`、`entangled` |
| 投刃 | `drawknife` | `jagged`、`spiny_throw`、`crude` |
| 压制 | `suppress` | `entangled_bowstring`、`spiny`、`frost`、`upgrade_freezing`、`dragonbreath`、`fuse`、`splitting` |
| 预装 | `loadout` | `entangled_bowstring`、`woodwind`、`spiny` |

其余 33 个材料词条经过职责核对。下表反映它们在现有材料、强化和装备系统中的职责，专精直接使用这些已生效的行为结果。若以后提供明确的成功事件与对应专精操作，再选择合适的关联。

| 现有职责 | 材料词条 | 处理口径 |
| --- | --- | --- |
| 静态属性 | 奥术 (`arcane`)、终极 (`ultimate`)、软弱 (`weak`) | 继续使用原材料属性与负面限制，由材料引擎独立结算。 |
| 修理与供料 | 培根维修 (`bacon_repair`)、丝线 (`stringy`)、虚空再生 (`void_regeneration`) | 修理付款和持久化资源余额维持原机制。 |
| 特殊生成 | 黏滑（蓝） (`classic_slimy_blue`)、黏滑（蓝） (`classic_slimy_blue_mining`)、黏滑（绿） (`classic_slimy_green`)、黏滑（绿） (`classic_slimy_green_mining`) | 使用原词条独立控制史莱姆生成。 |
| 槽与附魔 | 附魔增强 (`enchantment_bonus`)、无尽强化 (`infinity_slots`)、魔力可塑 (`magically_modifiable`)、可书写 (`paper_writable`)、改良 (`rose_gold_slots`)、神秘 (`thaumic`) | 强化槽、附魔与既有部件收益继续归原系统。 |
| 储能与资源 | 通量扩容 (`energize`)、硅岩 (`naquadah`)、动能充能 (`osmium_kinetic`)、黏液生长 (`overgrowth`)、黏液覆层 (`overslime`)、绝缘 (`resin_insulation`) | 必须由实际能量、护层或储量接口结算，当前不作为免费专精收益。 |
| 产物与收集 | 无尽采收 (`infinity_yield`)、美味 (`tasty`) | 沿用原掉落产物流程，避免重复投掷资源与食物。 |
| 特殊库存与绑定 | 可食 (`pig_iron_edible`)、回收 (`reclaim`)、开胃 (`savory`)、可口 (`scrumptious`)、贝肉 (`shell_gut`)、潜影盒 (`shulker_box`)、灵魂绑定 (`soulbound`) | 沿用物品归属、库存、食物与免疫规则。 |
| 状态与反应 | 辐射 (`radioactive`)、反应堆废料 (`reactor_waste`) | 危险副作用保留材料自身结算。 |

## 配置

```toml
[focus]
specializationMinimum = 128
specializationKnee = 512
specializationOffenseBudget = 25.0
specializationDefenseBudget = 15.0
```

原经验曲线、最低熟练度、倍率、改选价及保留比例继续使用已有配置。联动配置路径为 data/forgebound_progression/forgebound/focus_links/<路线>.json。自定义资源覆盖同 ID 文件，空列表停用对应联动。

后台自定义样例设精通下限 48、取消费用压缩、保留 75%、总伤害倍率预算 20%，实际改选保留 36 点，1766 的首阶费用原值保留，兵装与成长总倍率 1.20。另验证数据包覆盖普通镐仅提供 gather，实际铁材料的强化词条作为自定义联动。

验收覆盖候选匹配条件、代表装备的全部阶段报价、真实行为的关键边界与关键叠加结算。运行时来自指定后台样品，长期生存节奏、整合包的不同材质组合及客户端表现由后续试玩检验。
