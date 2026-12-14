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
