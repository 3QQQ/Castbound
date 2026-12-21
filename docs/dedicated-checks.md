# 隔离专服回归

此测试模块面向开发用的 Minecraft 1.21.1 NeoForge 专服。它在复制的世界中放方块、修改模拟玩家背包、执行配方、保存样本并结束进程。不要装进正常游玩的客户端或正式服。运行包和 SDK 都不包含测试模块。

## 准备

1. 用 JDK 21 在工程目录执行 `.\gradlew.bat runtimeBundle qaJar`。测试 JAR 在 `build/qa/castbound-server-qa.jar`，对应源码在 [src/qa](../src/qa)。
2. 准备一个可独立启动的测试专服，绑定本机回环地址，使用未占用端口。用测试包的本体与成长、冶金，保留原有模组、配置、标签、脚本和地图数据。先备份这个隔离世界。切换版本时只保留一套铸魂 JAR。
3. 把测试 JAR 放入测试服的 `mods`。下面以测试服中的 `qa-world` 地图副本为例。在其目录中新建 `forgebound-qa/disposable` 空文件。测试模块通过这个标记确认目标是可用的测试副本。没有设置测试阶段时，模块不执行检查。
4. 在测试服目录运行以下示例。按专服的实际安装版本选择参数文件。建议使用与整合包原本相同的 JVM 内存设置。

```powershell
java '-Dforgebound.qa=service' '@libraries/net/neoforged/neoforge/21.1.265/win_args.txt' nogui --world qa-world
```

## 按变更选择阶段

下表的阶段名用于替换 JVM 参数中的 `service`。每次启动执行一个阶段。

| 阶段 | 环境和范围 |
| --- | --- |
| `installation` | 独立空服只装本体和测试模块时不传附属参数。单装或组合时用 `-Dforgebound.qa.addons=progression,metallurgy` 等列出实际安装的附属。0.1.2 本体加 `-Dforgebound.qa.merged=true` 检查六个内置命名空间和独立模组列表。检查附属列表、依赖兼容性、木镐装配、强化和机器目录。 |
| `extensions` | 使用与 `installation` 相同的附属列表。按已装模块检查浇铸成品、两本手册预览、充能消耗、比较器、罗盘和农艺。用 `-Dforgebound.qa.addonVersion=0.1.2` 核对这一批的附属版本。不同版本可分别指定 `-Dforgebound.qa.forgebound_progression.version` 和 `-Dforgebound.qa.forgebound_metallurgy.version`，不与本体版本绑定。 |
| `focus_seed` | 用本体和成长 0.1.2、Hybrid 默认配置，采掘得到 3 级铜镐，再选择采掘并练习 4 次。关服后为下面每组各复制一份此测试世界。 |
| `focus` | 使用成长 0.1.3 和本体 0.1.2，验证旧记录、预览、切换费用和采掘、近战、射击、护甲、盾牌各档收益。 |
| `focus_custom` | 在旧档副本使用 `[focus]`，最低 8 点、倍率 3、单次上限 2、改选 3 级。挖速、战斗、护甲、盾牌满档依次为 20、12、8、16（百分数）。 |
| `focus_curve` | 将成长附属的 `classic.json` 作为测试数据包中的 `data/forgebound/forgebound/progression_curves/hybrid.json`，验证铜镐、大锤的门槛，以及近战高伤害的熟练度上限。 |
| `focus_switch` | 使用旧档副本，改选费用依次设为 2、4、6、8、10 级，保留比例 75%。核对各阶预览、余额不足、来回改选和装备数据。 |
| `focus_save`、`focus_restore` | 最低 33 点、倍率 0，保留默认五档费用与 50% 熟练度。先验来回改选、非整除分段、超额旧点数和创造预览，再实际改选、保存。用同一副本重启检查改选结果。 |
| `merged_catalog` | 对照实际服务端目录，逐一核对内置六组手册的图标和配方链接、采掘与通量电池标签。另可配合 Ars Nouveau 5.13.5 检查附魔师之盾配方启用条件。 |
| `paths`、`paths_restore` | 复制 focus_seed 的旧档，验证免费迁入、替换目标、重复确认、改选、范围筛选，再用同一世界重启。 |
| `paths_tiers`、`paths_service` | 使用默认配置，分别验证五档费用、维修强化及换头与范围计分。 |
| `arts_melee`、`arts_restore` | 复制旧训练世界，在副本测试分阵、突进、撤步、拒进、对刺、推挡。使用同一个副本重启，读取木桶中的西洋剑和对刺专精。 |
| `arts_ranged`、`arts_defense` | 测试命中后快射只加速一次、测距、追投、转火、盾牌截矢，以及四个穿戴部位的条件效果。 |
| `arts_area`、`arts_crops` | 检查开沟朝向、留矿过滤、副手样品保护、选收样品记忆和过期回退。 |
| `arts_catalog` | 从服务端有效装配目录、创造栏样品和旅行装备取得成品，在副本中赋予训练状态，验证选项、弹药及农具限制、预览不改写物品和网络编解码。 |
| `arts_travel`、`arts_travel_restore` | 选择四件旅行装备的八个分支，检查移动计分、停步、地下照明、水平收势和存档读取。 |
| `arts_travel_water` | 使用真实水域、上岸及游泳状态，验证实际付费的水上行走强化才会显示联动。 |
| `arts_newwork` | 核对平整标高、护田、剥皮、定样预览及矿物过滤。 |
| `arts_loadout` | 实际库存中的弩箭材料优选、副手优先、弩箭压制和匕首投掷衔接。 |
| `arts_balance_cost`、`arts_balance_curve` | 遍历实际成品样品，分别按线性和装备成长曲线验收全部 53 条路线的初选、五档报价、精通改选和点数保留，记录成本矩阵。 |
| `arts_balance_combat`、`arts_balance_guard` | 石英、红石、兵装训练、处决、反击、扎根、快射，检测专精总倍率预算与实际分伤付款。 |
| `arts_balance_material` | 全部 203 个关联的零等级、有效等级、多条件首选，真实石缚矿镐的本工具连续挖速。 |
| `arts_balance_custom`、`arts_balance_batch` | 自定义精通门槛、费用曲线、结转比例、倍率预算，单刻多击归并与处决后标记。 |

