# 美术资源及许可证记录

[0.1.2 资源清单](ASSETS.csv)列出 2,576 份随源码提供的贴图及动画参数，以及构建时从模板生成的 1,381 张装备贴图。每行保留 SHA-256、署名、许可、上游路径或项目内模板和处理方式。对多处使用相同文件的情形，按字节相同的参考文件列出一个来源。生成图的来源指向上游模板在本仓库的位置。实际许可原文随 JAR 一起分发，详见[第三方说明](../THIRD_PARTY_NOTICES.md)。

The [0.1.2 inventory](ASSETS.csv) includes source artwork, animation metadata and generated equipment textures. For identical files the source column identifies one matching reference. Generated rows point back to their templates. See the [credits and license notices](../THIRD_PARTY_NOTICES.md) for the upstream projects and license texts.

成长、冶金的独立图标和随本体保留的六个旧模块图标均由 [CastboundAddonIcons.java](../tools/CastboundAddonIcons.java) 生成，随项目按 MIT 许可分发。

下文保留各批次的核对记录与参考链接。候选资源并非全部随正式包分发。

本轮钢液静止与流动贴图、两份动画元数据和桶图直接复用匠魂 1 固定提交中的同名文件。冶金附属的钴基高温合金使用本体的金属流体注册及现有动画纹理着色，桶模型沿用 NeoForge 流体容器。[钢液原图](https://github.com/SlimeKnights/TinkersConstruct/blob/9ea7a0e60fe180aff591701b12c89da21da99289/resources/assets/tinker/textures/blocks/liquid_steel.png) · [钢桶原图](https://github.com/SlimeKnights/TinkersConstruct/blob/9ea7a0e60fe180aff591701b12c89da21da99289/resources/assets/tinker/textures/items/materials/bucket_steel.png)

## 本轮已进入工程的资源

| 路径或数据 | 来源和使用方式 | 随包告知 |
| --- | --- | --- |
| `gradlew`、`gradlew.bat`、`gradle/wrapper/*` | [NeoForge MDK 固定提交](https://github.com/NeoForgeMDKs/MDK-1.21.1-ModDevGradle/tree/d69737d705926b200c23769f0a674ff6379badb4)，使用原始 Wrapper 文件 | [MIT 模板授权原文](../TEMPLATE_LICENSE.txt)；Wrapper 随自身许可信息 |
| `assets/forgebound/models/item/material_sample.json` | Castbound 采用物品模型并绘制独立的材料样品图标 | 本项目原创，MIT |
| `elements.json`、三个现实材质样例 | 已列数值事实字段和记录级来源 | [内置数据告知](../THIRD_PARTY_NOTICES.md) |
| `assets/forgebound/textures/gui/tinker.png` | 原版匠魂 3 工具站图集，原文件逐字节保存。Castbound 使用其中的工作台、输入槽和背包区域，装配页保留镐头、绑定件和手柄的布局 | SlimeKnights © 2022，MIT。源文件 SHA-256 为 `db597ebec5a5a6cb06e0d702a63ee1a2371f0efb006878e65dc176fac86e8336`。[固定提交的上游图集](https://github.com/SlimeKnights/TinkersConstruct/blob/fd14ac3df222fe86853c53e720463f2ba6ddd4ac/src/main/resources/assets/tconstruct/textures/gui/tinker.png) · [上游许可](https://github.com/SlimeKnights/TinkersConstruct/blob/fd14ac3df222fe86853c53e720463f2ba6ddd4ac/LICENSE) · [随包许可原文](../src/main/resources/META-INF/licenses/tinkers-construct.txt) |
| `assets/forgebound/textures/gui/icons.png` | 匠魂 3 木质工具站按钮的三态图层 | 原文件，MIT，SHA-256 `cb793955c7da6330162a32353d432e5236e0162ef12240ea1ca78858fcbc4b4a`。[上游图集](https://github.com/SlimeKnights/TinkersConstruct/blob/fd14ac3df222fe86853c53e720463f2ba6ddd4ac/src/main/resources/assets/tconstruct/textures/gui/icons.png) |
| `assets/forgebound/textures/gui/panel.png` | 匠魂 3 工具信息卡边框、背景和滚动标记 | 原文件，MIT，SHA-256 `6dce4d43b21133c75d774dfb3043bec34f9b326b9b3dd9475ff6973a8b329916`。[上游图集](https://github.com/SlimeKnights/TinkersConstruct/blob/fd14ac3df222fe86853c53e720463f2ba6ddd4ac/src/main/resources/assets/tconstruct/textures/gui/panel.png) |
| `assets/forgebound/textures/gui/tinker_pattern/{pickaxe,button_repair}.png` | 匠魂 3 镐与维修图案，作为装配、换件页签及底图 | 原文件，MIT。[镐图案](https://github.com/SlimeKnights/TinkersConstruct/blob/fd14ac3df222fe86853c53e720463f2ba6ddd4ac/src/main/resources/assets/tconstruct/textures/gui/tinker_pattern/pickaxe.png) · [维修图案](https://github.com/SlimeKnights/TinkersConstruct/blob/fd14ac3df222fe86853c53e720463f2ba6ddd4ac/src/main/resources/assets/tconstruct/textures/gui/tinker_pattern/button_repair.png) |

新增经典装备复用匠魂 1 的 `cutlass`、`frypan`、`chisel`、`throwingknife` 灰度图层，以及 `parts` 中的锅头、凿头、全护手图标。对应文件按原始 PNG 复制。随包保留原许可，放置锅模型的金属表面与烹饪面由本项目绘制。[固定提交的原图层](https://github.com/SlimeKnights/TinkersConstruct/tree/9ea7a0e60fe180aff591701b12c89da21da99289/resources/assets/tinker/textures/items) · [随包许可](../src/main/resources/META-INF/licenses/tinkers-construct-1-textures.txt)

旅行者护目镜、背心、翼和靴子的物品图标使用匠魂 1 的 15 张强化图层，PNG 与固定提交和 1.8.8 发行包逐字节一致。`forgebound:equipment_icon` 模型按 `overlays` 顺序叠加图层，每项读 `trait` 或 `modifier`，资源包可覆盖模型和图层。穿戴外观使用对应的原版护甲图。 [图层目录](https://github.com/SlimeKnights/TinkersConstruct/tree/9ea7a0e60fe180aff591701b12c89da21da99289/resources/assets/tinker/textures/items/travelgear) · [随包许可与文件列表](../src/main/resources/META-INF/licenses/tinkers-construct-1-textures.txt)

经验苔藓使用匠魂 2 的原始物品 PNG，随包记录 MIT 许可及出处。 [原图](https://github.com/SlimeKnights/TinkersConstruct/blob/c01173c0408352c50a2e8c5017552323ce42f5b4/resources/assets/tconstruct/textures/items/materials/mending_moss.png) · [上游许可](https://github.com/SlimeKnights/TinkersConstruct/blob/c01173c0408352c50a2e8c5017552323ce42f5b4/README.md#licenses)

## 匠魂 3 工具站界面对照

| 上游实现 | Castbound 接入方式 |
| --- | --- |
| [镐布局](https://github.com/SlimeKnights/TinkersConstruct/blob/fd14ac3df222fe86853c53e720463f2ba6ddd4ac/src/generated/resources/data/tconstruct/tinkering/station_layouts/pickaxe.json)与[工具站默认布局](https://github.com/SlimeKnights/TinkersConstruct/blob/fd14ac3df222fe86853c53e720463f2ba6ddd4ac/src/generated/resources/data/tconstruct/tinkering/station_layouts/tinker_station.json) | 装配用镐头、绑定件与手柄位置，换件用工具槽与第一附加槽位置。沿用 [TinkerStationScreen](https://github.com/SlimeKnights/TinkersConstruct/blob/fd14ac3df222fe86853c53e720463f2ba6ddd4ac/src/main/java/slimeknights/tconstruct/tables/client/inventory/TinkerStationScreen.java) 移动现有槽位的做法，沿同一槽索引保存输入物品 |
| [SlotButtonItem](https://github.com/SlimeKnights/TinkersConstruct/blob/fd14ac3df222fe86853c53e720463f2ba6ddd4ac/src/main/java/slimeknights/tconstruct/tables/client/inventory/widget/SlotButtonItem.java)、[TinkerStationButtonsWidget](https://github.com/SlimeKnights/TinkersConstruct/blob/fd14ac3df222fe86853c53e720463f2ba6ddd4ac/src/main/java/slimeknights/tconstruct/tables/client/inventory/widget/TinkerStationButtonsWidget.java) 和 [SideButtonsWidget](https://github.com/SlimeKnights/TinkersConstruct/blob/fd14ac3df222fe86853c53e720463f2ba6ddd4ac/src/main/java/slimeknights/tconstruct/tables/client/inventory/widget/SideButtonsWidget.java) | 移植按下、悬停、普通三态绘制和按钮间距。点击经 1.21.1 菜单按钮包由服务端切换模式并刷新结果 |
| [InfoPanelScreen](https://github.com/SlimeKnights/TinkersConstruct/blob/fd14ac3df222fe86853c53e720463f2ba6ddd4ac/src/main/java/slimeknights/tconstruct/tables/client/inventory/module/InfoPanelScreen.java) 和 [ToolTableScreen](https://github.com/SlimeKnights/TinkersConstruct/blob/fd14ac3df222fe86853c53e720463f2ba6ddd4ac/src/main/java/slimeknights/tconstruct/tables/client/inventory/ToolTableScreen.java) | 适配木质九切片、标题、文字换行和溢出滚动。数据取自同步后的结果堆栈，展示耐久、磨损、挖速、限制与换件返还 |
| 原工具站的完整工作台继承链、配方和工具栈 | 原实现绑定 Mantle 的多模块屏幕、匠魂的工作台方块实体、配方及 ToolStack。Castbound 继续使用自身菜单、材料引擎、进度门槛和数据组件，在上述 UI 部件处适配 |

修复页使用默认工具站中工具槽及前两个材料槽的坐标和已有 `button_repair.png`。换件按钮改用同一上游提交的 `pick_head.png` 原图，SHA-256 为 `ab1d44ba8937357be7cbc02fcb314ce6ee5ce144073156d4eb790a37f45c8dfb`，随包保留 SlimeKnights 的 MIT 署名。[工具站默认布局](https://github.com/SlimeKnights/TinkersConstruct/blob/fd14ac3df222fe86853c53e720463f2ba6ddd4ac/src/generated/resources/data/tconstruct/tinkering/station_layouts/tinker_station.json) · [镐头图案](https://github.com/SlimeKnights/TinkersConstruct/blob/fd14ac3df222fe86853c53e720463f2ba6ddd4ac/src/main/resources/assets/tconstruct/textures/gui/tinker_pattern/pick_head.png)

## 匠魂 1 镐部件图层

镐的图层按[匠魂 1 的 ToolCore](https://github.com/SlimeKnights/TinkersConstruct/blob/9ea7a0e60fe180aff591701b12c89da21da99289/src/main/java/tconstruct/library/tools/ToolCore.java#L230-L253)从后向前叠放手柄、镐头和绑定件。Castbound 从 `pickaxe_parts` 数据组件选取贴图，资源包可覆盖 `assets/forgebound/models/item/modular_pickaxe.json` 的材质映射和各层贴图。两种 C11000 状态使用同一张铜头图，样例树脂用原版灰度柄模板。

下列文件逐字节复用，源目录为[匠魂 1.7.10 镐贴图](https://github.com/SlimeKnights/TinkersConstruct/tree/9ea7a0e60fe180aff591701b12c89da21da99289/resources/assets/tinker/textures/items/pickaxe)。目标目录为 `assets/forgebound/textures/item/pickaxe/`。[上游授权声明](https://github.com/SlimeKnights/TinkersConstruct/blob/9ea7a0e60fe180aff591701b12c89da21da99289/README.md#licenses) · [随包署名与 CC BY 3.0](../src/main/resources/META-INF/licenses/tinkers-construct-1-textures.txt)

| 文件 | SHA-256 |
| --- | --- |
| `_pickaxe_handle.png` | `309b9b00da6c15deb631cfb3152b23caf68270b962c61bc4678a7898e8a41731` |
| `_pickaxe_head.png` | `d952e1df7e82058b9c1fda50d3c51eb23f62953ae2526e5bb961ee78060f328f` |
| `_pickaxe_accessory.png` | `61af9475a10b33d85ac9e648918def8356bf8228958d24462cb8a08bd3a8c5fe` |
| `copper_pickaxe_head.png` | `c49cbe3ddc527a685d298bebe6490428b9143d05642d8193f57fb6609d241d66` |
| `wood_pickaxe_handle.png` | `d70a13c2ef5ae524701ee3f117e70ca7939263c9f3eb7328a0187f840ab35075` |
| `wood_pickaxe_accessory.png` | `faa994ec3ba62857ee2d557aabdff3e5f7229ac70560a69b6c34ba3ed34f5ff7` |
| `paper_pickaxe_accessory.png` | `1452e7ecf1fc7c213731295f983243a7fd50571f992482631135bc1f7ddddfbe` |
| `_pickaxe_head_broken.png` | `78da6004ed77049aeb00d8785af470843f19af8db9952b1be94d6c4a15b94a4c` |
| `copper_pickaxe_head_broken.png` | `c1bc51b7a354dd6cef8c66edc414715ffc645ddb943065c798a0ef78a067d741` |

## 匠魂 1 铲部件图层

两部件铲的物品模型依次绘制工具杆和铲头，损坏时取原版损坏铲头。装配台用原版铲头和杆的灰度图叠成背景图案，面板和槽框复用现有匠魂 3 图集。铲头与工具杆槽按匠魂 1 两部件布局采用槽框坐标 `(56,28)` 和 `(56,46)`，物品各向内缩一像素。[匠魂 1 铲结构](https://github.com/SlimeKnights/TinkersConstruct/blob/9ea7a0e60fe180aff591701b12c89da21da99289/src/main/java/tconstruct/items/tools/Shovel.java) · [工具站坐标](https://github.com/SlimeKnights/TinkersConstruct/blob/9ea7a0e60fe180aff591701b12c89da21da99289/src/main/java/tconstruct/tools/gui/ToolStationGui.java#L135-L160)

六张 PNG 逐字节复用，目标目录为 `assets/forgebound/textures/item/shovel/`。[上游源目录](https://github.com/SlimeKnights/TinkersConstruct/tree/9ea7a0e60fe180aff591701b12c89da21da99289/resources/assets/tinker/textures/items/shovel) · [随包署名与 CC BY 3.0](../src/main/resources/META-INF/licenses/tinkers-construct-1-textures.txt)

| 文件 | SHA-256 |
| --- | --- |
| `_shovel_handle.png` | `ebb03b6e008e8fe6805023b45010cf1c1bc1170b322dd0121da4f7824b842b94` |
| `_shovel_head.png` | `65c9959a5812e2243675fa4ded4ee29a331ad2488ebe35f49061db8857515619` |
| `_shovel_head_broken.png` | `67140c96402df1e2ae50960e3c9ecf4cc751af747d0bd9f7385ce39b0c92985b` |
| `copper_shovel_head.png` | `88b68cdbf9f8c0eebc0d8ef2fd974f94f86740d01f8cb038fbdca2a045dc8a66` |
| `copper_shovel_head_broken.png` | `1b1b401fa0e4d6a59076c25712f12d7686fd761cfcfe832bb17c1c5c548de313` |
| `wood_shovel_handle.png` | `b667039da085f2b4c64d35318d1370f1f1c351a8b74b9d421b2b0fd53cae9c07` |

## 匠魂 1 大型工具和锻造台贴图

锤和挖掘铲共用已有的装配台界面、槽框与四层渲染。安装槽采用原版 ToolForgeGui 的第 6 和第 5 种布局，修复沿用其第 0 种布局。普通装配台和工具锻造台各自使用对应的装配条件。[原版锻造台布局](https://github.com/SlimeKnights/TinkersConstruct/blob/9ea7a0e60fe180aff591701b12c89da21da99289/src/main/java/tconstruct/tools/gui/ToolForgeGui.java#L74-L104)

下列路径相对于 `assets/forgebound/textures/`，逐字节复用同一 CC BY 3.0 提交的原图。源目录分别为 [锤](https://github.com/SlimeKnights/TinkersConstruct/tree/9ea7a0e60fe180aff591701b12c89da21da99289/resources/assets/tinker/textures/items/hammer)、[挖掘铲](https://github.com/SlimeKnights/TinkersConstruct/tree/9ea7a0e60fe180aff591701b12c89da21da99289/resources/assets/tinker/textures/items/excavator)和[方块](https://github.com/SlimeKnights/TinkersConstruct/tree/9ea7a0e60fe180aff591701b12c89da21da99289/resources/assets/tinker/textures/blocks)。

| 文件 | SHA-256 |
| --- | --- |
| `item/hammer/_hammer_back.png` | `5802fd6a7acdbc506c98cddd4f5bf81cf2528b525ec5cd7e028c95b635920907` |
| `item/hammer/_hammer_front.png` | `9cef6c1a786525b700984767dfb75d237eee376f66f4375749b084b218635cc4` |
| `item/hammer/_hammer_handle_broken.png` | `d728603955c563f8bc53a6c34fb66525965a70f267746256c876e3eeeb6cc007` |
| `item/hammer/_hammer_handle.png` | `6c31f8b759ec6d966176563b93e78a7cf88086ff6c7c65b89716a4a6cfdd506f` |
| `item/hammer/_hammer_head.png` | `255d79a519f21533804051825f37efecaa3dfc50df4292f9ab78a4a300df233c` |
| `item/hammer/copper_hammer_back.png` | `cf7ea37fac1b494f52572c0769a15b023dabb2722589996d68fb33a1214769c3` |
| `item/hammer/copper_hammer_front.png` | `c8d402f435e6e61dd457aa24ed75bce4658cd58fc505a81016ccb80103903386` |
| `item/hammer/copper_hammer_head.png` | `2988a8c4b11e46ae15c36c601955a850d6cd42b21c869d6ccb33ca88addc96e8` |
| `item/hammer/wood_hammer_handle_broken.png` | `3b49eaf62aab56534f7f0e8903defb8ad2a928c6585aad944ec1352127c74cb6` |
| `item/hammer/wood_hammer_handle.png` | `499ebd3c782fccbf1882d37ac846506ded2a91881fddaf440206cde9c3d0e73d` |
| `item/excavator/_excavator_binding.png` | `06c3e9dc10302aef6b97aa2b40440346f459ce56530f53340fb7a5207f1b4ff9` |
| `item/excavator/_excavator_grip.png` | `4e2876417c25611809c08d03a133fea8fc624073897ebb47b0a0cdea56c23067` |
| `item/excavator/_excavator_handle.png` | `6e473e43bad9fc7839ead4ee9726e1d3834f01ccd52b5d8404b6156c10853ea4` |
| `item/excavator/_excavator_head_broken.png` | `2345071df90150ad2e983d8eeef62cb2982233af4917ac62493584fb201c6f20` |
| `item/excavator/_excavator_head.png` | `5b45067227f3b46df06848bb9acc26ccdf7d18afbae7d68cec78f0464182861a` |
| `item/excavator/copper_excavator_binding.png` | `eb7037d2004faab789eda4996521e299ef6934a3d64f49cc125501f1ff53bd6b` |
| `item/excavator/copper_excavator_head_broken.png` | `57549005aa5f1cc9fa9250ec230bfd23705856f70e49bfaa55eec345fb995497` |
| `item/excavator/copper_excavator_head.png` | `d56330760745203661d065343a8cc27b56ad5bf01e57592bf1cbf4e281d60062` |
| `item/excavator/wood_excavator_grip.png` | `63f0b31f3b8eed3743d5b00fdfe1e029e2900330571c1e2856e9e0a424d4aa33` |
| `item/excavator/wood_excavator_handle.png` | `95cc5bc94212b5ef90aeb831ae4c95fc2b7e788b5b153f2b6043737e4889eda4` |
| `block/toolforge_iron.png` | `0cfa5bba7f151f17156c171ecb1418ced2e1d568e26c02a77e251ea6c45ef20d` |
| `block/toolforge_top.png` | `7c9f8daa4bb532408a7a08a672431c1fa37216c105200dbfb92a3b9284f3b048` |

伐木斧和镰刀分别沿用匠魂 1 锻造台的第 5 和第 4 种四槽布局。以下二十张 PNG 逐字节复用，源目录为[伐木斧](https://github.com/SlimeKnights/TinkersConstruct/tree/9ea7a0e60fe180aff591701b12c89da21da99289/resources/assets/tinker/textures/items/lumberaxe)和[镰刀](https://github.com/SlimeKnights/TinkersConstruct/tree/9ea7a0e60fe180aff591701b12c89da21da99289/resources/assets/tinker/textures/items/scythe)。

| 文件 | SHA-256 |
| --- | --- |
| `item/lumberaxe/_lumberaxe_binding.png` | `0b7cec2cdb92c81667aae5a16c68dc7fb9d3fb3e987d83cc8b6d071bde227ba8` |
| `item/lumberaxe/_lumberaxe_handle.png` | `56a58a89987cf6422da259dc3ba108586b7a69efb3dafac519e1154b9db74afc` |
| `item/lumberaxe/_lumberaxe_head_broken.png` | `aa4ba2c19935376209038a42d798ff15014042fbda2450af6c99fdb1b909251d` |
| `item/lumberaxe/_lumberaxe_head.png` | `c733ddf2e26fe23e3d11c1453152ab0270385d571ccd34bc6736de2147499296` |
| `item/lumberaxe/_lumberaxe_shield.png` | `9cec8ee0e3386fab233e36dce56d5c34fb6635cc8dfa463b2f1eb53750e44eef` |
| `item/lumberaxe/copper_lumberaxe_head_broken.png` | `a94e4a6c1a3179a7d107f23c99273ba2708d6200dc90ca386e41406434e29da6` |
| `item/lumberaxe/copper_lumberaxe_head.png` | `49ae928d3eb968bd76d6091e4962099d286cec3442e4cd299816f48680997676` |
| `item/lumberaxe/copper_lumberaxe_shield.png` | `d6fca694c09197a7164b082e3a73e86f61659120823022c8c41799f07c9e778f` |
| `item/lumberaxe/wood_lumberaxe_binding.png` | `27cca679f69ef097707b3e030cf5bd2c8ac51fa448444539e6db53f1b239d276` |
| `item/lumberaxe/wood_lumberaxe_handle.png` | `bd20cac8fa45f67e8cc0e19e780081604d9a2ffe5a0904b121eaed2a91b12f74` |
| `item/scythe/_scythe_accessory.png` | `ef40a3b02c1ab7915c703ec80d117e80220535d624d864a07e87e6220330a00c` |
| `item/scythe/_scythe_binding.png` | `c38e8d8cc51122002fdd0e75112fe8987d57fe904f752f07492526f263b12b8f` |
| `item/scythe/_scythe_handle.png` | `6848c95c95035feedd98dd3a61670d2f3495bdd40ad32256da0224e929a18c72` |
| `item/scythe/_scythe_head_broken.png` | `ec92f228e821e7995f3ba4797dd86c2ac24b81b7fc74a9742c1abadfff7d97f8` |
| `item/scythe/_scythe_head.png` | `2f1e480a1caf5bd8eee1eedd81897e844eb5f18d97d0bf9c7210206ce6c8739a` |
| `item/scythe/copper_scythe_head_broken.png` | `882d749fda4508bcc55cd76c06b3fc041b89aeabd2719df7d2831a4444cf7ef5` |
| `item/scythe/copper_scythe_head.png` | `68a1adc1332bf5b7dc80dd73ca4c9491217dbd5fd09ba747657416d5f79a4a7e` |
| `item/scythe/wood_scythe_accessory.png` | `d111b0d5e6ca0b35b729d5c6aa4733fcc8f0200aaf37385a09cbc54c115025a1` |
| `item/scythe/wood_scythe_binding.png` | `1d53684e9b535154e95a702192738d72109a5470cad991f975c31aa3e5c6966d` |
| `item/scythe/wood_scythe_handle.png` | `e5d1a99cbbf20357feefd4b6ff701a004e6ae97ba30c64513fdc8d25d5dcf599` |

## 匠魂 1 强化图层

镐、铲、锤、挖掘铲、伐木斧、镰刀沿用对应工具的 `diamond_*`、`redstone_*`、`quartz_*` 和 `moss_*` 强化图层。四种强化的原图合计 24 张，各自通过 SHA-256 逐文件核对。苔藓球的 `ball_of_moss.png` 对应原文件 `material_mossball.png`，SHA-256 为 `9276eba38362216978a4a3e070431f10b4658e580d04833b38833de61321c884`。这批物品图均逐字节复用，许可为 CC BY 3.0。[上游图集](https://github.com/SlimeKnights/TinkersConstruct/tree/9ea7a0e60fe180aff591701b12c89da21da99289/resources/assets/tinker/textures/items) · [随包署名](../src/main/resources/META-INF/licenses/tinkers-construct-1-textures.txt)

青金石和自动熔炼沿用六种工具的 `lapis_*` 和 `lava_*` 图层，共 12 张。熔岩水晶使用 `material_lavacrystal.png`，导入后的文件名为 `lava_crystal.png`，SHA-256 为 `a2f8ab69975a8ef4b146c1a2d9fb22d1f3835d8ed36dcb79f6fc16e6a989f3d2`。像素与源文件一致。[原版物品贴图](https://github.com/SlimeKnights/TinkersConstruct/tree/9ea7a0e60fe180aff591701b12c89da21da99289/resources/assets/tinker/textures/items) · [随包署名](../src/main/resources/META-INF/licenses/tinkers-construct-1-textures.txt)

六种工具还逐文件复用了匠魂 1 的 `flux_*` 电力图层，许可为 CC BY 3.0。“磁力”状态使用匠魂 3 的原版状态图标，SHA-256 为 `c5abdfa7d1038aa7da7db03c4f0457db4a89f51349aab275e1326a7a00cfa8a6`，沿用 MIT 署名。[匠魂 1 物品图层](https://github.com/SlimeKnights/TinkersConstruct/tree/9ea7a0e60fe180aff591701b12c89da21da99289/resources/assets/tinker/textures/items) · [匠魂 3 磁力图标](https://github.com/SlimeKnights/TinkersConstruct/blob/fd14ac3df222fe86853c53e720463f2ba6ddd4ac/src/main/resources/assets/tconstruct/textures/mob_effect/magnetic.png)

弯刀、平底锅、短弓、长弓、弩、箭矢、弩箭、标枪、飞镖和投掷刀共补接 28 张匠魂 1 强化原图。各图层沿用上游同名文件及相对目录，由对应物品模型的 `modifier_textures` 指定。复制结果逐张通过 SHA-256 核对，许可继续沿用 CC BY 3.0。[上游图层](https://github.com/SlimeKnights/TinkersConstruct/tree/9ea7a0e60fe180aff591701b12c89da21da99289/resources/assets/tinker/textures/items) · [随包署名](../src/main/resources/META-INF/licenses/tinkers-construct-1-textures.txt)

长矛使用匠魂 3 标枪的部件形状，并从匠魂 1 标枪的 `piston`、`blaze`、`necrotic`、`beheading`、`smite` 和 `spider` 图层生成对应强化图。两代的枪头朝向相反，构建时水平镜像使图层与当前枪头和枪杆对齐。六份镜像逐像素对照过原图，衍生图层随 CC BY 3.0 署名交付。[匠魂 1 标枪图层](https://github.com/SlimeKnights/TinkersConstruct/tree/9ea7a0e60fe180aff591701b12c89da21da99289/resources/assets/tinker/textures/items/javelin) · [随包署名](../src/main/resources/META-INF/licenses/tinkers-construct-1-textures.txt)

## 匠魂官方材质生成器核查

匠魂 3 在开发阶段用 `MaterialPartTextureGenerator` 将部件模板、材质调色板和适用部件类型组合成 PNG。匠魂 3.12.1.231 发行版的游戏内命令为 `/tconstruct generate part_textures all`。命令从资源包读取 `tinkering/generator_part_textures.json` 和 `tinkering/materials/` 下的外观定义。覆盖匠魂默认任务时，`replace: true` 所在文件的 `parts` 至少需要一个条目。[Datagen 文档](https://slimeknights.github.io/docs/guides/texture-generators/) · [发行版命令注册](https://github.com/SlimeKnights/TinkersConstruct/blob/v3.12.1.231/src/main/java/slimeknights/tconstruct/shared/command/TConstructCommand.java) · [灰度映射与动画](https://slimeknights.github.io/docs/json/models/material/)

核查时官方匠魂支持 Minecraft 1.20.1，Castbound 使用 1.21.1 NeoForge。可在独立的匠魂 1.20.1 环境生成贴图，再用 Castbound 模型 JSON 把贴图映射到项目的材质 ID。这条路径只交换资源文件，DME 继续负责物性和装备数值。[官方版本列表](https://slimeknights.github.io/projects/)

在隔离的 Minecraft 1.20.1、Forge 47.4.20、匠魂 3.12.1.231 和 Mantle 1.11.128 环境中，用上表三个匠魂 1 灰度模板和五个 Castbound 材质 ID 执行官方命令。官方日志记录生成六张 16×16 PNG。逐像素比对确认透明轮廓和各像素的透明度都与模板一致。

| 项目材质 | 生成部件 | 验证配色 |
| --- | --- | --- |
| `forgebound:c11000_annealed`、`forgebound:c11000_half_hard` | 各一张镐头 | 匠魂 3 铜调色板，两张输出相同 |
| `forgebound:oak_white_12pct` | 手柄和绑定件 | 匠魂 3 木质调色板 |
| `forgebound:paper` | 绑定件 | 匠魂 3 纸质调色板 |
| `forgebound:sample_resin` | 手柄 | 保持原灰度的映射 |

验证版将发行版的铜、木、纸调色板映射到上述项目材质 ID，并用生成器的 `ignore_material_stats` 指定外观适用部件。Castbound 1.21.1 实际加载预览 ZIP，在两件测试物品的渲染模型中核对到全部六个生成图层。生成器输入和预览输出均保存在隔离目录 `run/tinkers-generator-qa/`，生产资源继续使用上表记录的现有贴图。

### 从工程生成预览资源包

1. 在工程根目录执行 `gradlew.bat preparePickaxeTextureInput "-PtinkersJar=C:\path\TConstruct-1.20.1-3.12.1.231.jar"`。任务按镐模型中各部件的材质映射收集原模板，并从指定匠魂 JAR 读取调色板，输出 `build/texture-packs/forgebound-generator-input-1.20.1.zip`。
2. 在单独的匠魂 3.12.1.231 客户端启用输入包。进入允许命令的本地世界，执行 `/tconstruct generate part_textures all`。官方客户端将 PNG 写入其 `resourcepacks/TinkersConstructGeneratedPartTextures/`。调整调色板时，在 `gradle/pickaxe-texture-palettes.json` 修改预览映射，再重新执行生成。
3. 回到工程执行 `gradlew.bat packPickaxeTexturePreview "-PgeneratedPickaxePack=C:\path\resourcepacks\TinkersConstructGeneratedPartTextures"`。任务校验所需 PNG、尺寸和逐像素透明度，将生成结果、材质映射及署名一起打包。动画贴图按 `.png.mcmeta` 指定的帧尺寸逐帧校验，并随 PNG 保留原始元数据。输出 `build/texture-packs/forgebound-generated-pickaxe-1.21.1.zip` 可在 Castbound 客户端启用。

两个任务也可以从 IDEA 的 Gradle 面板运行。预览配色与 DME 材料数值独立维护。

### 后台批量生成装备贴图

正常 Gradle 构建优先使用已有装备和盔甲图层。经典装备按部件保留匠魂 1 对应材质的原图，包括已有的破损图和拉弓动作帧。缺失的常见材质变体使用现有灰度生成器补齐，覆盖正常、破损、短弓、长弓、弩、盾牌和板甲甲片及内衬。四张板甲穿戴模板沿用原有 UV，新增变体的尺寸和透明度由构建校验。补色使用匠魂 3.12.1.231 对应的材质定义。[构建用色板](../gradle/equipment-texture-palettes.json) · [随包署名](../src/main/resources/META-INF/licenses/tinkers-construct.txt)

联动材质在资源载入时按已登记的实际原料 ID 读取原模组物品模型，解析其贴图层并取色。客户端用该色板生成装备、通用部件图标、破损与拉弓图层，护甲外层和内衬各沿其模板 UV 生成。已有的直接贴图映射优先，源贴图缺失时改用同类原料色板。色板和生成贴图来自玩家当前启用的资源，资源重载会刷新。弩破损时隐藏弩弦，短弓和长弓使用相应破损弓弦图层。[联动贴图加载](../src/main/java/dev/forgebound/equipment/LinkedEquipmentSprites.java)

运行 `gradlew.bat packEquipmentTexturePreview "-PtinkersJar=C:\path\TConstruct-1.20.1-3.12.1.231.jar"`，可在后台读取上游色板、生成贴图并打包 Castbound 1.21.1 预览资源包。输出为 `build/texture-packs/forgebound-generated-equipment-1.21.1.zip`。生成范围包含经典镐、通用装备、破损和远程动作帧、举盾模型，以及板甲外层和内衬的穿戴贴图。

后台步骤复用固定版本匠魂的灰度色板插值规则，并沿用已有的署名文件。以先前从上游游戏命令实际导出的六张镐贴图校对，六张的 ARGB 像素全部一致。另可传入 `-PgeneratedEquipmentPack` 来打包由上游客户端生成的结果。[色板映射源码](https://github.com/SlimeKnights/TinkersConstruct/blob/v3.12.1.231/src/main/java/slimeknights/tconstruct/library/client/data/spritetransformer/GreyToColorMapping.java) · [MIT 许可](https://github.com/SlimeKnights/TinkersConstruct/blob/v3.12.1.231/LICENSE)

整合包可在材料数据包根目录添加 `forgebound-equipment-textures.json`，生成时传入 `"-PequipmentMaterialPack=C:\path\material-pack"`。每个 ID 对应同一数据包内的 `data/<namespace>/forgebound/materials/<id>.json`。色板可用匠魂发行包中的色板名，或用灰度值到六位 RGB、八位不透明 ARGB 的映射。显式指定的角色会应用自定义色板，并生成资源包覆盖。

```json
{
  "forgebound_sdk_data:fired_ceramic": {
    "roles": ["head", "plating"],
    "palette": {"0": "FF171032", "100": "FF553D8B", "200": "FFBD91F0", "255": "FFFFEBFC"}
  }
}
```

`head`、`handle`、`binding`、`accessory`、`extra` 对应装备模型中同名的图层，并覆盖已有的破损图层和动作帧。`plating`、`maille` 分别控制板甲甲片、内衬的物品和穿戴贴图。贴图通过部件的材质 ID 匹配。

单独生成镐仍可用 `forgebound-pickaxe-textures.json` 和 `-PpickaxeMaterialPack`。该入口接受 `head`、`handle`、`binding` 三种角色。

### 材质发光图层

资源包可在 `assets/forgebound/models/item/modular_pickaxe.json` 的 `handle`、`head`、`binding` 或 `broken_head` 中添加可选的 `emissive` 对象。键为材质 ID，值包含遮罩贴图和 0–15 的亮度等级。渲染器在该部件的底图上叠加遮罩，亮度只作用于遮罩。项目随包模型依照现有匠魂 1 贴图显示。

```json
"emissive": {
  "forgebound:sample_resin": {
    "texture": "example:item/pickaxe/resin_glow",
    "light": 7
  }
}
```

## 候选逐文件清单

“候选”表示确认文件存在并有分支级声明，正在等待选入产品和复核单文件衍生链。“暂缓”表示存在单独署名、派生或版本边界。应用的许可和依赖素材的许可都满足时，才生成实际导入记录。

| 资源与稳定定位 | 分支授权与单文件发现 | 候选用途 |
| --- | --- | --- |
| TiC 1 [阔剑刃轮廓](https://github.com/SlimeKnights/TinkersConstruct/blob/9ea7a0e60fe180aff591701b12c89da21da99289/resources/assets/tinker/textures/items/broadsword/_sword_blade.png) | CC BY 3.0 分支声明。所查物品 Credits 未单列此轮廓 | Classic 近战刀刃候选 |
| TiC 1 [西洋剑刃轮廓](https://github.com/SlimeKnights/TinkersConstruct/blob/9ea7a0e60fe180aff591701b12c89da21da99289/resources/assets/tinker/textures/items/rapier/_rapier_blade.png) | CC BY 3.0 分支声明。所查物品 Credits 未单列此轮廓 | Classic 穿刺武器候选 |
| TiC 1 [锤头前片](https://github.com/SlimeKnights/TinkersConstruct/blob/9ea7a0e60fe180aff591701b12c89da21da99289/resources/assets/tinker/textures/items/hammer/_hammer_front.png) | CC BY 3.0 分支声明。所查物品 Credits 未单列此图层 | Classic 大型工具候选 |
| TiC 1 [Thaumium 与远程武器署名](https://github.com/SlimeKnights/TinkersConstruct/blob/9ea7a0e60fe180aff591701b12c89da21da99289/resources/assets/tinker/textures/items/Credits.txt) | Credits 另列 NekoGloop。远程武器及其部件另列 TheStapler | 暂缓整组导入。按具名贡献记录复核每个实际文件 |
| TiC 2 [镐绑定件](https://github.com/SlimeKnights/TinkersConstruct/blob/c01173c0408352c50a2e8c5017552323ce42f5b4/resources/assets/tconstruct/textures/items/pickaxe/binding.png) | MIT 分支声明。与 [资源 Credits](https://github.com/SlimeKnights/TinkersConstruct/blob/c01173c0408352c50a2e8c5017552323ce42f5b4/resources/assets/tconstruct/Credits.txt) 对照 | Classic / Hybrid 部件模板候选 |
| TiC 2 [阔剑刃](https://github.com/SlimeKnights/TinkersConstruct/blob/c01173c0408352c50a2e8c5017552323ce42f5b4/resources/assets/tconstruct/textures/items/broadsword/blade.png) | MIT 分支声明。与资源 Credits 对照 | Hybrid 部件模板候选 |
| TiC 2 [浇铸台侧面](https://github.com/SlimeKnights/TinkersConstruct/blob/c01173c0408352c50a2e8c5017552323ce42f5b4/resources/assets/tconstruct/textures/blocks/smeltery/castingtable_side.png) | MIT 分支声明。需与同组模型、UV 和其余面一并检查 | Classic / Hybrid 工位候选 |
| TiC 2 [流体静态贴图](https://github.com/SlimeKnights/TinkersConstruct/blob/c01173c0408352c50a2e8c5017552323ce42f5b4/resources/assets/tconstruct/textures/blocks/fluids/liquid.png) | MIT 分支声明。独立记录静态贴图 | 流体模板候选 |
| TiC 2 [流体流动贴图](https://github.com/SlimeKnights/TinkersConstruct/blob/c01173c0408352c50a2e8c5017552323ce42f5b4/resources/assets/tconstruct/textures/blocks/fluids/liquid_flow.png) | MIT 分支声明。动画元数据如需引入则另登记 | 流动模板候选 |
| TiC 2 [史莱姆靴](https://github.com/SlimeKnights/TinkersConstruct/blob/c01173c0408352c50a2e8c5017552323ce42f5b4/resources/assets/tconstruct/textures/items/armor/slime_boots.png) | MIT 分支声明和 Credits 中的 Futureazoo 署名 | 暂缓。保留具名贡献记录 |
| TiC 3 [镐绑定件](https://github.com/SlimeKnights/TinkersConstruct/blob/fd14ac3df222fe86853c53e720463f2ba6ddd4ac/src/main/resources/assets/tconstruct/textures/item/tool/pickaxe/binding.png) | MIT 分支声明。与 [资源 Credits](https://github.com/SlimeKnights/TinkersConstruct/blob/fd14ac3df222fe86853c53e720463f2ba6ddd4ac/src/main/resources/assets/tconstruct/Credits.txt) 对照 | Modern 灰度部件候选 |
| TiC 3 [锤头模具](https://github.com/SlimeKnights/TinkersConstruct/blob/fd14ac3df222fe86853c53e720463f2ba6ddd4ac/src/main/resources/assets/tconstruct/textures/item/cast/hammer_head.png) | MIT 分支声明。需与对应模型检查 | Modern 模具候选 |
| TiC 3 [砧底座贴图](https://github.com/SlimeKnights/TinkersConstruct/blob/fd14ac3df222fe86853c53e720463f2ba6ddd4ac/src/main/resources/assets/tconstruct/textures/block/table/anvil_base.png) | MIT 分支声明。多面图和模型需独立复核 | Modern 工位候选 |
| TiC 3 [盾牌绑带 GUI](https://github.com/SlimeKnights/TinkersConstruct/blob/fd14ac3df222fe86853c53e720463f2ba6ddd4ac/src/main/resources/assets/tconstruct/textures/gui/modifiers/armor/shield_strap.png) | MIT 分支声明。来源位于强化图标目录 | UI 功能参考，最终 UI 独立设计 |
| TiC 3 [竹质盾芯生成图](https://github.com/SlimeKnights/TinkersConstruct/blob/fd14ac3df222fe86853c53e720463f2ba6ddd4ac/src/generated/resources/assets/tconstruct/textures/item/tool/armor/plate/shield/core_broken_tconstruct_bamboo.png) | MIT 分支声明。该图为生成结果，需再追查模板和色板 | 暂缓。以自主生成流程优先 |
| TiC 3 [声音署名](https://github.com/SlimeKnights/TinkersConstruct/blob/fd14ac3df222fe86853c53e720463f2ba6ddd4ac/src/main/resources/assets/tconstruct/sounds/_credits.txt) | 单独列有声音信用，不能据根声明批量决策 | 暂缓。选定具体声音后核作者、源和许可证 |

Classic、Modern、Hybrid 暂为视觉方案。推荐先做原创灰度模板、金属与木质色板、破损图和资源包覆盖，借鉴装备类别易识别的轮廓。未来有授权来源的衍生资源应保留原作者和改动说明。正式版图标是本项目原创的浇铸与铁砧图案，生成代码见 [CastboundIcon.java](../tools/CastboundIcon.java)。

正式导入行应记录上游仓库、提交、原路径、目标路径、文件哈希、原作者、许可、许可证据、改动和发布时的通知位置。对于生成图还要追到模板、色板、合成图层。表中未覆盖的整套端口和旧资源继续按具体文件核对。
