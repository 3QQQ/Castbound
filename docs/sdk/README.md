# Castbound SDK 1.5.0

Castbound API v1 面向 Minecraft 1.21.1、NeoForge 21.1.264 和 Java 21。SDK 公开面以 `forgebound-api-1.5.0.jar` 内的 `dev.forgebound.api.v1` 公共类型为准。本体提供同一 API 的运行时实现。主版本内保留已发布的类型及方法语义，新增能力走次版本，不兼容修改走新的主版本及包名。

## 0.1.2 的模组与注册 ID

兵装、联结、机械、奥术、远行和农艺由 `forgebound` 注册，仍使用 `forgebound_arsenal`、`forgebound_integration`、`forgebound_engineering`、`forgebound_arcana`、`forgebound_expedition`、`forgebound_agriculture` 命名空间。Java 附属可查 `ForgeboundApi.workshopNamespaces()`，或查询目标注册表。脚本和数据包若曾按这六个独立模组 ID 判断是否加载，请改用目标物品或方块存在性条件。要求新版才可用的依赖可声明 `forgebound` 版本下限为 0.1.2。旧数据包的文件路径和覆盖键都保留。成长和冶金仍是独立模组。

## 独立 Java 附属

解压 SDK 后，`repository/` 提供本版的 Maven 依赖，`examples/java-addon/` 是带 Gradle Wrapper 的独立工程。在工程目录运行 `gradlew.bat build` 或 `./gradlew build`。生产 JAR 位于该工程的 `build/libs/`。依赖声明使用 `compileOnly "dev.forgebound:forgebound-api:1.5.0"`。如果仓库移到了别处，可传 `-PforgeboundSdkRepo=<本地仓库路径>`。