| `arts_matrix_work`、`arts_matrix_melee`、`arts_matrix_defense`、`arts_matrix_curve` | R5 实际材料四档与混搭，53 条专精实际行为及训练点数。 |
| `arts_matrix_stacked`、`arts_matrix_links`、`arts_matrix_mixedarmor`、`arts_matrix_sweep`、`arts_matrix_ceiling` | R5 高阶强化、神化、兵装、真实材料词条及混搭防具，致死分阵复测与极端培养门槛。 |
| `arts_affinity_core`、`arts_affinity_pack`、`arts_affinity_retry` | R6 实际合法成品、付费强化和弹药词条的全阶段效果，真实多词条共存样品与原材料倍率、守护、旅行机制上限。 |
| `arts_affinity_r7`、`arts_affinity_r7_override`、`arts_affinity_r7_sources` | 仅核对 R6 缺失的真实来源、部件角色、新付费强化、有完整命中条件的成品、自定义覆盖与实际注册的获取配方和掉落表。 |

R4 专精专项使用当时的默认门槛。复核较早的 paths、focus 或 arts 样品时，原样品的熟练度按旧候选版的 32 点最低门槛计算。复用这些脚本时，在隔离世界的 [focus] 段添加 specializationMinimum = 32、specializationKnee = 0、materialTierStep = 0、specializationCeiling = 0，原有更高最低门槛和自定义配置照常计算。
| `paths_old`（R2 本体搭 R3 成长） | 使用本地 R2 包的本体和新版成长，核对缺少扩展事件的兼容路径。 |
| `paths_combat`、`paths_guard`、`paths_range` | 兵装与选修叠加、同队分伤、冷却、近战、空射和贯穿。 |
| `paths_farm`、`paths_work`、`paths_craft` | 普通工序、暗处照明、复植、田锄与收割镰。 |
| `paths_old`、`paths_core`、`paths_override` | 分别用旧档加 0.1.2 本体和新成长、仅新版核心、覆盖镐路线为 gather 并将其联动表设为 forgebound:reinforced 的旧档副本。 |
| `nuggets` | 使用默认配方，安装 JEI、EMI 及其依赖。检查首次启动时金粒、铁粒熔化与浇铸、制作粒铸模，再覆盖铁粒产量、排除金粒并撤回，核对实际选择和液量单位。 |
| `soak` | 全装附属。让四座冶炼炉和四条深层储罐连续铸造线运行 12,000 个游戏刻。中途断电、堵塞、保存并重新读回机器数据，检查金属总量与产量。请留出约十分钟。 |
| `service` | 同装 JEI 与 EMI。用新地图副本检查模板锁定、重复加工、装配、熔金制模、熔铜铸头、换件维修、羽落八件材料分组和拆除。使用 JEI 的服务端匹配与付款、EMI 的填充包。图形端按钮、文字和布局另行实测。 |
| `seed` | 用旧版包制作五件装备并放入木桶，锻压和精炼停在在制状态。需要成长、冶金和机械功能。0.1.1 全装九个 JAR 迁移至 0.1.2 三个 JAR 时，给 `seed`、`restore`、`confirm` 三次启动都加 `-Dforgebound.qa.mergeMigration=true`，检查兵装专精、通量、特性、符文、路标和田锄熟练度。装有神化时还会实际重铸并镶嵌宝石。准备好后备份整个世界。 |
| `restore` | 切换到新版，载入 `seed` 的世界，打开容器、换头、维修、强化，并核对机器满仓恢复。失败后从备份重新复制世界，避免沿用已部分结算的输入。 |
| `confirm` | 在相同新版上再次启动 `restore` 后的世界，核对五件装备和产物余量。 |
| `before`、`after` | 分别跑旧版对照和新版。用相同初始地图副本，检查原始数据、启用覆盖、撤回覆盖三种状态下的材料档位、目录、价格和封包。包含针对水星 Hybrid 的样品断言。 |
| `reload` | 单独测预热、启用覆盖和撤回覆盖。记录墙钟、进程 CPU、主线程 CPU、垃圾回收以及材料和配方数。比较版本时保持硬件、模组、脚本和初始地图一致，避免同时编译或运行其他测试服。 |
| `pricing` | 用后台队列逐项核算当前有档位的材料，检查重复请求、取消和缓存。所用时间包含逐刻提交与等待，不能当作 `/reload` 时间。 |
| `energy` | 在水星副本执行魔法木造价命令，并用联结、Mekanism 和 Powah 的真实电池检查容量门槛、预览、耗电和拆除返还。 |
| `casting` | 在出生点以外的独立区块搭建深层储罐、连续铸造控制器与浇铸台。中途断液、误接另一种熔液、卸载并重新加载区块，再模拟满仓和补液，按最终体积和锭数检查物料守恒。 |
| `capture` | 将生效配方和造价数据写到 `stock.bin.gz`，用于离线定位慢查询。该文件仅用于开发诊断，不包含玩家或世界内容。 |
| `links` | 另装从 SDK 独立构建的示例附属、纯数据包、示例 KubeJS 脚本、JEI、EMI 和冶金。检查勘测镐的采掘回调、两种陶瓷铲头路线及设备配方与浏览器的一致性。 |

需要完整测试包的阶段使用默认样品及配方。若整合包修改了样品或封锁了工位，先查看该世界中生效的配方和进度设置。

## 验收

在日志中查找本次阶段的 `FORGEBOUND QA PASS`，并核对 `qa-world/forgebound-qa/<阶段>.json` 的实际数据。JVM 正常退出也可能是测试失败后主动关服，不能单看进程退出码。对比前保存两版的 JAR 校验值和数据包清单。常规开发不需要逐次重复全部阶段。

测试阶段只用于隔离地图，推荐在构建输出之外保存证据。执行 `gradlew clean` 会清除 `build/`。
