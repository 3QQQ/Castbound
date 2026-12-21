# Castbound 0.1.3

Minecraft Java 1.21.1 · NeoForge 21.1.264–21.1.x · Java 21

| File / 文件 | Use / 用途 |
| --- | --- |
| `castbound-0.1.3.jar` | Required core / 必装本体，包含兵装、联结、机械、奥术、远行、农艺 |
| `castbound-progression-0.1.3.jar` | Optional / 成长，装备经验、等级与四阶段专精 |
| `castbound-metallurgy-0.1.2.jar` | Optional / 冶金，高炉、精炼、热处理与深层储罐 |

## 安装与升级

成长和冶金可以单独选装，也可同时安装。从附属 0.1.2 起，两者都依赖铸魂本体 0.1.0 或更高版本，不设本体版本上限。以后在 Minecraft 1.21.1 上更新兼容的本体时，可继续使用原来的附属文件。

1. 关闭客户端和服务端，先备份存档、配置和原有模组。升级旧世界时先在副本中确认。
2. **从 0.1.0、0.1.1 或开发版升级**时，将旧本体和铸魂旧附属移出 `mods`。兵装、联结、机械、奥术、远行和农艺已经在本体中，移出的六个旧文件不要装回。对应名称为 `arsenal`、`integration`、`engineering`、`arcana`、`expedition`、`agriculture`，开发版前缀可能为 `forgebound-`。
3. 解压运行包，按上表把所需的 JAR 放入实例的 `mods`。更新本体至 0.1.3，已安装成长的玩家换上成长 0.1.3。已有冶金 0.1.2 可继续使用；旧档用过冶金 0.1.0 或 0.1.1 时换上 0.1.2。全装共三个 JAR。客户端与服务端保持一致。源码、SDK、运行包 ZIP 和测试 JAR 均不要直接放入 `mods`。
4. 无需安装匠魂或 Mantle。JEI、EMI 按需安装，并配齐各自的依赖。在模组列表查找 Castbound，创造栏查找「铸魂」。纸和空白模板可合成第一本手册。
5. 本体 ID 仍是 `forgebound`。保留原存档、数据包和配置。物品、方块、配方和数据组件沿用原命名空间。旧脚本若检测独立模组是否加载，请改为检查本体和具体条目。例如机械锻压机仍叫 `forgebound_engineering:mechanical_press`，但 `forgebound_engineering` 不再是独立模组。不要批量替换物品 ID。
6. 成长的原经验、强化槽和熟练度保留。使用训练手册首次选修新路线免费，阶段按照新配置计算。完整专精功能使用本体和成长 0.1.3。[训练与改选规则](specializations.md)

## Installation and upgrades

Progression and Metallurgy can be installed separately or together. Starting with add-on 0.1.2, each requires Castbound 0.1.0 or later on Minecraft 1.21.1, with no upper limit on the core version. A compatible core update can keep the same add-on JARs.

1. Close the client and server. Back up the world, configuration and mods. Test the upgrade on a copy first.
2. **Upgrading from 0.1.0, 0.1.1 or a development build** — Move the old core and all old Castbound add-ons out of `mods`. Arsenal, Integration, Engineering, Arcana, Expedition and Agriculture are now part of the core. Leave those six old JARs out. Older development builds used a `forgebound-` prefix.
3. Extract the runtime archive and copy the required JARs from the table into `mods` on both sides. Update the core and any installed Progression to 0.1.3. Existing Metallurgy 0.1.2 can stay installed; update Metallurgy 0.1.0 or 0.1.1 to 0.1.2. A full installation contains three files. Keep the ZIP, SDK, sources and QA JAR out of `mods`.
4. Castbound runs without Tinkers’ Construct or Mantle. JEI and EMI are optional and require their own dependencies. Check for Castbound in the Mods screen. Paper and a blank pattern make the first manual.
5. Keep your worlds, configuration and data packs. The core ID is still `forgebound`. Items, blocks, recipes and saved components retain their original namespaces. Scripts checking for the six former mod IDs should check the core and the relevant registry entry instead. For example, the press is still `forgebound_engineering:mechanical_press`, even though `forgebound_engineering` is no longer a separate mod.
6. Progression preserves existing gear XP, earned modifier slots and practice points. The first elected path is free, with stages calculated from the new configuration. Core 0.1.3 and Progression 0.1.3 provide the complete specialization system. [Training guide](specializations.md)

[Project and issues](https://github.com/3QQQ/Castbound)
