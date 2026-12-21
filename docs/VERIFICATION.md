# Castbound 0.1.3 verification

Minecraft Java 1.21.1 dedicated servers with NeoForge 21.1.264 and 21.1.265 were used for the specialization update. The records include actual assembled gear, accepted gameplay event fixtures and paid modifier recipes.

| Scenario | Observed result |
| --- | --- |
| Materials and equipment growth | 543 route/material/environment combinations across all 53 paths, including mixed parts, the classic equipment growth curve and a saved Mercury sample. |
| Stage effects and overlapping affinities | 509 newly checked stage combinations, 30 additional condition checks, and actual material-linked effects with the configured caps. |
| Material acquisition and fitting | All 50 previously unresolved default associations reconciled. Fourteen retained associations and thirteen newly corrected equivalents have actual effect samples; thirty-six unsuitable default associations were corrected. Current table has 180 associations. |
| Special effects and custom data | Actual dagger throwing, bamboo-shaft quickdraw, paid guard sharing, travel upgrades, native mining speed compared with the specialization multiplier, fixed farm heads with common handles, and custom route/gear/bolt overrides passed. |
| Acquisition evidence | 18 active recipes and four active loot tables checked on servers with the relevant providers installed, including the recipe producing stable ingots. |

See [material and equipment matrix](specialization-material-matrix.md), [stage effects](specialization-affinity-matrix.md) and [acquisition and compatibility](specialization-acquisition-matrix.md). These results cover server-side behavior and event fixtures; graphical client play, actual multiplayer sessions and long-term survival progression still require playtesting.

# Castbound 0.1.2 verification

The desktop client was not started for this update. The following checks ran on isolated Minecraft 1.21.1 dedicated servers with Java 21. See [test setup](dedicated-checks.md).

| Scenario | Observed result |
| --- | --- |
| NeoForge 21.1.264, core alone, each optional add-on separately, and both | All six built-in features loaded in each run. The stock machine catalog had 40 processes without Metallurgy and 50 with it. |
| Existing 0.1.0 or 0.1.1 core with both 0.1.2 optional add-ons | Progression and Metallurgy loaded on both earlier cores. |
| Newer core version number | With the core version alone set to `0.1.3-compatcheck`, both add-ons kept their 0.1.2 versions. The server loaded all 50 stock machine processes and passed the extension checks. This tests version constraints only. Future API changes still need compatibility checks. |
| Mixed versions | NeoForge blocked the six retired 0.1.1 add-ons at pre-loading. It also blocked old 0.1.1 Progression and Metallurgy on core 0.1.2. |
| Nine 0.1.1 files replaced by three 0.1.2 files | Verified five pieces of equipment, a part swap, repair and a second upgrade. The press and refinery finished each batch once. Checked saved state again after a second restart. |
| Saved specialization, charge, trait, rune mana, waypoint and farming practice | All six persisted on the original items. Opening the container added the current stat revision marker to a legacy hoe. |
| Core and a separate NeoForge 21.1.265 pack sample | All 19 links across the six workshop notes resolved in each server index. Checked the merged mining and battery tags. The Ars Nouveau shield recipe appeared only in the sample with Ars Nouveau 5.13.5. |

本轮在专服核对旧存档的九包转三包、选装组合、六类数据组件及在制批次。另用 121 个外部模组文件、新生魔艺和水星样本脚本验证服务端配方与手册目录。该样本需要 NeoForge 21.1.265。未覆盖客户端排版、其他第三方脚本对旧模组加载状态的判断或整包生存流程。以下为历史版本的记录。

# Castbound 0.1.1 verification

Dedicated-server tests used the packaged NeoForge 21.1.264 JARs for Minecraft 1.21.1 and Java 21. They covered the core by itself, the core plus each add-on, all eight together, and all eight new add-ons on the published 0.1.0 core. In each run only the selected modules were present. See [test setup](dedicated-checks.md).

| Test | Result |
| --- | --- |
| Casting and heating | Copper casts and basins stayed at zero while cooling, gave a signal when finished and returned to zero after extraction. Both furnaces read 0, 1, 8, 15 and 0 as output stacks changed. |
| Engineering | The press retained its die after extraction, and the restored collector, continuous caster and half-full pump reported their expected outputs. |
| Progression and Arsenal | Checking an untrained or level-one tool left the gear intact. Previewing a discipline did not consume the manual. Applying training spent one and checking again left a second manual intact. |
| Integration and Arcana | Verified single and batch charging, insufficient space, trait preview without recording and the full rune mana limit. |
| Expedition and Agriculture | Checked all eight bearings, elevation and arrival. After four harvests the field hoe followed both row axes and left an immature plant untouched. |
| Migration | A world saved with 0.1.0 and all eight old modules was opened with 0.1.1, saved and opened again. Five equipment samples retained their parts, wear and upgrades. A refining and pressing batch settled once each. |

These checks cover the affected server logic. They do not establish manual client gameplay, every third-party combination or CurseForge moderation status.

# Castbound 0.1.0 verification

These checks use disposable copies of worlds on Minecraft Java 1.21.1 with Java 21. The [server check module](dedicated-checks.md) is separate from the playable files.

| Check | What was observed |
| --- | --- |
| Installation on NeoForge 21.1.264 | The core alone, eight individual core-plus-one combinations and the full set loaded. Each assembled a three-piece wooden pickaxe and applied redstone. The machine catalog exposed 10 metallurgy and 40 engineering entries with both enabled. |
| Upgrade on NeoForge 21.1.265 | A world prepared by an earlier development build in the Mercury pack retained a pickaxe, hammer, cleaver, plate chestplate and bolt. Service on the pickaxe preserved progression and Apotheosis data. A refinery and a press resumed once. A second restart read all five items. |
| Workshop | The check unlocked three part designs, made a wooden pickaxe, poured 288 mB of gold for a cast and 144 mB of copper for a head, swapped it at 17 damage and repaired it. An eight-item upgrade accepted separate and grouped inputs and rejected short payment. |
| Continuous casting | Four smelteries and four independent tank-fed lines ran for 12,000 native ticks. The checks accounted for the metal through power loss, blocked output and save/load. They measured 55,296 mB of bronze smelted and 916 casts from the separate tank stock. |
| Server sync | Two local, window-hidden clients, one with JEI and one with EMI, received the same revisions. A valid SDK data pack added a material and a creative sample. The server rejected a malformed override without replacing that revision. Removing the example restored the original material list. |
| Cold start and reload | The release candidate fixed an initial tag binding issue found in the two-client check. A comparison of server recipe IDs after the fix found 3,976 rows on first start and the same rows after withdrawing the sample. Gold and iron nuggets each melted and cast at 16 mB. A test pack disabled gold nuggets and set iron melting to 12 mB, then removal restored both defaults. |
| Extension support | The standalone Java example compiled from SDK 1.5.0. Its trait activated during mining. A data pack and a KubeJS recipe produced the same ceramic shovel head from two different inputs. |

## Limits

Checks were performed across release candidates, with affected checks repeated after fixes. The recipe counts describe those test installations. A pack can change both the recipe set and the material stats. Local two-client tests do not establish public-server capacity, compatibility with every mod combination, or balance through a full survival playthrough. The example data, test worlds, test code and screenshots are not required in the game.

## 验收范围

本轮验证包括本体与八个附属的十种组合、旧档升级及再次启动、工坊加工和强化、长时冶炼及连续铸造、两个独立客户端的数据同步、标签覆盖与撤回，以及独立 SDK 示例。验收使用隔离副本。配方数取决于整合包，不能当作所有环境的固定值。尚未覆盖完整生存通关、公网大服压力和任意模组组合。
