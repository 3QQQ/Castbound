# Phase 0 调查记录

核查时间为 2026-11-29。源码优先指向分支或提交，发布版本优先采用作者发布页。版本号有“源码配置”和“发布记录”两种，分别标明。兼容列指 Minecraft 与加载器，表中的建议均待本项目原型验证。

## 源码复用矩阵

| 对象与证据 | 已核许可证及资源范围 | 可参考模块 | 对 1.21.1 的适配成本、缺口或替代 |
| --- | --- | --- | --- |
| [TConstruct 1](https://github.com/SlimeKnights/TinkersConstruct/tree/9ea7a0e60fe180aff591701b12c89da21da99289) 1.7.10 分支，[1.8.8 发行](https://www.curseforge.com/minecraft/mc-mods/tinkers-construct/files/2264246) | [README](https://github.com/SlimeKnights/TinkersConstruct/blob/9ea7a0e60fe180aff591701b12c89da21da99289/README.md) 声明多数代码为 CC0，重写部分拟用 MIT，贴图和二进制为 CC BY 3.0。逐文件查残留版权、素材署名及来源 | `tconstruct/library/crafting/AlloyMix` 配比、经典装备和工位流程 | 旧 Forge、Mantle、NEI、旧式 NBT。重写注册、合成、渲染和持久化，仅作机制基准。GTNH 有 [1.7.10 维护分支](https://github.com/GTNewHorizons/TinkersConstruct) |
| [TConstruct 2](https://github.com/SlimeKnights/TinkersConstruct/tree/c01173c0408352c50a2e8c5017552323ce42f5b4) 1.12 分支，[1.12.2 的 2.13.0.183 发行](https://www.curseforge.com/minecraft/mc-mods/tinkers-construct/files/all?page=1&pageSize=20&version=1.12.2) | [README](https://github.com/SlimeKnights/TinkersConstruct/blob/c01173c0408352c50a2e8c5017552323ce42f5b4/README.md) 覆盖代码、贴图、二进制的 MIT 声明，资源另列署名 | 材料角色、部件图层、部件替换和特性触发 | 旧 Mantle 和 NBT 架构。现代流程对照 TConstruct 3，经典移植对照 Tinker's Classic |
| [TConstruct 3](https://github.com/SlimeKnights/TinkersConstruct/tree/fd14ac3df222fe86853c53e720463f2ba6ddd4ac) 1.20.1，源码配置 3.12.1 | [MIT](https://github.com/SlimeKnights/TinkersConstruct/blob/fd14ac3df222fe86853c53e720463f2ba6ddd4ac/LICENSE) 与 README 资源声明，保留 [美术署名](https://github.com/SlimeKnights/TinkersConstruct/blob/fd14ac3df222fe86853c53e720463f2ba6ddd4ac/src/main/resources/assets/tconstruct/Credits.txt) | `ModelSpriteProvider`、`TinkerSpriteSourceProvider`、`AbstractMaterialSpriteProvider`，以及工具、强化、熔炼数据格式 | 资产命名、Mantle API 和旧物品持久化须逐处核对。官方 [项目页](https://slimeknights.github.io/projects/) 将 TConstruct 列为 1.20.1，1.21.1 移植另有来源 |
| Mantle [1.7.10](https://github.com/SlimeKnights/Mantle/tree/eca0729231d1abf19902b403682c7a7be6ebf12d)、[1.12](https://github.com/SlimeKnights/Mantle/tree/340a386af51a97efaac0e71a3f1ff87fb267efe9)、[1.20](https://github.com/SlimeKnights/Mantle/tree/4a11cd68fed5393d6a67020dfdf9686c9e1321f7)、[1.21](https://github.com/SlimeKnights/Mantle/tree/f8a2bbfcfd62ddde34bccae612d6d31679b160ad) | 四个分支均有 MIT 声明，后两者有根 LICENSE | 有界流体槽、书籍资源、配方和颜色工具 | [1.21.1 NeoForge 发行 1.12.35](https://modrinth.com/mod/mantle/version/KmCa1VWK)。可评估单元，当前优先 NeoForge 自带组件，避免把 Mantle 接口带入公开 API |
| [Neo Tinkers'](https://github.com/vancevoj/neotinkers/tree/e420064f119b913192b33a255520e0816c335b0d) 1.21.1-main，源码配置 3.12.1 | [MIT](https://github.com/vancevoj/neotinkers/blob/e420064f119b913192b33a255520e0816c335b0d/LICENSE)，沿袭上游素材署名 | 数据组件迁移、菜单、流体进出、旧内容现代验证 | [1.21.1 发布](https://www.curseforge.com/minecraft/mc-mods/neotinkers)要求 Neo Mantle。[发行记录](https://github.com/vancevoj/neotinkers/releases)记有容器破坏掉落修复。适合做物品守恒回归用例，带着整个端口复用会继承其依赖及数据语义 |
| [Tinker's Classic](https://www.curseforge.com/minecraft/mc-mods/tinkers-classic) 0.2.0，1.21.1 NeoForge，项目自述为 TiC 2 方向 | 发布页标 MIT，未找到可对应 0.2.0 的源码和独立资源声明 | 体验对照用，部件、强化、熔炼 | 源版本对应、资源链、启动和维护连续性待核。可用 TConstruct 2 源做直接阅读参考 |
| [Modern Foundry](https://github.com/Modern-Mods/ModernFoundry/tree/409de0199090295f888957396c94b339a3d7bb88) Neo/1.21.1 配置 4.1.8，[公开发行例 4.1.6](https://modrinth.com/mod/modern-foundry/version/AQNC3CFB) | [MIT](https://github.com/Modern-Mods/ModernFoundry/blob/409de0199090295f888957396c94b339a3d7bb88/LICENSE)，含继承署名及第三方资源复核项 | 工件数据组件、熔炼容器、流体和弹体半透明渲染 | [项目 README](https://github.com/Modern-Mods/ModernFoundry/blob/409de0199090295f888957396c94b339a3d7bb88/README.md)记载针对着色器的渲染路径。需分清本分支和另一个游戏版本分支，单项核对依赖和存档结构 |
| [denjiaki 端口](https://github.com/denjiaki/tinkers-construct-neoforge-1.21.1/tree/6e6d367d776e2333a028668604cea44316fc22af)，配置 3.11.2 / 1.21.1 NeoForge | README 明示代码、贴图、二进制 MIT，根 LICENSE 与上游署名同步核查 | 比较现代配方序列化和装备组件转换 | README 给出特定 Mantle 端口坐标，说明背靠端口专用 API。源码版本已确认，持续发布通道待核 |
| [Zazow 移植仓库](https://github.com/Zazow/TinkersConstruct-1.21.1/tree/1c98a9e43115931574b8017193b2c48982aa184d)，配置 3.11.2 / 1.21.1 NeoForge | [MIT](https://github.com/Zazow/TinkersConstruct-1.21.1/blob/1c98a9e43115931574b8017193b2c48982aa184d/LICENSE)，README 声明代码和贴图继承自 SlimeKnights | 移植方案对照候选 | 可用发行和运行深度待核，优先看有活跃发布及文档的 Neo Tinkers' 与 Modern Foundry |
| [Silent Gear](https://github.com/SilentChaos512/Silent-Gear/tree/aa936c3ec4d54ccec0fad178488b60fae0243543) 1.21.1，[4.2.1.1 发行](https://modrinth.com/mod/silent-gear/version/VRVOMdub) | [MIT](https://github.com/SilentChaos512/Silent-Gear/blob/aa936c3ec4d54ccec0fad178488b60fae0243543/LICENSE)，素材需核上游署名 | `GetPropertyModifiersEvent`、材料修饰类型、部件数据、合金加工机 | 同目标平台，接口属于 Silent Gear 和其依赖。材料表现与装备算法可对照，物理属性模型由 DME 自己负责 |
| [Iguanas Tinker Tweaks](https://github.com/SlimeKnights/IguanaTweaksTConstruct/tree/06b6de90c4ffb49418d43ae9e049e5f49cbfe37b) 1.7.10，[发行 2.1.6](https://www.curseforge.com/minecraft/mc-mods/iguanas-tinker-tweaks) | [发布页 CC BY-SA 4.0](https://www.curseforge.com/minecraft/mc-mods/iguanas-tinker-tweaks/license)，所查归档源码根目录无 LICENSE。历史分支资产未获单独授权证据 | 装备经验、开荒门槛、挖掘等级成长 | [GTNH 维护分支](https://github.com/GTNewHorizons/IguanaTweaksTConstruct)仍属于 1.7.10 生态。Progression 自行实现曲线及触发 |
| [ExtraTiC](https://www.curseforge.com/minecraft/mc-mods/extratic) 1.7.10，1.4.6 beta；亦有 1.6.4 | 发布标 All Rights Reserved，未找到可匹配发行的公开授权源码 | 跨模组材质覆盖面和材料识别规则 | 旧 OreDictionary 及外部模组。现代路线用通用标签、明确牌号映射和可选适配器 |
| [PlusTiC](https://github.com/TeamDman/PlusTiC/tree/107f2b7196961b87b7a4db559ff0c703b68067a9) 1.12 系维护分支 | [Apache-2.0](https://github.com/TeamDman/PlusTiC/blob/107f2b7196961b87b7a4db559ff0c703b68067a9/LICENSE.md)，武器贴图有额外贡献者署名 | 可选联动分层，Osmium 等材料的标签映射需求 | 旧类和直接联动维护成本高。原版发行问题见后继作者说明。[Reforged](https://github.com/queengooborg/PlusTiC-Reforged) 是 GPL-3.0 重写，所查主线配置 1.18.2 |
| [Tinkers' Steelworks](https://github.com/Toops/TinkersSteelworks/tree/dcc27aa06e6002acc00d74a47341db607b0e8853)，[历史发布 1.6.4](https://www.curseforge.com/minecraft/mc-mods/tinkers-steelworks/files/all)，源码有 1.7 开发分支 | README 列多数代码 CC BY 3.0。独立资源授权及未覆盖的代码待核 | 高炉、炼钢、储罐与工艺链 | 复用前区分发行和开发分支。旧多方块、流体及合成需迁移。目标版可比照 Productive Metalworks 的熔炼流程 |
| [Tinkers' Mechworks](https://github.com/SlimeKnights/TinkersMechworks/tree/6cd5d9c9eb2314cf82b59b3dd656fe5a09d0b91f) 源码 1.16.5 / 2.2.5，同时有早期版本 | [README](https://github.com/SlimeKnights/TinkersMechworks/blob/6cd5d9c9eb2314cf82b59b3dd656fe5a09d0b91f/README.md) 多数代码 MIT，贴图和二进制 CC BY 3.0 | 红石机械、拉桥、信号与自动化 | 旧事件和方块实体需迁移。Engineering 对照现代 Create 工艺，仍用原生能力接口提供基础自动化 |
| [Tinkers' Defense](https://github.com/KryptonCaptain/Tinkers-Defense/tree/a7ea7c80bff70096191fd772a0416aec15d41a69) 1.7.10 Forge 工程 | 根目录的 FML 许可证覆盖 FML，未查到足以覆盖该版本模组主体及贴图的声明 | 盾牌形制与格挡角色 | [GTNH 维护版本](https://github.com/GTNewHorizons/Tinkers-Defense)仍是 1.7.10。现代格挡事件和攻击冷却需重新设计 |
| [Construct's Armory](https://github.com/illusivesoulworks/constructsarmory/tree/3622f5329853f30ca017c43de6b3f78219792497)，[1.12.2 1.2.5.10、1.16.5 alpha](https://www.curseforge.com/minecraft/mc-mods/constructs-armory) | 所查源码为 LGPL-3.0-or-later。发布页注明部分代码和素材改自 MIT 上游。具体素材来源和适用许可按文件待核 | 甲胄部件、特性、受击及强化 | 两代都绑定相应匠魂。Arsenal 可参考 3 代官方模块化护甲与 1.21.1 端口，用独立属性层 |
| [Tinkers' Tool Leveling](https://github.com/SlimeKnights/TinkersToolLeveling/tree/5d7a2c96801fc539397e94bd9da671aa293b484e)，1.12.2 / [1.1.0](https://www.curseforge.com/minecraft/mc-mods/tinkers-tool-leveling) | MIT，所查源码已归档。音效和文本单列资源复核 | XP 事件、升阶和奖励配置 | 无上限送强化槽会改变整体平衡，现代替代为 Levelling Addon 等；Progression 默认策略待决 |
| [Tinkers' Levelling Addon](https://github.com/Pyre540/tinkers-levelling-addon/tree/759d2b0726bb17fd9ae9046e94ebdd3eac66434c)，[1.20.1 / 1.5.0](https://www.curseforge.com/minecraft/mc-mods/tinkers-levelling-addon) | MIT，README 列铃声和部分消息取自 Tool Leveling | 配置化升级奖励、工具状态、按用途计 XP | 仍依赖旧版本匠魂；发布方明确 1.16 和 1.18 不再更新。可在新组件模型下测试奖励和换件漏洞 |
| [Tinkers' Things](https://github.com/SlimeKnights/TinkersThings/tree/97cb9e6fe2d7a332ff918899b013c85ebdcc1610)，1.20 分支，[1.20.1 更新](https://slimeknights.github.io/posts/2026/09/22/just-enough-update/) | MIT，依赖及复用的资源逐文件核 | JSON 工具定义、换图层、样例数据包与配方查看 | 依赖 Json Things 和匠魂的具体数据格式。Castbound 可保留数据包建装定义这一入口 |
| [TiC Tooltips](https://github.com/squeek502/TiC-Tooltips/tree/1e6b0595e622526d0b85f55abfcfbbaf01c3d382)，1.7.10；构建引用 TiC 1.8.4 | Unlicense，未查到可直接用于发行的独立图形资源 | 工具属性、食材式材料提示、详情层级 | 旧事件与格式化体系。现代参考原生组件和 JEI/EMI 插件 |
| [Productive Metalworks](https://github.com/JDKDigital/productivemetalworks/tree/dev-1.21.1)，1.21.1 / [1.15.1](https://www.curseforge.com/minecraft/mc-mods/productive-metalworks) | All Rights Reserved，源码可读 | 现代玩法比较，熔炼、流体和自动浇铸 | 可作旧冶金玩法的同代对照。具体兼容仅在同时安装的隔离实例验证 |

技术限制按三类记录。旧平台的注册、NBT、流体单位和物品标签迁移是确定的工作量。维护或发布页明确列出的掉落问题只作为已修复或待回归案例。较旧源码在 1.21.1 的实际缺陷、性能和可维护性需先做局部原型，现阶段仍为待验。

## 玩法继承矩阵

| 玩家流程 | 玩法证据 | Castbound 候选落点 | 待确认冲突 |
| --- | --- | --- | --- |
| 开荒制件和装配 | TiC 1 的模板、部件台、工具台及 TiC 2 的两档装备 | Core 基础少部件，高级多部件。首条装备链用镐验证 | 木石能否起步、部件能否无损替换、破损时能否操作 |
| 材料与装备差异 | TiC 2 的材料部件属性，TiC 3 的数据定义和材料特性 | Core 由材料状态与部件模型共同计算。装备保存部件 ID，特性与强化分开 | 强度与耐久的归一化，挖掘许可由标签、科技门槛还是材料决定 |
| 强化与成长 | TiC 1 自由强化，TiC 3 分类槽，Iguana 与两个 Levelling 项目 | Core 红石、石英、钻石、修复和能力槽。Progression 管 XP 与专精 | 自由槽对能力槽的权限、纸质额外槽、随机奖励与上限、电力和修复叠加 |
| 冶炼与铸造 | TiC 小型熔炉和冶炼炉流程，Steelworks 高炉与钢工艺 | Core 管基础熔融、合金和定量浇铸。Metallurgy 增加热处理状态、温区、炼钢 | 温度资源消耗、液量换算、矿物初始倍率、跨模组流体能否混用 |
| 战斗与护甲 | TiC 1 经典近战与弹药，TiC 3 现代装备，Defense 与 Armory 扩展 | Core 验证近战通用接口，Arsenal 扩展长柄、弓弩、护甲和盾牌 | 1.21.1 冷却、破盾、投射物堆叠和无限弹药边界 |
| 自动化 | Mechworks 的机械及信号，Productive Metalworks 等现代铸造 | Engineering 管自动浇铸、红石和锻打。Core 提供一致的流体和物品接口 | 批量生产吞吐保障、配方提交和失败回滚 |
| 跨模组 | ExtraTiC / PlusTiC 数据覆盖、Silent Gear 材料配置 | Integration 识别通用标签，通过显式定义启用虚构材料和电力装备 | 同名钢种、标签冲突、未知材料默认禁止还是候选提示 |
| 内容与百科 | Tinkers' Things 的数据定义、TiC Tooltips 的即时提示 | Core 将现有计算 trace 扩展为百科详情，附属补充图文和能力定义 | 客户端同步粒度，翻译和缺失信息展示 |

上游玩法文档可用于复核阶段边界。工具升级与工具经验来自不同系统，TConstruct 3 文档也把部分旧工具移至附属。 [三代变化](https://slimeknights.github.io/docs/whats-new/) · [移出主体的内容](https://slimeknights.github.io/docs/removed/) · [Tinkers' Things 数据驱动说明](https://slimeknights.github.io/posts/2023/01/22/tinkers-things/)

## 跨模组版本核查

这里记录作者发布渠道中可定位的 1.21.1 NeoForge 文件，作为后续适配起点。联动建议为待验设计。

| 对象 | 发布证据与联动候选 |
| --- | --- |
| Mekanism | [10.7.19.85](https://modrinth.com/mod/mekanism/version/5KzzycBT)。锭、粉、常见合金标签，FE 装备先走原生能量能力 |
| Thermal Series | [CoFH 下载页](https://teamcofh.com/downloads/)与 [Thermal Foundation](https://www.curseforge.com/minecraft/mc-mods/thermal-foundation)可核到 1.20.1；未核到官方 1.21.1 Foundation。暂保留通用标签兼容 |
| Create | [6.0.10](https://modrinth.com/mod/create/version/UjX6dr61)。压片与工艺配方可选桥接 |
| Immersive Engineering | [12.4.2-194](https://modrinth.com/mod/immersiveengineering/version/uNRARSH2)。钢、板材、燃料或供能桥接 |
| GregTech 系 | [GregTech CEu Modern 7.0.2](https://modrinth.com/mod/gregtechceu-modern/version/iFPVZs0V)。区分牌号和冶炼进度；[Modern Industrialization 2.5.14](https://modrinth.com/mod/modern-industrialization/version/RlOkEiCK)可作独立同类联动 |
| IndustrialCraft 系 | [IC2 Classic 的 1.19.2 文件](https://www.curseforge.com/minecraft/mc-mods/ic2-classic/files/all)与 [IC2 Nostalgia 的 1.21.1 NeoForge 文件](https://www.curseforge.com/minecraft/mc-mods/industrial-craft-2-nostalgia/files/9205496)是不同项目。明确验证候选的能量语义，再定是否接入 |
| Applied Energistics 2 | [19.2.20](https://modrinth.com/mod/ae2/version/7Ac6mXbf)。物品或流体走正常接口，赛特斯材料走显式映射 |
| Botania | 原项目未核到 1.21.1 NeoForge 发行。[Botania Revived](https://www.curseforge.com/minecraft/mc-mods/botania-revived/files/9379207)有对应发行，[源码](https://github.com/Velron-Devs/Botania-Revived/tree/Neo/1.21.1)明确为移植。魔钢、泰拉钢择确认的适配对象 |
| Ars Nouveau | [5.13.5](https://modrinth.com/mod/ars-nouveau/version/ALmdjtiq)。奥术材料和能力扩展 |
| Twilight Forest | [4.8.3345](https://www.curseforge.com/minecraft/mc-mods/the-twilight-forest/files/7797302)。钢叶、炽铁等虚构材料需要明示数据 |
| Farmer's Delight | [1.3.4](https://modrinth.com/mod/farmers-delight/version/XTVZDOol)。农具、作物与工具标签 |
| Curios | [9.6.1](https://modrinth.com/mod/curios/version/8lywiRts)。可选饰品槽，不作为基础装备依赖 |
| JEI / EMI | [JEI 19.76.1.483](https://modrinth.com/mod/jei/version/bePda9En)与 [EMI 1.1.24](https://modrinth.com/mod/emi/version/5sIPA1To)。独立配方查看器适配 |
| KubeJS | [2101.7.2-build.381](https://modrinth.com/mod/kubejs/version/GDXCpKlp)。数据包加载稳定后，再暴露受控的脚本构建接口 |