实例的 `mods/` 放入同版 Castbound 本体 JAR 和附属 JAR。示例的 `neoforge.mods.toml` 声明对本体的依赖。附属入口用 `ForgeboundApi.requireCompatible(1, 1)` 检查运行时版本。源码仓库也可以先构建本地 Maven 仓库，再用 `gradlew.bat -p examples/sdk-java-addon build` 构建同一个独立工程。[Gradle Maven Publish](https://docs.gradle.org/current/userguide/publishing_maven.html) · [NeoForge 1.21.1 事件生命周期](https://docs.neoforged.net/docs/1.21.1/concepts/events/)

示例提供勘测铜、勘测镐头和勘测镐。用本体铜镐头和紫水晶碎片合成勘测镐头，再与工具杆、绑定件装配。Java 注册的 `survey` 特性由数据包绑定到勘测铜。镐挖掘适用方块时施加 80 刻急迫 I，直接近战命中存活目标时施加 60 刻发光。示例还注册了紫水晶部件图标和铜原料标签映射。`/forgebound_sdk_sample` 可查当前预设和实际镐头耐久。

## 公开接口

| 接口 | v1.5 提供的行为 |
| --- | --- |
| Element | `catalog.elements()` 和 `element(symbol)` 读取元素身份、原子量及代表性同位素 |
| Material | 按 ID 查看类别、状态、继承、标称质量分数和有效观测 |
| Property | 查询单位、分组和范围，观测保留证据、条件、出处和来源定位 |
| Part | 列部件定义、构造新部件堆栈，按活动预设与权限谓词取得计算和细项贡献 |
| Equipment | 查看实际安装部件、磨损和破损，读取装配类型、工位和有序槽位 |
| Trait | 注册具名 Java 特性，用数据包绑定材料。按器型、槽位和部件查询词条，接收实际采掘掉落和直接近战命中回调 |
| Modifier | 查看实际强化等级、投入进度及可用槽数，强化准入继续由正常工位规则判定 |
| PartProcessing | 用 `forming(level)` 读取实际可用的部件加工路线、模板、用量、结果和副产物 |
| Metallurgy | 查询实际启用的熔融、浇铸、合金和通用工位生成配方，按物品与温度匹配熔融配方 |
| MachineProcess | 用 `machineProcesses(level)` 查询当前可用的高炉、精炼炉和机械锻压路线，包含工位、原料备选、保留的模具、产物、时长与温区 |
| Progression | 读取已安装的成长数据提供者。各提供者用自己的 ID 注册 |
| EquipmentListener | 注册与材料无关的装备玩法。可读取实际采掘、近战、射击、投射物命中、防御和维修的上下文。`afterShieldBlock` 在防御确认后触发，`ShieldBlock.source()` 可读取实际伤害来源 |
| EquipmentInformation | 用 `registerEquipmentInformation` 注册物品提示和工位可共用的实时信息，以及以物品或装备定义 ID 查找的工匠百科说明 |
| Workshop Content | 用 `registerWorkshopContent(namespace, order)` 将附属物品和配方加入创造栏与工匠百科 |
| Render | 以部件 ID 注册图集精灵，现有模型资源包映射优先 |
| Integration | 注册物品标签到已知材料的映射并查询所有候选。返回多个候选时由调用者处理冲突 |

在模组初始化时注册扩展，注册 ID 使用附属命名空间。重复 ID 会报错。服务端的数据查询和玩法回调在游戏主线程使用。按当前世界取 `ForgeboundApi.catalog(level)`，快照含版本 UUID。成功重载数据后，重新取快照可看到新的数据和预设。返回的集合是只读副本，`partStack` 返回调用者持有的新堆栈。特性回调按 ID 排序，同一件装备中同 ID 每个动作触发一次。回调提供实际操作上下文，资源消耗与装备存档仍由本体处理。

显示接口需要 `requireCompatible(1, 3)`。`describe(stack)` 可在客户端调用，适合从物品堆栈读取成长、充能或专精。`reference(id)` 用于服务端编写手册，按装备定义 ID 或普通物品 ID 返回可翻译的用法说明。对不适用的物品返回空列表。两个方法应只读取数据。

## 纯数据包附属

将 `examples/forgebound-data-example-1.5.0.zip` 放入世界的 `datapacks/`。解锁铲头图案后，在部件加工台选图案，用赤陶制作陶瓷铲头，再加工具杆装配陶瓷铲。示例使用作者设定的基准，条目标注为游戏数据。它演示材料、部件模型、部件、装备、配方和百科获取途径。

### 按槽位查询材料词条

API 1.5 新增 `Catalog.partTraits(assemblyId, slot, partId)`。装配定义和部件都按 ID 传入，槽号从 0 开始。同一服务端数据版本可重复取用目录。数据包重载后应重新调用 `catalog(level)`。保存在附属里的旧快照继续反映旧规则。

```java
var catalog = ForgeboundApi.catalog(level);
var head = ResourceLocation.parse("forgebound:copper_pickaxe_head");
var pick = ResourceLocation.parse("forgebound:modular_pickaxe");
var contributions = catalog.partTraits(pick, 0, head);
```

部件不适配、槽位超出范围或 ID 不存在时返回 `Optional.empty()`。适配但没有材料词条时，返回包含空映射的 Optional。结果包含物性推导、材料自定义绑定和复合弩箭芯的贡献。用 `catalog.evaluate` 另查玩家进度限制，用 `ForgeboundApi.traitLevels(level, stack)` 读取包含强化的成品效果。`catalog.traits(materialId)` 保留原先的材料绑定查询含义。

### 查询加热和锻压工艺

`ForgeboundApi.machineProcesses(level)` 自 1.5 提供，使用与工匠手册和 JEI／EMI 相同的生效配方。仅安装本体时返回空列表。运行环境支持检查可用 `ForgeboundApi.version().supports(1, 5)`，需要强制依赖新接口时可用 `requireCompatible(1, 5)`。

```java
var furnace = ResourceLocation.parse("forgebound_metallurgy:refining_furnace");
var operations = ForgeboundApi.machineProcesses(level).stream()
        .filter(route -> route.stations().contains(furnace))
        .toList();
```

同一配方按工位和模具组合拆分成实际可用的路线。`recipe()` 是原始配方 ID，`variant()` 是用于匹配查看器的路线 ID。`stock()` 与 `retained()` 分别列出原料备选和可保留的模具备选，每组选一种并按 `count()` 投入，空模具组表示无需模具。高炉与精炼炉共用的路线在 `stations()` 中同时列出两个工位。温度单位为摄氏度，`ticks()` 为加工刻数，`heat().flatMap(ForgeboundApi.HeatRange::coolTo)` 表示需另行完成的炉冷目标。`singleBatchTransfer()` 为真时，增加原料数量可能选中另一条配方，应按单批转移。

| 数据 | 路径 |
| --- | --- |
| 材料、属性、部件模型 | `data/<命名空间>/forgebound/{materials,properties,part_models}/` |
| 部件与装备 | `data/<命名空间>/forgebound/{tool_parts,tool_definitions}/` |
| 预设与数值覆盖 | `data/<命名空间>/forgebound/{presets,global_overrides,overrides}/` |
| 材料的 Java 特性绑定 | `data/<命名空间>/forgebound/material_traits/` |
| 有对应原料时启用的材料组 | `data/<命名空间>/forgebound/material_trait_groups/` |
| 根据行动条件修正伤害和采掘速度，或在成功命中后触发效果 | `data/<命名空间>/forgebound/material_trait_effects/` |
| 词条的耐久、采掘、伤害、攻速和维修加成 | `data/<命名空间>/forgebound/trait_stat_modifiers/` |
| 可安装强化与词条等级 | `data/<命名空间>/forgebound/trait_upgrades/` |
| 通用部件模板 | `data/<命名空间>/forgebound/workshop_profiles/` |
| 部件、弩箭芯与盾牌铸造 | `data/<命名空间>/forgebound/{part_casting,bolt_casting,shield_casting}/` |
| 凿子方块转换 | `data/<命名空间>/forgebound/chiseling/` |
| 百科获取途径 | `data/<命名空间>/forgebound/guide_acquisition/` |
| 机器配方的造价格式 | `data/<序列化器命名空间>/forgebound/acquisition_recipe_types/<序列化器路径>.json` |
| 无配方序列化器的世界转化及概率来源 | `data/<产物命名空间>/forgebound/acquisition_world_conversions/<产物路径>.json` |
| 由采掘事件按工具标签发放掉落的矿床 | `data/<命名空间>/forgebound/acquisition_tagged_harvest/<名称>.json` |
| 雷击转化与晶芽生长 | `data/<命名空间>/forgebound/acquisition_budding_crystals/<名称>.json` |
| 种植树木和木材获取 | `data/<命名空间>/forgebound/acquisition_planted_trees/<名称>.json` |
| 多种机器共用的造价格式 | `data/<命名空间>/forgebound/acquisition_recipe_groups/<名称>.json` |
| Minecraft 及本体配方 | `data/<命名空间>/recipe/` |

`acquisition_world_conversions` 用产物 ID 对应文件名。用 `consumed` 登记每次消耗的物品，用 `retained` 登记可重复使用的设备。 `minimum` 和 `expected` 分别填写单次最低产量和期望产量。`dimension` 和 `living_source` 用于核查维度和自然生物来源，`condition` 记录原模组的实际触发条件。整合包可用同 ID 的 `enabled: false` 撤下默认来源。[字段结构](../../sdk/schemas/acquisition_world_conversions.schema.json)

`acquisition_generated_ores` 读取当前世界生成和掉落表。先检查 `tool` 的开采资格，再按 `fallback_tools` 的顺序选择可用工具。工具作为可重复使用的投入计入造价，整合包修改的开采资格随重载生效。[字段结构](../../sdk/schemas/acquisition_generated_ores.schema.json)

`acquisition_tagged_harvest` 读取当前世界生成和已生效的工具标签。矿床的 `working_block` 可指定显形后实际采掘的方块。`modes` 按顺序匹配工具，登记无时运时的最低与期望掉落，以及可选的精准采集结果。世界转化可按当前维度和实体标签核查自然生物来源，可用 `retained_fluids` 登记重复使用的流体，以及用 `harvest` 读取最后一步的生效掉落表。[采掘字段结构](../../sdk/schemas/acquisition_tagged_harvest.schema.json) · [世界转化字段结构](../../sdk/schemas/acquisition_world_conversions.schema.json)

`acquisition_budding_crystals` 核查指定维度中可降雷的生物群系、母体来源和随机刻。它将雷击转化与晶芽收获分别计价，读取当前掉落表，并保留可持续生长的母体。基础造价表的 `quote_aliases` 可为缺少本地生产链的旧材料沿用已报价的等价材料。`production_first` 先核算指定材料的完整生产链，基础档位用于无法证明生产链的情况。材料作者的显式造价优先。[晶芽字段结构](../../sdk/schemas/acquisition_budding_crystals.schema.json)

`acquisition_planted_trees` 用注册的直干树木特征、当前掉落表和树床投入核算木材。`supplies_from_advancement` 可指定通过奖励函数发放初始树苗、土块的进度，两者用于建立可持续使用的树床。[树木字段结构](../../sdk/schemas/acquisition_planted_trees.schema.json)

材料组使用 `materials` 和 `bindings`。单个材料的明确绑定优先。需要完全接管一个材料时，在 `material_traits` 为它设置 `custom: true`，可用空 `bindings` 清除默认和推断。数值文件的资源 ID 对应词条 ID，`stats` 内的 `durability`、`mining_speed`、`attack_damage`、`attack_speed` 和 `repair_yield` 使用比例，例如 `0.05` 表示每级增加 5%。可用 `level_cap` 限制结算等级，用 `excluded_presets` 指定不启用的预设。[材料组结构](../../sdk/schemas/material_trait_groups.schema.json) · [数值结构](../../sdk/schemas/trait_stat_modifiers.schema.json)

材料组的可选字段 `presets` 可指定适用预设。`excluded_presets` 中的预设始终排除。

单条部件绑定也可用 `presets` 和 `excluded_presets` 挑选预设，包括单材料、材料组和属性推断里的绑定。

通过专用加工配方提供部件的材料，可以使用 `requires_material_input: false`。词条仍按已加载的材料 ID 和部件规则启用，也仍由自定义材料绑定优先覆盖。

纯数据包可以直接声明一个有行为的词条。例如在 `data/example/forgebound/material_trait_effects/deep_cutter.json` 中写入下面的定义，再在材料的 `bindings` 中加入 `{"trait":"example:deep_cutter","roles":["head"]}`，便可在对应镐头和成品上看到生效条件和倍率。

```json
{"action":"mining","when":"below_zero","amount":0.2,"level_cap":1}
```

`damage`、`mining` 使用加成比例，`heal` 使用生命点数，`status`、`ignite` 和 `freeze` 使用 `duration_ticks`。状态效果需要指定注册的 `effect`。成功命中的规则可设置 0 到 1 的 `chance`。同一材料多个部件先按绑定规则合并等级。投射物冻结发射时的条件、规则和等级，命中时才判定概率。替换相同资源 ID 可改变行为，数据效果优先于同 ID 的本体 Java 触发。独立的 `trait_stat_modifiers` 数值声明仍可与触发效果并用。新增的 `held_movement`、`worn_jump`、`equipment_performance` 分别控制持握移速、穿戴跳跃和防护或远程性能。[效果字段](../../sdk/schemas/material_trait_effects.schema.json)

可安装强化用 `traits` 引用已经注册的词条，数值表示每个强化等级授予的词条等级。`targets` 声明适用装备，省略时适用于有对应效果的装备。`max_level` 控制可安装等级，每次支付一个共用强化槽。配方使用 `forgebound:classic_modifier`，在 `modifier` 写入强化定义的完整 ID，例如 `example:deep_cutter`。装备的 `classic_modifiers.trait_upgrades` 可配置允许的额外强化。修改同 ID 的定义或词条会更新已有装备的效果，`enabled: false` 可暂停该强化的安装及触发。[强化定义](../../sdk/schemas/trait_upgrades.schema.json) · [强化配方](../../sdk/schemas/classic_modifier.schema.json)

经典强化配方可用 `required_upgrade` 限定装备须装有指定强化才匹配。用料相同时，同一优先级先匹配已满足前置的配方，更高优先级的数据包仍可覆盖付款方式。

进度强化按每份耗材当前生效的 `units` 累加。同一强化的进度配方可以混用具备相同副产物的原料。若某份原料由更高优先级的其他强化、固定付款或不同副产物的配方占用，工位会提示冲突并保留原料。用 `ingredients` 声明的多材料强化按整套配方匹配。超过本级容量时，工位和配方查看器会显示剩余点数和投入的点数。

固定强化配方可以把相同原料或相同替代原料组选项合并计数。百科、JEI 和 EMI 共用生效配方的数量。整组原料不足时，如果分格投入仍会命中同一配方，JEI 和 EMI 会使用可用的分格布局。两种布局均按实际材料和数据包优先级结算。

同一强化配方有多套生效用料时，百科从该配方页链接到各套投料图以及该强化的其他生效配方。将装备放入装配台或工具锻造台「修复与强化」页的中央格后，JEI 和 EMI 按当前生效配方将耗材放入周围的格子。

受损装备遇到存在维修用途的强化耗材时，快捷填料会按整套用料保留可实际完成强化的组合。只有维修组合可用时，查看器提示先修复装备。修好后，同一配方可继续用原来的替代材料。

带供体的加强、凸印和护甲饰面会按当前装备筛选配方查看器列出的部件。加强的工具头须提高采掘等级，凸印需要能转移词条的同类部件，护甲饰面需要与当前饰面不同的材料。

工位会把物品栏、可供快捷填料的联动箱子和已经放入工位的合格部件补入供体候选。同一用料组合仍由当前生效的配方判定，配方查看器和手册继续使用代表性部件示意。

实物强化也从这些槽位寻找满足储存物品条件的真实物品。带名称、附魔、药水或其他组件的物品可以作为候选，装入时保留实际支付物品的组件。

供体或实物只能和部分辅料完成当前强化时，快捷填料会按组合匹配。被高优先级配方占用的组合按该配方结算，其余能完成所选强化的组合仍可快捷填料。

带镶嵌件的固定配方可用 `"store_ingredient": {"index": 1}` 保存 `ingredients` 的第二项。该物品独占一格并扣除一件，可用物品组件条件匹配，其他相同的普通耗材仍可合并。单料配方可继续写 `"store_ingredient": true`。装备提示和工位检查会显示实际存入的物品。移除最后一级强化时，已保存的原件会随组件一起返还。

整合包停用镶嵌强化或装备损坏时，装备提示和工位将该镶嵌件标为暂停。原件及其剩余资源会留在已付记录中，可在恢复条件后继续使用，也可从工位取出。

工位会区分缺料和混入不兼容的材料。已投入的材料能明确对应一个缺料方案时，工位按当前数据包列出缺项。取出成品前，工位会显示这次实际扣除的材料份数。

装配台和工具锻造台的「修复与强化」页也处理 `forgebound:remove_upgrade`。放入移除配方的耗材后，可在产物槽下选择要移除的一级强化。目标选择、槽位返还和副产物由服务端按当前配方和装备支付记录决定。

安装、升阶和移除的产物预览会列出剩余共用槽的增减，以及专用槽容量、占用和释放的变化。切换需重算槽位的变体时，新强化只能使用换完后仍存在的专用槽。

直接合成的旅行者护具从 `data/forgebound/forgebound/traveler_armor/<物品路径>.json` 读取工位规则。`classic_modifiers` 使用工具的槽位和强化配置，`repair_stock` 接受原料或标签。覆盖同 ID 可调整工位适用范围和维修材料。

`data/<命名空间>/forgebound/equipment_traits/<装备定义路径>.json` 为装备添加自带词条。`traits` 的键为词条 ID，值为等级。双重来源的自带词条与材料词条取最高等级，已装强化另行参与计算。覆盖同 ID 的文件或使用空 `traits` 可替换或清除这部分能力。护目镜的 `helmet_zoom` 使用现有头盔交互按键，`ground_jump` 为着地起跳增加向上速度，单位为每刻格数。 [装备自带词条格式](../../sdk/schemas/equipment_traits.schema.json)

`data/<命名空间>/forgebound/enchanting_stock_infusions/<路径>.json` 配置附魔材料的制备方式。玩家持 `input` 右击当前附魔力达到 `minimum_power` 的方块时，消耗一件原料和 `levels` 级经验，产出 `result`。同种原料按有效数据包优先级选择，`enabled: false` 可停用该路线。强化配方仍按自己的原料定义工作，百科和配方查看器会列出其原料当前可用的制备方式。 [制备规则格式](../../sdk/schemas/enchanting_stock_infusions.schema.json)

`part_slots` 可用 `equipped.maintenance.parts_per_slot` 按匹配部件分组，不足一组选入一组。用 `two_part_equipment` 可给双部件装备设置单独的分组大小。`repair_tick` 可用 `equipped.maintenance.repair_in_inventory` 允许背包内维修。同一件装备持有自己的维修计时，移动槽位和读档都沿用这份计时。

`part_slots` 尊重 `scope.target` 指定的装备类别。`tool` 可匹配模块化工具、武器、盾牌和弹药。纸的 `paper_writable` 使用同一条规则，双部件装备的纸质头部通过 `two_part_head_bonus` 获得额外一槽，整合包可覆盖数值或材料绑定。

`repair_tick` 可用 `equipped.maintenance.repair_only_when_idle` 在装备使用期间暂停定时修复。配置 `chance` 后，每个到期的间隔只判定一次。`mined_repair` 在有效采掘 `scope.mined_block_tag` 中的方块后按 `chance` 判定，恢复 `amount` 点耐久。

`save_wear`、`repair_tick` 和 `coating_growth` 可用 `scope.chance_stat` 计算每次动作的概率。`reduce_wear` 使用同一字段计算每级抵消一个磨损点的概率，已配置的淋雨或涉水概率各自按原条件结算。带双倍磨损的规则为这一结果保留概率上限。弹药在发射时计算可回收率，定时修复到期后只判定一次。

`repair_tick`、`coating_growth` 和 `cooling` 可用 `scope.amount_stat` 与 `scope.interval_stat` 从装配材料读取恢复量和间隔，缺少模型数值时使用 `amount` 和 `interval_ticks`。修复与护层生长的恢复量以点计，冷却恢复量为最大耐久的比例。护层也会记录每次判定的时刻。冷却在停用时记录到期时刻，到期时按当前装备数据结算恢复量。

范围攻击、连锁电弧、负面效果传播、通量脉冲、受击反震、陨星和停步震击可用 `scope.area_radius_stat` 与 `scope.area_targets_stat` 从装配材料计算半径和目标上限。缺少模型数值时分别使用 `combat.radius` 和 `combat.targets`。半径以格计，目标上限按四舍五入取整，两者均限制在 1 到 12。连锁半径和上限分别对应每跳距离和总跳数。只有弓和弹药都带有同一效果且发射判定的概率、时长和强度相同时，才比较范围和目标上限来选来源。已发射的弹射物保存所选来源的整组结果。

随身光环也使用 `scope.area_radius_stat` 和 `scope.area_targets_stat`，缺省值取自 `aura`。光环半径为 1 到 6 格，上限为 1 到 8 个目标。平静光环使用半径作为怪物主动索敌距离。定时光环、净化、闪避、不朽和停步震击可用 `scope.interval_stat` 计算触发间隔或冷却，单位是游戏刻。切换装备或重载时，已经开始的冷却仍在原定时刻结束。

治疗光环、熔炉催化、净化和不朽还可用 `scope.amount_stat` 计算治疗量、额外熔炉进度、净化个数或复苏生命比例。熔炉进度和净化个数向下取整，复苏时至少保有 1 点生命。实际装备的词条说明使用同一套数值。

`heal`、`kill_heal`、`damage_armor`、`pierce`、`direct_damage` 和 `drain_health` 也可用 `scope.amount_stat` 计算每级效果量。护甲磨损以整数点计，穿透护甲最多抵消 100% 的护甲减伤，吸血继续受单次上限和消耗条件约束。弹射物会保存同一来源的概率、等级和效果量。概率相同时，带持续时间的效果先比较时长，时长相同时比较效果量。需要预付磨损的弹射吸血使用实际扣费装备的词条记录。

条件减伤、保护点数和保护上限、护盾格挡容量、破盾恢复、比例反伤、格挡吸血与接箭维修也可用 `scope.amount_stat`。同一减伤词条来自多件装备时按实际效果量选取。保护点数和保护上限按各自的汇总规则结算。护盾根据当前装配计算可挡下的伤害，格挡反伤与吸血按实际挡下的伤害结算。

吞箭可收下完全格挡的原版箭和标有 `minecraft:arrows` 的模块化箭矢。已收下的箭随盾牌保存。圣光使用 `combat.hit_status.duration_stat` 计算格挡点燃时长。镜面用 `scope.amount_stat` 计算反弹指定投射物的耐久消耗。格挡状态、点燃、接箭和镜面可用 `scope.chance_stat` 计算触发概率。装备上的效果说明与实战读取同一组参数。

远程的快速装填、散布、瞄准、多重射击、穿透、晶射、反弹和击退可用 `scope.amount_stat` 读取每级材料数值。弹药分裂还可用 `scope.chance_stat` 指定每次发射的概率。弹射物调校可在 `equipped.projectile` 用 `velocity_stat`、`spread_stat` 和 `damage_stat` 按装配材料计算发射速度、散布和基础伤害。发射时弓弩和弹药的调校按现有公式合并，已发射弹体保存本次发射结果。

`mining_streak` 可用 `scope.count_mined_blocks` 让每次有效采掘累计一层。三秒内的连续计数和 `equipped.mining_steps` 共同限定上限。`experience` 可用 `scope.empty_experience` 为原本无经验的有效行为配置 `points` 和 `chance`。`target_damage` 的 `fire_vulnerable_target` 条件对可被火焰伤害的目标增加指定的固定伤害。

`target_damage` 的 `unarmored_target` 检查目标实际护甲值，`full_health_target` 检查目标当前生命是否达到上限。这两种条件按 `amount` 比例增伤，仍可通过 `combat.target_tag` 或 `combat.target_filter` 限制适用生物。

`combat.hit_status.duration_stat` 指向以游戏刻为单位的 `model` 与 `stat`。命中状态、点燃、阻止传送、冻结、范围状态、采掘状态、受击和格挡状态共用这套计算。默认以模型值乘实际词条等级。设置 `duration_stat_base_only: true` 时，模型值替代一级时长，再按现有 `extra_ticks_per_level` 加上后续等级的增量。冻结使用 `combat.freezing` 中的每级增量和随机上浮。缺少模型结果时读取配方已有的固定时长与等级规则。

中毒、迟缓、冻结、点燃、阻止传送、命中回血、磨损护甲和护甲穿透可用 `scope.chance_stat` 按材料计算触发率。弹射物从发射器和弹药中选取触发率较高的来源，概率相同时取时长较长的一方。同一来源的等级、概率和时长随弹射物保存。`status` 的 `freezable_target` 可将状态限定在可冻结的生物上。

普通 `target_damage` 可用 `scope.amount_stat` 计算对条件目标的额外伤害。已配置 `combat.target_filter.damage_adjustment` 的动作使用其中自己的 `amount_stat`。近战规则可在 `combat.target_filter` 设置 `melee_only: true` 和 `attacker_block_namespaces`，以攻击者脚下方块的命名空间作为条件。射弹的加成与发射时的装备来源一起保存。

额外掉落、复制产物、击杀掉落、采掘维修和已有经验的增幅可用 `scope.amount_stat` 读取材料模型。`scope.empty_experience.points_stat` 控制原产出为零时的经验点数。件数和耐久按实际结算向下取整。培根一类按部件比例判定的额外物品，以及只增加第一组原有掉落的效果，沿用各自的单次用量。射弹同时保存选中的来源、几率和数量。

穿戴移速、重力、泳速、攻击与暴击、持续使用速度、交互和拾取距离、状态时长及防御属性也可用 `scope.amount_stat`。面板显示这件装备按材料和等级计算的加成。穿戴或持握后按触发条件生效，同类效果仍沿用各自的装备合并规则和上限。

`context_stats` 的每条 `equipped.stat_conditions` 可用 `amount_stats` 为 `channels` 中的属性逐项引用模型。模型值替代该属性使用的每级基础幅度，再按等级、条件强度及原有 `ratio_values` 或 `flat_values` 结算。模型缺项时使用词条原有的 `amount`。同一分支内数值相同的属性在面板合并显示，射弹的上下文加成在发射时计算。

固定反伤可用 `combat.flat_reflection.constant_stat`、`random_stat` 和 `wear_stat` 分别读取固定伤害、随机范围与耐久消耗，触发概率可用 `scope.chance_stat`。同次近战反伤只结算最高值。攻击者接受反伤后，才扣除该次反伤对应的装备耐久。击退、格挡传送和受击震击也可用 `scope.amount_stat` 和 `scope.chance_stat`。

闪避、后跳、弹开箭矢、额外金属粒、采掘修复和采掘状态也可用 `scope.chance_stat` 指定每次动作的触发率。穿戴的装备重复提供同一词条时，闪避和弹开箭矢取当前概率较高的一件。冰冻反击按等级计算概率，并按实际发生的受击或格挡选择装备。

`target_damage` 可用 `combat.target_filter.damage_adjustment` 在护甲减伤前结算。`flat` 选择固定伤害，`amount_stat` 可指定材料模型，`rain_multiplier` 读取命中时目标所在位置的降雨。`armor_pierce_per_level` 按等级减少护甲减伤。`ignite` 也可附带一次由 `amount_stat` 决定的近战增伤，`burning_attacker` 将其限定在持有者着火时。

`status` 可通过 `combat.target_filter.max_target_light` 限制目标位置的光照上限，并用 `damage_adjustment.amount_stat` 添加按同一条件结算的伤害。`combat.hit_status.held_light` 的 `brightness_stat` 与 `level_cap` 可让状态词条附带手持照明，主手和副手共用最高亮度。

`item_drop` 可在实际采掘、近战命中或击杀后掉落 `combat.reward_item` 指定的物品，数量由 `amount` 决定。`at_player` 可把奖励放在玩家脚下。使用 `block_or_melee_hit` 可让同一词条同时参与采掘和近战结算。`scope.chance_stat` 也支持召唤史莱姆、掉落复制、额外经验和击杀回血，每次动作按计算出的概率判定。

`scope.item_drop.part_weighted` 和 `spawn_slime` 按匹配部件占比调整概率。多个部件贡献同一个概率模型时，先按贡献等级对部件的概率取加权平均，再按该词条的有效等级和装备部件总数折算。远程奖励在发射时比较弓与弹药的折算概率，把选中的概率和部件数随弹射物保存。

`repair_tick` 的 `equipped.maintenance.repair_payment` 可以指定 `provider` 和 `cost` 对象。`cost` 的键为资源 ID，值为正整数。可用 `cost_stats` 按参与词条的装备部件计算单种资源费用，缺少对应模型或统计项时采用 `cost` 的固定值。可用 `cost_multiplier_stat` 对整组费用统一应用一个部件倍率，缺少该统计项时按 1 倍计算。两个字段均引用 `{model, stat}`，乘算之后每种费用取整数并限制在 1 至 100 万。装备说明与运行时使用同一计算，资源名称可通过 `repair_resource.<命名空间>.<路径>` 翻译。

Java 附属以相同 ID 注册 `EquipmentListener`，在 `tryPayForRepair` 中使用已算出的费用和实际修复点数完成扣费。只有回调确认扣费成功，本体才恢复耐久。若付款方按耐久点收费，设 `per_wear: true` 使说明按每点展示。可实现 `repairAmountText` 换算界面的计量单位。说明展示基础费用，结算仍由付款方处理穿戴折扣等条件。

`trait_upgrades` 中的 `equipment_definitions` 可以指定允许使用强化的装备定义。此列表与 `targets` 同时生效，工位、配方查看器和已有装备的效果都读取当前配置。

铁魔法的升级法球与法术注入按同一套条件启用。整合包暂停某项强化时，旧装备会保留已付记录，奥术铁砧仍可用忏悔石拆除并按原支付记录结算。

`trait_upgrades` 的 `slot_cost` 定义首级消耗的槽位。可用 `repeat_slot_cost` 定义后续每级的消耗，省略时沿用首级费用。

`max_level` 同时限制现有装备的生效等级。装备详情和工位会显示受限或暂停的已装等级，拆除按实际支付记录退还。铁魔法的多个法球遇到上限时按法球 ID 顺序选择生效条目，奥术铁砧按保存的全部法球结算拆除。

经典工位前置规则也可设置 `requires_active`。例如在装备定义的 `classic_modifiers.rules.redstone` 下写入 `{"requires":{"forgebound:mending_moss":2},"requires_active":true}`，红石需要当前生效的二级修补苔藓。工位、JEI／EMI 放料和拆除共用此校验。省略该字段时按已装等级核对，已付经典强化的属性继续按其存档进度计算。

数据包可用 `forgebound_integration/worn_attributes` 将已穿戴的护甲词条接到外部模组的原生属性。条目以 `trait` 为覆盖键，`modifiers` 定义每级贡献的 `attribute`、`amount` 和 `operation`。运行时累加当前穿戴装备的有效词条等级，由属性所属模组执行后续玩法。

用 `slots` 可以限制计入的穿戴槽位。选项包括 `head`、`chest`、`legs` 和 `feet`。省略时四个槽位都参与计算。

装备详情、工位、配方查看器和百科读取同一版生效的穿戴规则，使用属性所属模组的名称和单位。成品显示该件装备按当前词条等级贡献的数值，配方显示本次强化授予的贡献。限定部位的规则会一并显示对应槽位。

`part_slots` 可用 `equipped.maintenance.full_set_slots` 设置整套同材时的槽位总数。统计属性可用 `assembly_mode: "full_set"` 限定所有结构部件都使用同一材料并具备该词条。两种整套判定都跳过弓弦和箭羽。持握状态用 `when: "main_hand"` 时由主手触发。

双部件装备可用 `equipped.maintenance.two_part_head_bonus` 增加头部的槽位。用 `assembly_mode: "primary_material"` 时，词条要求装在首部件上，并按与其同材的结构部件数计级。`primary_material` 可设置计数上限、扣除的基数及整套奖励。`copy_drops` 用 `when: "ore_items"` 时只复制采矿所得的非方块类物品。

`context_stats` 的分支可用 `dimensions` 指定维度 ID，并为 `mining`、`attack` 配置带符号的 `flat_values`。其他属性继续使用倍率。命中状态用 `combat.hit_status.on_attacker` 时施加给攻击者，可用 `stacking` 设置累计后的时长和等级上限。

咕噜、喷溅、润湿、飞溅、迸溅和火息共用储罐。`reserve.fluid_use.dose` 是每次成功触发消耗的毫桶数，可用 `dose_stat` 从生效部件的模型计算。`effects` 按填写顺序匹配第一条对应的 `fluid` 或 `tag`。治疗填写 `health`，点燃和状态效果填写 `duration_ticks`。状态效果另填 `effect`，可选 `amplifier`。火息的 `combat.radius` 和 `combat.targets` 控制作用距离及目标上限。飞溅对方块使用灭火和点燃规则。

`fire_trail` 和 `snow_trail` 在靴子穿戴者走过的位置生成原版火焰或雪层。用数据包覆盖同 ID 的词条或强化可以修改已装装备的用量和效果。

`fishing` 为手持装备提供原版钓鱼动作，`amount` 是鱼钩命中伤害。`fishing_collection` 允许鱼钩拉回经验球、箭矢和投掷武器。饵钓通过 `enchantment` 授予原版饵钓等级，缩短浮漂等待时间。喷溅使用抛竿装备的储液为钩住的生物施加效果。

`smashing` 使用同一套 `reserve.fluid_use`。弹射物携带预留时的实际剂量、原液成分和返还上限。成功应用流体效果后结清剂量。未用的剂量可以随拾取或复返归还到相容的储罐。弩在装填时准备剂量，卸下未发射的弹药时按原量归还。储罐容量降低后，返还仍可恢复到预留时的上限。多重射击的额外弹道沿用同一份弹药消耗。`fireprimer` 的 `amount` 扩大原版点火的水平范围，每级叠加至两格。

`flinging`、`springing`、`bonking`、`drill_attack`、`spitting` 和 `warping` 由主手潜行右键蓄力。`equipped.use_charge.ticks` 控制蓄力时间，`forward` 和 `lift` 控制运动或流体弹速度。`reach` 限制选取方块、重击、冲刺或跃迁的距离，`travel_ticks` 控制头槌或流体弹的持续时间。`draw_time_stat`、`force_stat`、`reach_stat` 和 `travel_time_stat` 可引用部件模型，分别提供蓄力时间、速度、距离和持续时间的倍率。模型缺省时倍率为 1。成品提示和释放使用同一组装配参数。

腾跃需要瞄准方块并向反方向弹开，飞跃由仰视触发。头槌可随腾跃和飞跃攻击沿途目标，也支持单独蓄力冲刺。喷吐要有足以发出一发的相容流体，满足条件后才占用平视释放。`parrying` 在近战命中后开启正面格挡窗口，持续时间由 `duration_ticks` 决定。

`portable_crafting` 的 `amount` 为合成格宽度，支持 2 或 3。手持装备时可通过装备交互键打开合成栏，表内材料在关闭时归还背包。`tool_pouch` 每级增加 `amount` 个手持储物槽。潜影存储通过 `equipment_pockets` 加入护腿储物栏。缩容以后，超出的旧槽仍可取出物品。

`helmet_map` 与 `helmet_display` 的 `amount` 决定头盔槽数。小地图使用所选地图的原版数据更新，物品展示直接绘制槽内物品。`nearsighted` 与 `farsighted` 分别增加和减少第一人称视场倍率，`helmet_zoom` 由玩家开关。视场类动作的 `amount` 是比例。

`dual_wielding` 允许通过 Alt＋攻击使用副手，两件近战装备共用攻击冷却，`amount` 是两手都持近战装备时的伤害减幅。`throwing` 的 `amount` 控制手投速度。`ballista` 允许弓射出副手的工具或近战武器。发射成功后，整件装备随弹射物保存并可拾回。

投掷采掘沿用工具的有效方块、采掘等级、掉落和保护事件。手投的采掘预算来自 `equipped.throw_harvest_ticks`，弩炮在发射时按当次发射速度缩放这个预算。着地时按弹体的水下状态、入射方向和命中面结算。鱼鳍移除弹体的水下采掘惩罚。

投射整件装备时，弓的基础消耗为 3 点耐久。把当次速度按 3 格每刻的弓速单位换算为近战伤害倍率，和弹体一起保存。命中读取实际随弹体携带的装备，使用它的近战伤害与附魔。整件装备只结算一次成功命中的磨损，命中采掘后也会停止继续撞击实体。早期的飞行存档缺省倍率为 1。

短弓、长弓和弩在读档、打开容器或材料目录重载后，从已装部件重算拉弓或装填时间、弹速及耐久上限。装备已有的部件、磨损、强化和已装填弹药随原物品保存。装备的显式覆盖在基础数值计算后生效。已发射的弹体使用发射时保存的参数。

模块化箭、弩箭、飞镖、标枪和投掷刀储备也按当前部件数据重算伤害、精度、重量、破损率与容量。复合弩箭的计算包含内芯。数值刷新保留已存弹量。如果现存弹量超过新的上限，消耗到可容纳时再应用容量。工位补给立即按当前上限计算，JEI 和 EMI 共用工位的判断。已装填的单发保留装填时的基础弹药数值，发射时记录撞击方块的破损率。跨重载回收时，按部件、强化、显式覆盖和外部容量增量等信息匹配原储备。

旧弹药组高于当前补给上限时，经典苔藓、经验苔藓、定时修复和耗材随身修复都暂停补给。经验修补只使用实际可补回的发数结算经验。已经储存的经验、补给计时和弹量继续随装备保存。

模块化板甲、旅行者盾和板盾按原部件重算耐久。板甲也重算部件提供的护甲、韧性和抗击退。新耐久上限低于已存磨损时，修复到可用范围后再应用新上限。已有强化和外部耐久加值随原物品保存。

`gear_smelting` 的 `amount` 是烧炼一件物品需要的有效使用次数，使用服务器当前的原版烧炼配方。`gear_melting` 按熔炉的生物规则及本次近战伤害收集液体，`amount` 控制目标产量比例。熔炼战利品使用现有冶炼配方的完整单件产量。`grapple` 复用垂钓浮漂。`amount` 控制钩住方块后收线的拉动速度，可用 `scope.amount_stat` 引用部件模型。装有头槌时，这段位移也纳入头槌的行进距离和逐目标命中判定。

`slime_launcher` 启用黏液弹发射，`slime_magazine` 的 `amount` 决定可切换的弹药槽数。弹药定义置于 `data/<命名空间>/forgebound/slime_projectiles/`，用 `ingredient` 匹配物品或标签，再写 `projectile` 的速度、反弹次数、伤害与命中效果。数据包的高优先级定义也决定黏液仓可收纳的弹药。[黏液弹定义](../../sdk/schemas/slime_projectiles.schema.json)

远程词条的 `quick_charge` 用比例缩短拉弓和装填，`precise_shot`、`erratic_shot` 调整弓的散布，`scope` 按比例收窄拉弓时的视野。`multishot` 的 `amount` 表示每级额外发射的弩箭对数。`impaling` 用整数记录附加穿过的目标数。`fins` 保持水下速度，`returning` 在造成有效命中后将实付弹药的一发退回对应弹药组，匕首退回物品。弹射物飞行数据随该弹射物保存。

`war_charge` 随弩当前装填的弹药结算，实际破坏方块后增加一点。`reserve.capacity` 是上限，`amount` 是每点弹速比例。`sinistral` 将主手的装填弩交给攻击键发射，潜行时保留挖掘入口。`olympic` 保存发射位置，按 `chance` 给超过 20、30、40、50 格的有效敌对生物命中发奖，每支实付弹药最多领取一次。各奖项使用 `forgebound:archery_medals/<档位>` 对应的物品标签，档位 ID 为 `copper`、`iron`、`gold` 和 `platinum`。

`bulk_quiver`、`trick_quiver` 和 `equipment_pockets` 的 `amount` 指定每级储物槽数。两种箭袋限短弓和长弓，分别最多九格，行囊限护腿并封顶三十六格。发射优先使用选中的药箭，其次取随身弹药，再用自容箭袋备用。移除强化或调低容量后，原物品仍随装备保存，旧格可以取出余物。箭袋纤维由 `forgebound:quiver_fibers` 物品标签决定。

`sleeves`、`tool_belt` 和 `shield_strap` 共用装备储物栏。`amount` 表示每级槽数，袖袋和工具腰带最多九格，副手套环最多四格。工具腰带从快捷栏第一格开始交换，副手套环可按顺序轮换多个已配置格。袖袋读取 `forgebound:sleeve_throwables` 并执行物品的瞬时右键动作。腰带扩容配方可用 `requires` 约束先前级别，用 `slot_cost: 0` 让扩容沿用首级已付的强化槽。

`enchantment` 用 `equipped.enchantment` 指向生效的原版或整合包附魔 ID。它在游戏查询附魔时按等级提供效果，已有的较高等级继续优先。`immunity` 用 `effect` 指定穿戴时免疫的新状态。`worn_speed`、`worn_slowness`、`armor_power` 可按 `sneaking`、`bright_light` 等条件修正移速和攻伤。`self_status` 使用 `interval_ticks` 定期刷新自己的状态，`attacker_status` 在受击后给攻击者施加状态。`reflect_damage` 按实际受伤比例反弹，`undying` 使用 `amount` 作为复活血量比例和 `interval_ticks` 作为玩家共用冷却。

`tool_interaction` 通过 `equipped.tool_interaction` 选择原版工具动作，包括开垦、铺路、去皮、修剪、刷扫与点燃。`harvest` 收割成熟的基础作物并留种补植。`light` 允许在黑暗处潜行右键放置光点。`exchange` 在真实开采后使用副手物品的放置规则。新增强化可用 `requires` 声明其他强化的最低等级，例如丝剪要求 `silky` 一级，配方和两个查看器共用该门槛。

范围工具的开垦、铺路、斧类改写和方块修剪在中心格成功后，按装配计算的范围处理相邻格。开垦和铺路使用水平范围，斧类改写和方块修剪沿命中面展开。潜行或开启精确模式时按单格处理。每格查验交互权限并按实际动作扣耐久。核心收割在服务端收到右键事件的最终结果后执行，相邻作物也分别校验交互权限和补种条件。

农艺田锄与收割镰、强化原料的附魔力浸染共用服务端确认后的右键事件。农艺逐格检查范围收割的权限，成功格才累计熟练度。浸染在右键通过后检查附魔力和等级，再结算原料与经验。

`area_width`、`area_height` 和 `area_expand` 以方块为单位增加采掘半径。可用 `scope.amount_stat` 指定每级数值，按有效等级累计后向下取整，每个方向合计最多额外增加两格。`tree_fell` 沿已有树冠识别砍伐相连的原木。`follow_mine` 沿命中面的反方向多采掘一格同种方块。额外破坏沿用原版方块事件和耐久。`interaction_reach` 以方块为单位增加持握时的交互和攻击距离。`mining` 可按 `low_blast_resistance` 或 `near_lava` 调整采速。`kill_heal` 按击杀来源触发，生命值单位每两点对应一颗心。

`chance_damage` 在有效的近战攻击时按 `chance` 触发，按 `amount` 提高该次伤害。`copy_harmful` 将攻击者可净化的有害状态复制给目标。`steal_air` 转移空气值。`transfer_fire` 从攻击者的燃烧时间取值，延长目标燃烧。`area_status` 使用通用敌人筛选，将同一个状态施加到受击目标和附近敌人。`hit_variant` 的 `thunder_open_sky` 条件以命中时目标处的天气和遮蔽为准。

`blocking` 为有空余右键动作的工具开启格挡。`block_capacity` 增加一次格挡可吸收的伤害，`reflect_window` 指定盾牌举起后的反弹窗口，单位为刻。完全挡下的箭沿防御者视线弹回。`knockback_boost` 提高承受的击退，`dampen_knockback` 让近战命中产生的击退按等级衰减，`reflect_knockback` 可用 `chance` 配置返还概率。`dodge_step` 在指定来源命中时按概率闪避并退开。`guard` 的 `burning` 条件读取佩戴者的燃烧状态。

`landing_bounce` 供靴子在落地时反弹。默认按摔落距离结算并吸收摔落伤害。设置 `scope.landing.minimum_impact_speed` 后，落地速度高于指定值时才触发，`amount` 为用于反弹的落地速度比例。这个模式可用 `scope.landing.prevents_fall_damage` 启用落地免伤，默认保留正常的伤害结算。潜行可正常落地，同时命中多条规则时取最高反弹速度。

材料词条的 `bindings[].models` 可与部件角色和槽位一起限定生效范围。例如护甲词条可只绑定铸造甲片模型，同材质的刀刃便会显示自己的词条。`guard` 支持满血、燃烧或亡灵攻击者，以及按攻击者持物手数计算。`save_wear` 的 `sky_light` 条件在有持有者的耐久结算中按当地天光缩放概率。

共享部件模型时，`bindings[].patterns` 还能按工坊模板限定范围，例如 `arrowhead`。 `projectile_stats` 通过 `equipped.projectile` 配置发射速度、散布和基础弹体伤害，前两项为比例变化，伤害为点数。发射时合并发射器与弹药的贡献。`redirected` 再计入弹头提供的词条等级，仍遵守词条等级上限。`crystalshot` 的 `amount` 为生成晶镞额外花费的整数耐久。`barebow` 可配合晶镞跳过物品栏选弹。

`coating_capacity` 和 `coating_growth` 从 `equipped.coating` 选择 `barkskin`、`overslime` 或 `frostshield`。`amount` 表示容量或每次恢复的点数，可用 `scope.amount_stat` 引用部件模型。磨损先从树皮、黏液和霜盾覆层扣除，剩余磨损进入原有耐久流程。单次磨损按当前覆层上限抵扣，超额点数随装备保存。工坊强化定义可附带 `refill` 发放初始覆层，只有 `refill` 的配方作为补给使用，补到上限便停止。

`fluid_capacity` 的 `reserve.capacity` 是每级储液量，可用 `reserve.capacity_stat` 引用部件模型。容量降低时，装备会分别显示已存液量和当前容量。超额原液可以抽出，腾出容量后可继续灌注。

可安装强化的 `slot_cost` 和 `slots_granted` 一次结算共用强化槽，购买记录随装备保存。`emboss_part` 允许从同类部件凸印可转移的词条。配方用 `donor_part: true` 声明一件实际部件，其余用料放在 `ingredients`。`ingredients` 也可以包含部件，工位会按整套配方匹配供体和耗材。凸印保存供体的材料、模型与部位，重载时读取当前生效的词条。

凸印词条按供体所在部位匹配规则。使用数值模型的词条也读取供体的有效物性。若装备自己的部件与供体都提供同一词条，强度按现有规则取最高值。凸印停用或移除后，供体的数值退出结算。

直接安装的强化可以在词条效果中指定数值模型。如果装备没有提供该词条的部件或凸印供体，已生效的强化以主部件作为模型输入，板盾使用覆板。装备缺少可用的主部件、模型字段或模型所需物性时，效果使用自身的默认值。

`fortify_part` 同样使用 `donor_part: true` 的配方。从供体工具头计算采掘等级，只接收能提高采掘等级的供体。`donor_materials` 可限制供体材料。供体材料和模型随装备保存，换件和重载时重新推算等级。供体始终使用独立槽位，同组的普通耗材可合并计数。一个槽位只扣一份供体，其他耗材按匹配数量扣除。「修复与强化」页最多支持八格耗材。

`trait_stat_modifiers` 的 `stats.equipment` 可以指定 `minimum_harvest_level`、`protected_drop` 和 `unbreakable`。多个采掘等级下限取最高值，装备保留部件提供的更高等级。掉落保护作用于装备物品实体，虚空仍能销毁它。无磨损效果适用于耐久装备。护甲韧性和抗击退分别用 `armor_toughness` 与 `knockback_resistance`，投射速度比例用 `projectile_velocity`。

采掘等级的有效范围是 0～5。将方块加入 `forgebound:needs_manyullyn_tool` 可要求 5 级采掘能力，并使用对应的 `minecraft:mineable/*` 标签声明适用工具。需要限制 5 级工具本身时，可配置 `forgebound:incorrect_for_manyullyn_tool`。

`stats.equipment.glint` 使用物品的原版附魔光效组件。`suppress_melee` 跳过对生物的挥击，方块与装备的交互继续使用各自的规则。`displace` 在有效近战命中后按 `chance` 判定，使存活目标在原维度内移位。`amount` 指定 2～12 格的距离，目标位置须有地面、足够空间且处于世界边界内，遵循 NeoForge 的传送事件。

统计规则的 `duplicate_material` 按每种已装材料的额外部件数累计词条等级。`mining_streak` 以有效采掘确认进度，间隔超过 60 刻后重新累计。`interval_ticks` 决定每经过多少刻增加一层，`amount` 是每层速度加成，`equipped.mining_steps` 是层数上限。进度随装备保存，并关联使用者、维度和世界时间。`moss_xp` 先让原版经验修补结算，再从余下的经验中储存到装备。`reserve.capacity` 是一级容量，每升一级容量乘三，上限 4096。每隔 `interval_ticks` 消耗一点储存经验，每级修复 `amount` 点耐久。储存经验与上次修复时间都随装备保存。

护甲受击使用 `guard`、`evade`、`hurt_status`，击退使用 `knockback`。默认读取穿戴中的模块化护甲，`held_or_worn: true` 也允许手持的工具或盾牌。同一词条从多件装备取最高等级。普通攻击、爆炸、火焰、摔落、弹射物、辐射和连续同类伤害分别使用 `attack`、`explosion`、`fire`、`fall`、`projectile`、`radiation`、`repeated_damage`。`forgebound:is_radiation` 是可扩展的伤害类型标签。

`held_status` 可给双手持握的装备增加药水状态，使用 `effect`、`duration_ticks` 和 `interval_ticks`。收起装备时只移除它提供的效果，独立的药水效果继续按原时长运行。`hotbar_retention` 从穿戴的护腿读取。死亡掉落流程扣留实际来自快捷栏的物品，复活时优先放回空着的原格，已被占用时使用普通物品栏恢复规则。

`worn_status` 也使用上述状态字段。状态可在穿戴时持续、只在潜行时生效，或经 `helmet_toggle` 绑定到玩家的护目镜开关。头盔开关随玩家保存，默认键为 G。`feather_descent` 从护腿读取每刻最大下降速度，潜行时允许更快下降并保留跌落距离限制。固定强化配方最多可占用「修复与强化」页的八个用料格，有供体部件的配方将其中一格用作供体。

`air_jumps` 从穿戴的护腿和靴子读取。`amount` 表示每级额外跳跃次数，两件装备合计最多三次，落地时重置。空中跳跃由服务端核算次数并使用原版跳跃动作。`water_walk` 让穿戴中的靴子使用原版水源表面的碰撞，潜行时可以下潜。`gliding_wings` 让胸甲使用原版滑翔与翼层，飞行磨损走装备的耐久规则。同时有空中跳跃和滑翔时，潜行加跳跃键选择空中跳跃。

掉落动作使用 `extra_drops` 添加每种产物的件数，`copy_drops` 增加整个实际产量的份数，`experience` 按比例增加已有经验。`when` 可指定 `block`、`ore`、`crop`、`kill` 或 `block_or_kill`。额外产物与复制还可指定 `shearing`、`fishing` 或 `all_drops`。`all_drops` 覆盖有效采掘、收获、实体修剪、模块化装备垂钓与生物击杀。修剪和垂钓从服务器实际接收的产物结算。垂钓的额外物品与原产物一起飞回，经验由原生收竿结算。金属粒使用 `nugget` 与 `ore`，自动熔炼使用 `smelt` 与 `block`。同类产物跨堆只领取一次固定加值。农艺右键收获先留种再结算。带所有者或容器数据的物品、玩家死亡物、精准采集原块均排除在增产之外。

`save_wear` 对一次磨损判定概率。弹药上的无条件 `save_wear` 和 `reduce_wear` 用于命中后的保留判定。发射时扣除一发并记录当时的概率，幸存的弹体可拾回原弹药组。`repair_tick` 用 `interval_ticks` 设定间隔，`amount` 是恢复的整数耐久，可按 `day` 或 `night` 限定。`low_wear_status` 用 `remaining_below` 指定剩余耐久占比，触发状态随装备保存，修复至阈值后重新就绪。修复针对手持或穿戴的可用装备，弹药采用独立的消耗与补给规则。

`trait_stat_modifiers` 中 `worn_armor`、`worn_health`、`worn_oxygen` 为穿戴时增加的属性点数。`durability_factor_per_level` 在部件合成和加法加成后按等级次方相乘，再进入钻石、绿宝石或弹量换算。例如压缩 II 的耐久倍率为 `1.25 × 1.25 = 1.5625`。

模块化板甲染色读取 Minecraft 的 `dyeable` 标签，染色层为衬甲。锻造台使用 `trimmable_armor`，已有纹饰的板甲默认获得 `forgebound:armor_trim` 词条，可覆盖同 ID 的 `trait_stat_modifiers` 数据调整加成。盾牌旗帜沿用 Minecraft 的底色和图案组件。配方查看器从当前实际生效的配方生成代表性样例。

战斗效果可在同一个词条文件中使用 `combat` 参数。指定目标的增伤使用 `target_damage` 和实体类型标签 `target_tag`。例如下列规则对标签内的目标增伤 25%。弓臂和箭头写入发射时的规则，抵达目标时检查实体类型。

```json
{"action":"target_damage","amount":0.25,"combat":{"target_tag":"forgebound:azure_targets"}}
```

范围击退、音波、连锁和状态传播可以设置半径 `radius` 与命中上限 `targets`。连锁把上一个目标作为下次搜索的中心。目标需为视野连通的敌对生物。电击使用原生电击伤害类型。生命代价和吸取上限使用 `health`。通量脉冲的 `energy` 是本装备单次释放的基准 FE，经材料能效换算后扣除。可用 `store_energy` 向有通量改装的装备回充。

近战连击用 `hits` 限制叠层，`window_ticks` 是连击维持时间。蓄能效果用 `hits` 定义充满所需次数，下一次有效命中才释放。装备存档保留蓄能次数，换件清空蓄能和连击。格挡到底和只消耗吸收生命的打击不会为连击或蓄能计数。寒冷及炎热环境的采掘效果使用 `when: "extreme_temperature"`。 [词条数据格式](../../sdk/schemas/forgebound-v1.schema.json)

持握和穿戴时的条件加成使用 `context_stats`。在 `equipped.stat_conditions` 按优先顺序写入条件与适用属性，第一个满足的分支生效。支持 `attack`、`attack_speed`、`mining`、`armor`、`ranged` 和 `guard`。`guard` 在实际格挡时按比例调整盾牌的吸收上限或经典武器的格挡比例。随后计入固定格挡加值，有独立上限覆盖时以该配置结算。高度、维度、夜间、温度与剩余耐久条件共用此入口。`low_durability` 从词条根节点读取 `remaining_below`。下面的规则让剩余耐久低于一半的装备获得 12% 适用加成。

```json
{"action":"context_stats","amount":0.12,"remaining_below":0.5,"equipped":{"stat_conditions":[{"when":"low_durability","channels":["attack","attack_speed","mining","armor","ranged","guard"]}]}}
```

带 `temperature_neutral` 的分支可加上 `climate`。强度为群系温度减去 `temperature_neutral`，再加 `dryness_weight × (1 − 群系降水量)`，露天淋雨时减去 `rain_penalty`，最终限制在 −1 到 1。近战伤害和采掘速度可在 `flat_values` 中指定固定值系数。

`aquatic_mining` 用 `amount` 指定要抵消的水下采掘惩罚比例，也可用 `scope.mining_stat` 按装配材料计算。水栖沿用默认的完整补偿，整合包可覆盖模型。`scope.rain_mining_bonus` 单独控制露天淋雨时的采掘速度加成。水下多个来源取最高补偿，补偿只在存在水下采掘惩罚时生效。

`mining` 的 `powered_block` 以目标方块相邻的最高红石信号为强度，`moonlit_block` 在露天夜采时生效。带这两种条件或声明 `scope.mining_stat` 的规则分别乘入采掘速度。材料模型缺少所声明的采掘字段时使用 `amount`。采掘词条可以通过 `combat.target_filter.damage_adjustment` 声明附带伤害，需同时指定材料模型 `amount_stat` 和独立的 `condition`。弹射物在发射时记录模型数值，命中时再检查条件。

`critical_strike` 可将普通近战或弹射命中判为暴击。它和 `extra_drops` 都可用 `scope.chance_stat` 指定按材料计算的每级概率。弹射时同一词条取弓弩或弹药的较高概率，并随弹射物保存。`extra_drops` 的 `gather_or_kill` 覆盖成熟作物、剪切、钓鱼和生物击杀。声明 `scope.item_drop.first_existing_stack` 后，一次成功的判定只把 `amount` 加到第一组可增加的原有掉落，至多补到堆叠上限。

`held_charge` 通过 `reserve.held_charge` 定义主手蓄能。`points_per_second` 是每级每秒的蓄能点数，`damage_multiplier` 是满蓄能时的伤害倍率。可以用 `rate_stat` 和 `damage_stat` 指定计算这两项的材料模型。同一件装备共用 100 点蓄能槽，分别取最高的充能速度和满蓄能倍率。近战和整把投掷的装备在造成生命伤害后扣除蓄能。弓弩和使用储备量的手投器型成功发射时，将本次蓄能倍率写入对应弹射物。

`worn_reduction` 的 `scope.worn_reductions` 可声明爆炸减伤、击退减免和摔落减伤。`amount` 是每级的比例，`amount_stat` 可指定材料模型。相同词条按每件护甲的减免排序，依次计入 `max_ranks` 级。不同词条分别乘入剩余伤害或击退。`wet_wear_saving` 在接触水或雨时最多减去 `amount` 点磨损，并可由 `equipped.maintenance.wet_wear_stat` 读取材料模型。同一件装备取最高的节省值，单次磨损最低为一点。

`nugget` 可用 `scope.nugget.ore_family` 限定矿种，如 `gold` 对应 `c:ores/gold`。`result_item` 指定掉落物，`count_stat` 从材料模型读取每级产量。省略这三项时使用实际矿种匹配的金属粒和配方的 `amount`。

`magnetic_pull` 使用 `scope.magnetic_pull` 配置持续时间、基础半径与力度，也可分别指定材料模型。指南针强化采用主部件的磁性参数。材料与指南针强化共存时优先取较高等级，同级采用材料设定。持用触发的时长、半径与力度会随状态保存。整件工具投出时记录该装备的有效磁性，飞行和返回期间从工具当前位置吸引掉落物。物品的拾取归属和延迟由游戏继续处理。

`supplied_repair` 每秒检查快捷栏中的补给，为快捷栏、副手和穿戴中的装备修补。通过 `equipped.maintenance.repair_supply` 声明 `item_tag`、`block_tag` 或供给装备的 `equipment_material`。`ticks_per_point` 是一份补给修复一点耐久所需的时间，`block_units` 是一块补给的折算份数，`minimum_wear` 是开始修补的磨损比例。三项都可改用材料模型。系统按补给总量和词条等级算实际修补量，同一件装备上的补给规则取当次修补量的最高值。补给保留在快捷栏。

`spell_damage` 影响 `forgebound:spell` 标签中的法术伤害，按双手适用装备中的最高加成结算。`powered_damage` 使用自身的 FE 磨损计费。弓弩发射时记录弓弩的通量增伤，整件被投掷的装备记录自身加成，并在命中时检查电量。两种来源都有效时取较高加成。两类动作都可用 `scope.damage_stat` 读取每级的材料加成，`amount` 可指定默认加成。`shield_pierce` 使用 `chance` 或 `scope.chance_stat`，只在目标实际挡下伤害时判定。弹射物记录发射时的加成或概率。

`wear_curve` 使用 `equipped.maintenance.wear_curve` 定义每级的带符号系数。石缚为正，锯齿为负。部件按实际装入的槽位贡献系数，生效的装备定义和付费强化补入附加等级，总和除以部件数量后进入现有磨损公式。

`block_inspection` 在手持适用装备或戴头盔时提供方块勘测。勘测沿用现有的方块互动距离与机器读数，在 Jade 可用时显示在原有提示中。

`durability_protection` 让适用工具、武器和护甲通过原版免损耗组件保护耐久。材料或强化失效时，只撤下引擎自己添加的组件。弹药继续按储备量和各自的回收规则结算。

`reduce_wear` 配合 `worn_durability` 使用当前已损失的耐久比例缩放每点减免概率。`save_wear` 的 `scope.extra_wear_chance` 可为同一次消耗增加翻倍结果，翻倍与免除概率之和最多为 1。`combo_damage` 的 `scope.wear_every_hits` 可按有效连击层数增加耐久消耗。`chance_damage` 的 `scope.fixed_strike_damage` 让命中加成按固定伤害点数结算。

`combo_damage` 可用 `scope.target_streak` 把连击层数记录在受伤目标身上，命中同一目标的装备按相同词条 ID 共享记录。`scope.fixed_strike_damage` 可让普通连击和目标连击使用固定伤害。`multishot` 设置 `scope.ammo_multishot: true` 后，由箭矢或弩箭上的词条决定分裂概率和额外数量，发射采用共用的弹药付款和回收规则。

已装部件可以在 `trait_stat_modifiers` 使用 `assembly_mode`。同材料组合选取拥有该特性的最强材料组，按 `matching_material` 和实际安装件数结算。需要真实复合箭芯时使用 `fitted_bolt_core`。两者共用既有属性与耐久计算，保留部件记录和逐级上限。

随身效果使用 `pickup_reach`、`shorten_harmful`、`consumed_duration`、`cleanse`、`held_light` 与 `radiance`。其中清除状态用 `interval_ticks`，黑暗照明用 `when: "low_light"`，辉耀让命中的亡灵燃烧 `equipped.burn_ticks` 刻。照明走原生光照，拾取走原生物品拾取。穿戴护甲的 `dodge_once` 可设置受击条件和冷却，冷却随角色保存。`ignore_haste` 抵消急迫对采掘速度的加成，保留潮涌能量提供的加速。 [词条字段](../../sdk/schemas/forgebound-v1.schema.json)

使用 `soul_collect` 和 `when: "kill"` 可从使用装备的近战击杀储存灵魂。`amount` 为每次获得的整数数量，`reserve.capacity` 为装备上限，`reserve.repair_points` 为在工位消耗一个灵魂修复的耐久。维修只放装备，取走成品时扣除灵魂。将 `repair_points` 设为 0 时，装备仍可储存灵魂。`death_xp` 的 `amount` 为死亡后保留的总经验比例，角色复活后领取一次。

将 `reserve.repair_batch` 设为正数并填入 `repair_points` 后，装备取得灵魂时可自动花费对应数量修复耐久。每次击杀最多触发一次，`repair_batch` 不能高于储存上限。

`energy_reserve` 的 `reserve.capacity` 声明装备自带的 FE 容量，可用 `reserve.capacity_stat` 引用部件模型。`energy_capacity` 的 `amount` 为附加比例，可用 `scope.amount_stat` 计算，作用于自带容量和安装的电池。容量下降时，多出的电量随装备暂存。当耗电或恢复容量腾出空间时，装备会自动将暂存电量补入可用容量。

`power_pulse` 用 `combat.energy` 声明每级基础耗费，按主部件的能效计算实际 FE。装备详情显示结算用量，通用配方页显示基础耗费。脉冲命中生效后完成结算，取消时按原扣费退回 FE。

`repair_tick` 可用 `when: "out_of_combat"` 和 `interval_ticks` 设置脱战修复间隔。装备分别记录每条定时修复上次生效的时间。钢叶耗材维修使用 `forgebound:steeleaf_refill`。`cooling` 在耐久耗尽时停用装备，经过 `interval_ticks` 后恢复 `amount` 比例的最大耐久。玩家背包内的冷却装备可以在到期时恢复。

`consumption_copy` 以 `chance` 概率在完成饮食后复制一份有效食物或药水。`projectile_deflect` 使用相同的概率字段弹开箭。`reflect_knockback` 的 `amount` 指成功近战受击时返还给攻击者的击退比例。防御词条使用 `held_or_worn: true` 可允许手持生效。 [词条字段](../../sdk/schemas/forgebound-v1.schema.json)

`hit_variant` 在有效命中后按 `chance` 判定，并从 `variants` 等概率抽取一项。元素伤害和碎片用 `impact` 与 `amount`，附加状态还需要 `effect` 与 `duration_ticks`。治疗和反噬对装备使用者生效。投射物保留发射时的词条，服务端重载后新发射的投射物使用新的配置。`void_pull` 的 `amount` 是向下速度的绝对值。`reactive_blast` 使用 `when: "attack"`，并通过 `combat.radius` 和 `combat.targets` 限制受击时冲击的敌对生物。

`aura` 用 `aura.effect`、`radius` 和 `targets` 描述附近效果。作物使用正常施肥流程，友善动物可恢复生命或向玩家移动。`calm_mobs` 使用 `radius` 设定怪物主动发现玩家的距离。`heat_furnaces` 的 `amount` 是每次增加的整刻进度。原版熔炉类容器和铸魂热处理炉在正常工艺中结算用料与产物。周期性效果用 `interval_ticks` 设置间隔，最短为 20 刻。 [词条字段](../../sdk/schemas/forgebound-v1.schema.json)

`build_speed` 缩短另一只手成功放置方块后的间隔。`enchant_level` 增加现有非诅咒附魔的有效等级，附魔的保存值用于后续附魔和工作台处理。`lava_mining` 抵消身处熔岩时浮空挖掘的减速。`crit_warning` 在满足原版跳劈暴击条件时显示提示。

`stat_shift` 每隔 `interval_ticks` 选择一项适用属性加成，`stat_fluctuation` 在各项适用属性上按设定幅度正负浮动。暴击将伤害的这部分浮动乘二。`luck` 的 `amount` 是幸运系数 L，用 `p + L × p × (1 − p)` 调整材料效果的触发概率。弓弩的概率和伤害调整随发射记录保存。

`luck`、`loot_luck` 和 `fishing` 可用 `scope.amount_stat` 从生效部件读取幸运系数、掉落等级和鱼钩收线伤害。掉落幸运按整级应用。弓弩在发射时记录发射器和弹药中的最高值，钓鱼时分开读取鱼钩的海之眷顾和玩家的原版幸运属性。

抛出浮漂时，鱼钩记录适用于远程攻击的伤害和词条。钩住生物后收线才结算伤害及对应效果。喷溅和熔炼等储液效果使用仍在手中的抛竿装备，消耗耐久的吸血也从该装备扣除。切换走抛竿装备后，鱼钩无法结算此次攻击。

`teleport` 使用 `when: "sneaking"`，由潜行时向空处右键触发，沿当前视线寻找可立足的点。`meteor` 使用 `duration_ticks` 定义落下时间，并通过 `combat.radius` 与 `combat.targets` 限制冲击。`momentum` 根据 `movement.distance` 累积水平移动，停步 `movement.settle_ticks` 后释放，之后进入 `interval_ticks` 冷却。 [词条字段](../../sdk/schemas/forgebound-v1.schema.json)

用 `forgebound:part_building` 做模板加工，用 `forgebound:melting`、`forgebound:casting` 和 `forgebound:alloy` 声明本体冶金配方。原料可用 Minecraft 与 NeoForge 的物品标签。为原料、部件和装备使用一致的 ID，按示例声明 `forgebound:part_definition`。百科读取服务端实际加载的配方与装配定义。

部件加工台先按模板、材料和投入数量找出能做的配方，再选数据包优先级最高的一条。同一级有多条配方同时成立时，工位保留材料并等待配置消歧。造价与配方目录以实际单批用量执行同一套匹配。

部件浇铸组可设置 `casting_only: true`。该组成功生成的浇铸组合使用浇铸台，本体的默认模板加工随之关闭。以同种材料作为首次制模样件的组合需要先取得样件。整合包可以通过自己的 `forgebound:part_building` 配方为指定部件提供加工路线。

部件铸造可用 `forms_from` 复用已有铸模。外部熔液在 `ingot_amount` 声明每锭 mB，缺省为铸魂的 144 mB。盾牌和弩箭芯可用 `metals_from` 复用同一熔液列表，弩箭芯可用 `rods_from` 复用已有杆材。铸造部件记录实际流体及用量，回炉按付款流体查找配方，返还量以实际投入和当前配方上限为准。

旧部件的熔炼配方可以设置 `match_cast_charge`。有铸造记录时，该配方只匹配相同熔液和足够的投入量。整合包显式配方照常优先。

铸盾和重镀将投入的熔液记录在盾板槽。重镀从存档读取盾芯，保留其定义、投入记录、装备磨损和强化。复合弩箭芯保存外壳和已铸芯杆各自的投入记录，换件时随原部件返还。旧版单层铸造记录可直接读取。

同 ID 的数据包部件可以改用作者的计算模型。材料、部件角色和模板相符时，该部件会沿用通用加工路线，并使用新模型进入装配。作者提供的加工配方优先。维修先查显式维修标签和经典材料单位，再按已装部件的材料 ID 匹配原料。只识别到一个相同材料时，可以使用该原料维修数据包部件。

## 校验、计算与纹理

解包 SDK 后，可用示例工程的 Wrapper 运行工具工程。下面以 SDK 根目录为当前目录。命令里的数据包和输入输出路径使用绝对路径。Windows 使用对应的 `gradlew.bat`。

```bash
examples/java-addon/gradlew -p tools checkPack -PpackDir=/workspace/my-pack
examples/java-addon/gradlew -p tools verifySchemas
examples/java-addon/gradlew -p tools newMaterial -PpackDir=/workspace/my-pack -PmaterialId=example:copper_sample -PmaterialCategory=metal
examples/java-addon/gradlew -p tools tintLayer -PtextureInput=/workspace/head_gray.png -PtextureOutput=/workspace/head_copper.png -PtextureColor=C87949
```

`tools/schemas/` 提供数据类型的 JSON Schema。`checkPack` 校验本体数据、材料转换、调查表、实体熔炼、锻压和高炉配方、作物规则、联结材料别名和机器造价格式，也检查 `elements.json` 的原子序数和元素符号是否重复，以及 `acquisition_balance.json` 的档位顺序、区间和模型归属。报错会标出文件和字段路径。

输出将通过结构检查的定义、跳过的未知类别和仅解析语法的其他 JSON 分开计数。遇到 `Skipped` 非零时，按所列类别核对 SDK 支持范围。注册表引用、继承、配方解码和跨文件约束仍需由游戏加载验证。

`verifySchemas` 核对各类数据的独立 Schema 入口，并运行随包的正确和错误样本。可在源码工程使用 `.\gradlew.bat -p sdk verifySchemas`。全局表应放在 `data/forgebound/forgebound/elements.json` 和 `data/forgebound/forgebound/acquisition_balance.json`。单个材料的调整优先使用对应的局部覆盖文件。

神化注魔造价可用 `data/<命名空间>/forgebound/acquisition_infusion_setups/<布局>.json` 指定附魔台的书架，例如 `{"shelves":{"minecraft:bookshelf":15}}`。每种书架数量为正整数，合计最多 32 个位置。提供布局后只核对指定布局，服务端根据当前包中注册的书架属性和生效配方判定可用性。

材料生成任务写入空观测集。贴图工具对提供的灰度层做 RGB 着色并保留透明度。部件图片的图集 ID 省略 `textures/` 与 `.png`。

机器造价格式声明已生效配方的字段位置。`result` 指向结果字段，有列表时设置 `result_list`。结果使用标签时可设置 `tagged_result`。`result_kind` 和各输入的 `kind` 支持 `item`、`fluid`、`chemical` 和 `auto`。`inputs` 列出消耗字段，支持列表和可选字段。物品读取 `count` 指定的字段，流体和化学品读取 `amount`。可用 `consumed_when` 指定配方中的布尔字段，字段为真时才计入耗材，例如浇铸的 `consume_mold`。`process` 是 0 至 4 的加工档增量，默认 1。显式的 `acquisition_costs` 和最终固定数值优先。

`tag_result_selection` 跟随机器的产物选择规则。`first` 取标签顺序中的首项，`first_source` 取首个源流体，`prefer_source` 在没有源流体时取标签首项。`immersive_engineering` 使用沉浸工程的启动配置 `preferredOres`，`ender_io` 使用 Ender IO 的标签物品选择，包括其 Almost Unified 联动。这些选择均要求 `tagged_result: true`，源流体策略还要求 `result_kind: "fluid"`。默认 `all` 保留标签候选组，沿用通用造价规则。

列表产物包含外层对象时，`result_entry` 指定内层产物字段，外层 `chance` 仍用于判断固定产物。多个固定条目产出同一种物品时合计数量。`when` 的 `field` 与 `equals` 按配方的文本字段选择路线，例如储罐的 `mode`。

`result_default_count` 可指定配方省略产量时的原生默认值。流体输入可直接使用 `#` 开头的标签 ID。特殊机器可声明 `result_policy`，`oritech_refinery` 按模块记录出料，`actually_additions_crusher` 跟随原机的两路出料方式。

流体路线可用 `reagent_yield` 指定试剂倍率，包括注册的物品数据映射 `data_map`、两个试剂标签字段 `tags` 和罐体积上限 `capacity`。每种试剂按一件消耗，倍率来自同一次数据包重载的有效数据。

多个加工方向或由不同字段给定的固定产物可用 `routes` 分别声明。`result`、`field` 和布尔开关可通过点号访问嵌套字段。当列表中有多个固定产物时设置 `result_list: true` 与 `coproducts: true`，每个产物分别按整批投入计价。杂酚油的 `creosote` 是纯数值字段，需通过 `result_id` 与资源类型指定产物。`skip_when` 可排除布尔字段为真的配方，例如只用于续做的 `resume_only`。

`retained: true` 表示输入只参与可获取性和档位判断，投入当量为零。`retain_unless_false` 用于默认保留且可消耗的原料，它指向一个布尔字段。默认保留模具的固化器用它读取 `keep_item`。

`retain_when` 要求指定布尔字段为真时保留原料，部署器用它读取 `keep_held_item`。字段路径可用数字访问数组元素，例如 `ingredients.1` 读取第二项。

`retain_unless_true` 在开关缺省或为假时保留原料，铸造可用它读取 `consume_cast` 或 `mold_consumed`。

`sequence` 用 `steps`、`loops` 指定步骤与循环数字段，`stages` 按步骤的配方类型声明额外耗材和 `minimum_tier`。根路线的 `inputs` 只计一次，各步骤的消耗按轮数计量。装配序列的结果列表是互斥的加权候选，同一种成品按所有正权重候选中的最小产量计算。

有逐刻耗量的配方在 `tick_usage` 指定 `base_ticks` 或 `duration_field`，并把按速率消耗的输入标记为 `per_tick: true`。开关 `flag` 默认为 `per_tick_usage`，空字符串表示始终计时。存在有效时长字段时优先用字段值，其次用明确设置的基准刻数。报告的 `acquisition_basis` 在这类配方后记录所用刻数。

`minimum_tier` 声明设备门槛，范围为 1 至 5，默认 1。配方取可用原料和前置设备中的最高档，应用声明的 `process` 加工增量，再与设备门槛取高值。对同阶段的连续加工，可将 `process` 设为 0 并声明设备门槛。

单位成本沿生产链累计消耗，并按期望产量折算。可复用的设备和模具参与可达性判断，批次用量影响单位成本和同档路线选择。可逆的压缩、拆块和同材标签替代沿用已有产源。查询单位成本时使用当前服务端配方计算，结果随目录缓存。`acquisition_costs` 可选的 `unit_cost` 为有限非负值，用于显式指定单位成本，并传导到下游配方。

带有内置玩法档位的材料在自动报价时使用该档位作为属性区间上限。显式配置 `acquisition_costs` 时，指定的档位同时用于造价和属性区间。可进一步用 `stat_positions` 调整各项属性。

`tier_requirements` 可根据同一配方中的字段提高设备门槛。每条指定 `field`、`tier`，以及文本匹配 `equals` 或数值下限 `at_least`。引擎取基础门槛和全部适用规则中的最高档。

`acquisition_recipe_groups` 用 `format` 声明共用的配方格式，用 `machines` 为多个序列化器分别设置设备门槛。较高数据包优先级先决定规则，同优先级的单独机器文件可覆盖共用组。`condition_list` 可标记需要机器运行环境的条件字段，字段有条件时该组按显式造价设置处理。

同一个字段既可写单项也可写数组时，输入使用 `list_or_single`，产物使用 `result_list_or_single` 和 `result_list`。现代工业化的 `amount` 通过 `count` 或 `result_count` 读取，并支持多栈用量。输入的 `probability` 指定概率字段。零概率是保留前置，一是固定消耗，其他消耗几率由整合包显式定价。产物的 `result_probability` 只计入固定产物。

Productive Metalworks 的熔炼通过 `heat_supply` 指定液体数据映射 `fuel_map`、方块线圈数据映射 `power_map`、液体加热器 `liquid_heater` 和配方的最低热值字段 `minimum_temperature`。每种实际热源建立独立路线。液体耗量按整批固定产量折算，适用的供电线圈作为保留前置。

单项数值分析使用服务端 `/forgebound material <material> <part_model>` 或 API 的 `catalog.evaluate`。批量报告由同一引擎生成，保存在世界目录的 `forgebound-reports/` 下。

- `/forgebound balance materials forgebound:common_metal_head` 对照所有可用预设中的材料数值、固定值、回退属性和适用限制。命令末尾可列出要比较的预设 ID。
- `/forgebound balance equipment forgebound:classic forgebound:hybrid` 导出背包和装备栏中的模块化装备，包含存档耐久、近战攻速、已装部件，以及各预设重算的基础装配值和适用手柄攻速倍率。省略预设参数时比较全部预设。
- `/forgebound balance coverage` 扫描全部调查材料，记录参考材料、当前实例可用原料以及身份待核的条目。

批量对比沿用当前已加载的服务端覆盖配置。对比期间保持服务器使用的预设、装备状态和数据快照。

`metallurgy` 返回启用的通用路线，回炉展示该模板的最高返还量。`meltingFor` 与熔炉共用配方选择顺序，先按原料与数据包优先级确定配方，再检查给定炉温。温度达到门槛时返回该配方。生成的部件回炉配方读取单件浇铸用量，实铸量较少时按实际量返回。

装有 KubeJS 的整合包也可向同一数据格式生成配方。SDK 的 `tools/kubejs/server_scripts/` 附有可选脚本。启用前面的陶瓷数据包后，把脚本复制到服务端的 `kubejs/server_scripts/`。脚本注册 `kubejs:forgebound_white_ceramic_head`。用铲模板和一块白色陶瓦可在部件加工台制作陶瓷铲头。该流程已在 Minecraft 1.21.1、NeoForge 21.1.264 和 KubeJS 2101.7.2-build.381 的专服验证。纯数据包示例使用普通陶瓦。[KubeJS 事件及配方文档](https://kubejs.com/wiki/)

JEI 和 EMI 客户端会显示服务端启用的部件加工、冶炼与合金、铸造配方。机械锻压随本体显示，安装冶金后还会显示高炉热处理。修改数据包或脚本后，使用 `/reload` 可刷新查看器。自定义部件配方优先于相同模板和原料的生成式配方。回炉条目展示模板的最大返还量，实际返还量以部件保存的浇铸用量为准。

使用 JEI 打开工艺工作台时，可以用合成分类的 `+` 按钮将配方放入九宫格。材料可从玩家物品栏及工作台连接的箱子取得。部件加工、装备强化和有物品投料槽的冶金配方可在各自工位放料。强化先将装备放入「修复与强化」页的中央格。浇铸通过模具和流体入口供料。

装备装配的示例由当前加载的器型定义和可制作的部件生成。JEI、EMI 和工匠手册共享这份目录，手册也列出各槽位的可选部件。在装配台或工具锻造台选中相应器型后，可以用配方查看器放入示例部件。取出成品时由工位检查材料与使用条件。

工匠手册和配方查看器按当前可识别的原料展示通用加工。铸造成品预览读取当前配方的实际输入量，回炉条目可按部件 ID 和原熔液查询。重镀预览以配方中的盾板为准，成品的盾芯取自工位投入的盾牌。
