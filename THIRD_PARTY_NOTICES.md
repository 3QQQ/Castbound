# Third-party notices

The [Castbound texture inventory](https://github.com/3QQQ/Castbound/blob/v0.1.0/docs/ASSETS.csv)
lists the source files, hashes, upstream credits, and adaptations for this release.
Artwork retains its respective licenses. The Castbound project license covers
original work by Forgebound Contributors.

## NeoForge project template

The Gradle Wrapper files are from the NeoForge MDK at commit
[d69737d705926b200c23769f0a674ff6379badb4](https://github.com/NeoForgeMDKs/MDK-1.21.1-ModDevGradle/tree/d69737d705926b200c23769f0a674ff6379badb4).
The template's MIT notice is included as `TEMPLATE_LICENSE.txt`. The Gradle Wrapper
retains its embedded license information.

## Tinkers' Construct 3 interface asset

`assets/forgebound/textures/gui/tinker.png` is the upstream tool-station atlas from
Tinkers' Construct 3, copyright 2022 SlimeKnights. Its unmodified bitmap comes from
[commit fd14ac3df222fe86853c53e720463f2ba6ddd4ac](https://github.com/SlimeKnights/TinkersConstruct/blob/fd14ac3df222fe86853c53e720463f2ba6ddd4ac/src/main/resources/assets/tconstruct/textures/gui/tinker.png).
The [upstream README](https://github.com/SlimeKnights/TinkersConstruct/blob/fd14ac3df222fe86853c53e720463f2ba6ddd4ac/README.md)
includes textures and code in the MIT grant. The full notice accompanies the
assets and adapted code as `META-INF/licenses/tinkers-construct.txt`.

Castbound also includes the unchanged `icons.png`, `panel.png`,
`tinker_pattern/pickaxe.png`, `tinker_pattern/pick_head.png`, and `tinker_pattern/button_repair.png` GUI
assets from the same revision. `StationModeButton` adapts the stock slot
button's state rendering, `StationInfoPanel` adapts the wood panel and line
layout, and `StationLayout` adapts the pickaxe and default tool-station slot
positions. The source references and packaged asset digests are recorded in
the project's asset-license register.

The equipment selector follows the layout choices in the upstream
[TinkerStationButtonsWidget](https://github.com/SlimeKnights/TinkersConstruct/blob/fd14ac3df222fe86853c53e720463f2ba6ddd4ac/src/main/java/slimeknights/tconstruct/tables/client/inventory/widget/TinkerStationButtonsWidget.java).

The workshop manuals use the unmodified book atlas from Mantle 1.11.128,
credit SlimeKnights. The [upstream MIT notice](https://github.com/SlimeKnights/Mantle/blob/1.20/LICENSE)
is packaged as `META-INF/licenses/mantle.txt`. Book covers come from Tinkers'
Construct 1.7.10, covered by the existing CC BY 3.0 attribution.

The client-side pickaxe model follows the stack-based baked model selection in
[Tinkers' Construct 3 ToolModel](https://github.com/SlimeKnights/TinkersConstruct/blob/fd14ac3df222fe86853c53e720463f2ba6ddd4ac/src/main/java/slimeknights/tconstruct/library/client/model/tools/ToolModel.java).
The same MIT notice covers this reference.

## Tinkers' Construct 1 tool textures

The assembly station's top, side, and bottom, the loose pickaxe-head, rod and
binding sprites, and the intact and broken chisel, cutlass and frying pan layers
are unmodified artwork from the same 1.7.10 revision under CC BY 3.0. The
Metallurgy add-on also uses the original steel ingot icon.

The four-legged station geometry follows the cuboid coordinates in the original
[TableRender](https://github.com/SlimeKnights/TinkersConstruct/blob/9ea7a0e60fe180aff591701b12c89da21da99289/src/main/java/tconstruct/tools/model/TableRender.java).

The casting channel models follow the original [casting channel rendering geometry](https://github.com/SlimeKnights/TinkersConstruct/blob/9ea7a0e60fe180aff591701b12c89da21da99289/src/main/java/tconstruct/smeltery/model/BlockRenderCastingChannel.java).
They use the unmodified [seared stone texture](https://github.com/SlimeKnights/TinkersConstruct/blob/9ea7a0e60fe180aff591701b12c89da21da99289/resources/assets/tinker/textures/blocks/searedstone.png)
under the same CC BY 3.0 notice.

The Crafting Station and Pattern Chest reuse their original top, side, bottom
and GUI textures from the same 1.7.10 revision. The linked storage uses the
unchanged `chestside.png` and `patternchestmini.png`. These files are
covered by the packaged Tinkers' Construct 1 CC BY 3.0 attribution.

The Metallurgy add-on packages Tinkers' Steelworks' original high oven faces,
deep tank controller face and scorched brick along with their source attribution
and CC BY 3.0 notice.

The nine unmodified bitmaps in `assets/forgebound/textures/item/pickaxe/`
are from [Tinkers' Construct 1.7.10](https://github.com/SlimeKnights/TinkersConstruct/tree/9ea7a0e60fe180aff591701b12c89da21da99289/resources/assets/tinker/textures/items/pickaxe)
by the Tinkers' Construct contributors under [CC BY 3.0](https://creativecommons.org/licenses/by/3.0/).
Attribution and the file list accompany them in
`META-INF/licenses/tinkers-construct-1-textures.txt`.

The six unmodified bitmaps under `assets/forgebound/textures/item/shovel/`
come from the [shovel texture directory at the same 1.7.10 revision](https://github.com/SlimeKnights/TinkersConstruct/tree/9ea7a0e60fe180aff591701b12c89da21da99289/resources/assets/tinker/textures/items/shovel).
The same CC BY 3.0 attribution notice lists those source files.

The hammer, excavator and iron Tool Forge textures also use unmodified images
from that 1.7.10 revision. Their source paths and SHA-256 values are listed in
the asset-license register. Assembly coordinates follow [ToolForgeGui](https://github.com/SlimeKnights/TinkersConstruct/blob/9ea7a0e60fe180aff591701b12c89da21da99289/src/main/java/tconstruct/tools/gui/ToolForgeGui.java),
and the shared area and durability rules follow [AOEHarvestTool](https://github.com/SlimeKnights/TinkersConstruct/blob/9ea7a0e60fe180aff591701b12c89da21da99289/src/main/java/tconstruct/library/tools/AOEHarvestTool.java)
and [ToolBuilder](https://github.com/SlimeKnights/TinkersConstruct/blob/9ea7a0e60fe180aff591701b12c89da21da99289/src/main/java/tconstruct/library/crafting/ToolBuilder.java).

The lumber axe and scythe use unmodified CC BY 3.0 layers at the same revision.
Tree detection and the scythe's volume and damage rules follow the original
[LumberAxe](https://github.com/SlimeKnights/TinkersConstruct/blob/9ea7a0e60fe180aff591701b12c89da21da99289/src/main/java/tconstruct/items/tools/LumberAxe.java)
and [Scythe](https://github.com/SlimeKnights/TinkersConstruct/blob/9ea7a0e60fe180aff591701b12c89da21da99289/src/main/java/tconstruct/items/tools/Scythe.java).
Queue-based traversal and sweep target filtering were adapted from the MIT
[Neo Tinkers' tree iterator](https://github.com/vancevoj/neotinkers/blob/e420064f119b913192b33a255520e0816c335b0d/src/main/java/slimeknights/tconstruct/library/tools/definition/module/aoe/TreeAOEIterator.java)
and [sweep module](https://github.com/vancevoj/neotinkers/blob/e420064f119b913192b33a255520e0816c335b0d/src/main/java/slimeknights/tconstruct/library/tools/definition/module/weapon/SweepWeaponAttack.java).
Their notice is packaged as `META-INF/licenses/neo-tinkers.txt`.

The framework's diamond effect follows [ModDurability](https://github.com/SlimeKnights/TinkersConstruct/blob/9ea7a0e60fe180aff591701b12c89da21da99289/src/main/java/tconstruct/modifiers/tools/ModDurability.java)
and the original diamond registration in [TinkerTools](https://github.com/SlimeKnights/TinkersConstruct/blob/9ea7a0e60fe180aff591701b12c89da21da99289/src/main/java/tconstruct/tools/TinkerTools.java).

The classic modifiers follow [ModRedstone](https://github.com/SlimeKnights/TinkersConstruct/blob/9ea7a0e60fe180aff591701b12c89da21da99289/src/main/java/tconstruct/modifiers/tools/ModRedstone.java),
[ModAttack](https://github.com/SlimeKnights/TinkersConstruct/blob/9ea7a0e60fe180aff591701b12c89da21da99289/src/main/java/tconstruct/modifiers/tools/ModAttack.java),
[TActiveOmniMod](https://github.com/SlimeKnights/TinkersConstruct/blob/9ea7a0e60fe180aff591701b12c89da21da99289/src/main/java/tconstruct/tools/TActiveOmniMod.java)
and [TinkerToolEvents](https://github.com/SlimeKnights/TinkersConstruct/blob/9ea7a0e60fe180aff591701b12c89da21da99289/src/main/java/tconstruct/tools/TinkerToolEvents.java).
Ball of Moss reuses the original `material_mossball.png` unchanged under CC BY 3.0.
The diamond, redstone, quartz and moss overlays for six tools also reuse the original PNGs.
Their sources and attribution ship in `META-INF/licenses/tinkers-construct-1-textures.txt`.

Lapis Luck and Auto-Smelt follow the Tinkers' Construct 1
[ModLapis](https://github.com/SlimeKnights/TinkersConstruct/blob/9ea7a0e60fe180aff591701b12c89da21da99289/src/main/java/tconstruct/modifiers/tools/ModLapis.java),
[ModAutoSmelt](https://github.com/SlimeKnights/TinkersConstruct/blob/9ea7a0e60fe180aff591701b12c89da21da99289/src/main/java/tconstruct/modifiers/tools/ModAutoSmelt.java)
and [original Lava Crystal recipes](https://github.com/SlimeKnights/TinkersConstruct/blob/9ea7a0e60fe180aff591701b12c89da21da99289/src/main/java/tconstruct/tools/TinkerTools.java#L739-L745).
The corresponding item texture and tool overlays are unmodified CC BY 3.0 assets.

Flux follows [ModFlux](https://github.com/SlimeKnights/TinkersConstruct/blob/9ea7a0e60fe180aff591701b12c89da21da99289/src/main/java/tconstruct/modifiers/tools/ModFlux.java)
and [AbilityHelper](https://github.com/SlimeKnights/TinkersConstruct/blob/9ea7a0e60fe180aff591701b12c89da21da99289/src/main/java/tconstruct/library/tools/AbilityHelper.java).
The six original Flux overlays are unchanged under CC BY 3.0.
Magnetic follows [MagneticEffect](https://github.com/SlimeKnights/TinkersConstruct/blob/fd14ac3df222fe86853c53e720463f2ba6ddd4ac/src/main/java/slimeknights/tconstruct/tools/modifiers/effect/MagneticEffect.java)
and the [original magnetic recipe](https://github.com/SlimeKnights/TinkersConstruct/blob/fd14ac3df222fe86853c53e720463f2ba6ddd4ac/src/generated/resources/data/tconstruct/recipes/tools/modifiers/upgrade/magnetic.json).
The Magnetic code and corresponding [effect icon](https://github.com/SlimeKnights/TinkersConstruct/blob/fd14ac3df222fe86853c53e720463f2ba6ddd4ac/src/main/resources/assets/tconstruct/textures/mob_effect/magnetic.png)
are covered by the packaged SlimeKnights MIT notice.

Metallurgy quantities, fuel, and base casting behavior follow
[TConstruct](https://github.com/SlimeKnights/TinkersConstruct/blob/9ea7a0e60fe180aff591701b12c89da21da99289/src/main/java/tconstruct/TConstruct.java),
[TinkerSmeltery](https://github.com/SlimeKnights/TinkersConstruct/blob/9ea7a0e60fe180aff591701b12c89da21da99289/src/main/java/tconstruct/smeltery/TinkerSmeltery.java)
and the original [FaucetLogic](https://github.com/SlimeKnights/TinkersConstruct/blob/9ea7a0e60fe180aff591701b12c89da21da99289/src/main/java/tconstruct/smeltery/logic/FaucetLogic.java).
The original blocks, liquids, buckets and cast sprites use the packaged TConstruct 1 CC BY 3.0 attribution.
The [small melter GUI](https://github.com/SlimeKnights/TinkersConstruct/blob/fd14ac3df222fe86853c53e720463f2ba6ddd4ac/src/main/resources/assets/tconstruct/textures/gui/melter.png),
[controller textures](https://github.com/SlimeKnights/TinkersConstruct/tree/fd14ac3df222fe86853c53e720463f2ba6ddd4ac/src/main/resources/assets/tconstruct/textures/block/smeltery/controller)
and [casting and faucet template models](https://github.com/SlimeKnights/TinkersConstruct/tree/fd14ac3df222fe86853c53e720463f2ba6ddd4ac/src/main/resources/assets/tconstruct/models/block/template)
follow the packaged SlimeKnights MIT notice.

The multiblock controller and ordered alloy tank follow the Tinkers' Construct 1
[SmelteryLogic](https://github.com/SlimeKnights/TinkersConstruct/blob/9ea7a0e60fe180aff591701b12c89da21da99289/src/main/java/tconstruct/smeltery/logic/SmelteryLogic.java).
The inventory and scrolling layout follow [SmelteryGui](https://github.com/SlimeKnights/TinkersConstruct/blob/9ea7a0e60fe180aff591701b12c89da21da99289/src/main/java/tconstruct/smeltery/gui/SmelteryGui.java)
and the original container coordinates. The original smeltery GUI, controller, drain, tin and bronze sprites
are credited in the packaged TConstruct 1 CC BY 3.0 notice.

The part builder and stencil table follow the original
[PatternBuilder](https://github.com/SlimeKnights/TinkersConstruct/blob/9ea7a0e60fe180aff591701b12c89da21da99289/src/main/java/tconstruct/library/crafting/PatternBuilder.java),
[PartBuilderLogic](https://github.com/SlimeKnights/TinkersConstruct/blob/9ea7a0e60fe180aff591701b12c89da21da99289/src/main/java/tconstruct/tools/logic/PartBuilderLogic.java)
and [stencil GUI](https://github.com/SlimeKnights/TinkersConstruct/blob/9ea7a0e60fe180aff591701b12c89da21da99289/src/main/java/tconstruct/tools/gui/StencilTableGui.java).
The expanded core alloy recipes and ore generation parameters are derived from the original
[smeltery registrations](https://github.com/SlimeKnights/TinkersConstruct/blob/9ea7a0e60fe180aff591701b12c89da21da99289/src/main/java/tconstruct/smeltery/TinkerSmeltery.java)
and [world generator](https://github.com/SlimeKnights/TinkersConstruct/blob/9ea7a0e60fe180aff591701b12c89da21da99289/src/main/java/tconstruct/world/gen/TBaseWorldGenerator.java).
The additional GUI, station, pattern, part and metallurgy sprites use the original artwork with the packaged CC BY 3.0 credit.

The hatchet and mattock use the original
[Hatchet](https://github.com/SlimeKnights/TinkersConstruct/blob/9ea7a0e60fe180aff591701b12c89da21da99289/src/main/java/tconstruct/items/tools/Hatchet.java),
[Mattock](https://github.com/SlimeKnights/TinkersConstruct/blob/9ea7a0e60fe180aff591701b12c89da21da99289/src/main/java/tconstruct/items/tools/Mattock.java)
and [DualHarvestTool](https://github.com/SlimeKnights/TinkersConstruct/blob/9ea7a0e60fe180aff591701b12c89da21da99289/src/main/java/tconstruct/library/tools/DualHarvestTool.java)
as gameplay references, with their original textures under the packaged CC BY 3.0 attribution.
Tilling and shearing use Minecraft and NeoForge's existing interaction hooks.

The repair rules follow the original
[ModToolRepair](https://github.com/SlimeKnights/TinkersConstruct/blob/9ea7a0e60fe180aff591701b12c89da21da99289/src/main/java/tconstruct/modifiers/tools/ModToolRepair.java)
and the broken-tool behavior in
[AbilityHelper](https://github.com/SlimeKnights/TinkersConstruct/blob/9ea7a0e60fe180aff591701b12c89da21da99289/src/main/java/tconstruct/library/tools/AbilityHelper.java).

## Classic melee weapon assets and rules

Broadsword, longsword, rapier, dagger, cleaver and battleaxe use unchanged
wood, copper, broken and modifier sprites from the Tinkers' Construct 1.7.10
[item texture directories](https://github.com/SlimeKnights/TinkersConstruct/tree/9ea7a0e60fe180aff591701b12c89da21da99289/resources/assets/tinker/textures/items).
Their part, cast and stencil sprites share the CC BY 3.0 notice in
`META-INF/licenses/tinkers-construct-1-textures.txt`. Assembly and combat follow the
[original registrations](https://github.com/SlimeKnights/TinkersConstruct/blob/9ea7a0e60fe180aff591701b12c89da21da99289/src/main/java/tconstruct/tools/TinkerTools.java#L475-L499)
and [original tool implementations](https://github.com/SlimeKnights/TinkersConstruct/tree/9ea7a0e60fe180aff591701b12c89da21da99289/src/main/java/tconstruct/items/tools).

Spear layers are unchanged
[Tinkers' Construct 3 Javelin sprites](https://github.com/SlimeKnights/TinkersConstruct/tree/fd14ac3df222fe86853c53e720463f2ba6ddd4ac/src/generated/resources/assets/tconstruct/textures/item/tool/javelin).
The small blade part, stencils for small blade, bow limb and bow grip, and small
blade cast come from the same revision. Spear and warhammer part lists follow
its [Javelin](https://github.com/SlimeKnights/TinkersConstruct/blob/fd14ac3df222fe86853c53e720463f2ba6ddd4ac/src/generated/resources/data/tconstruct/tinkering/tool_definitions/javelin.json)
and [Sledge Hammer](https://github.com/SlimeKnights/TinkersConstruct/blob/fd14ac3df222fe86853c53e720463f2ba6ddd4ac/src/generated/resources/data/tconstruct/tinkering/tool_definitions/sledge_hammer.json).
The packaged SlimeKnights MIT notice covers these assets and references.

## Classic ranged equipment

The shortbow, longbow, crossbow, shuriken, javelin, arrow and bolt use art from
[Tinkers' Construct 1.7.10](https://github.com/SlimeKnights/TinkersConstruct/tree/9ea7a0e60fe180aff591701b12c89da21da99289/resources/assets/tinker/textures/items)
under CC BY 3.0. Unmodified images retain their upstream pixels. Some grayscale
layers are recolored with the original registered material colors. Shuriken
layers are mirrored as in the original renderer, and bolt shaft and feather
layers are composited. The original stencil and tool icons use the previously
credited atlas. References for assembly, ammo and draw rules are
[TinkerWeaponry](https://github.com/SlimeKnights/TinkersConstruct/blob/9ea7a0e60fe180aff591701b12c89da21da99289/src/main/java/tconstruct/weaponry/TinkerWeaponry.java)
and [WeaponryHandler](https://github.com/SlimeKnights/TinkersConstruct/blob/9ea7a0e60fe180aff591701b12c89da21da99289/src/main/java/tconstruct/weaponry/WeaponryHandler.java).

## Classic and modular defensive equipment

The Battlesign and Traveler’s Goggles, Vest, Wings and Boots reuse
[Tinkers' Construct 1.7.10 art](https://github.com/SlimeKnights/TinkersConstruct/tree/9ea7a0e60fe180aff591701b12c89da21da99289/resources/assets/tinker/textures)
under CC BY 3.0. The wings mesh adapts the original
[WingModel](https://github.com/SlimeKnights/TinkersConstruct/blob/9ea7a0e60fe180aff591701b12c89da21da99289/src/main/java/tconstruct/armor/model/WingModel.java).

Plate armor and both modular shields reuse inventory, material, broken, stencil,
cast and worn layers from [Tinkers' Construct 3](https://github.com/SlimeKnights/TinkersConstruct/tree/fd14ac3df222fe86853c53e720463f2ba6ddd4ac/src/generated/resources/assets/tconstruct/textures).
Both shield forms reuse the upstream normal and blocking display transforms
with the local item-model parent. The packaged SlimeKnights MIT notice covers
these assets and the assembly and stat references.

## Material data

- NIST's [elemental density table](https://physics.nist.gov/PhysRefData/XrayMassCoef/tab1.html) also supplies the reference values for tin, aluminum, cobalt and gold. Selected C90300 product facts come from [Wieland Concast](https://www.concast.com/c90300.php). Chaitén obsidian density is from [Saubin et al. (2016), Table 1](https://www.frontiersin.org/journals/earth-science/articles/10.3389/feart.2016.00059/full). Diamond scratch hardness comes from [USGS Natural Gemstones](https://pubs.usgs.gov/gip/gemstones/mineral.html), and the mean density and reported range of Ethiopian emeralds are numerical facts from [GIA Gems & Gemology](https://origin.prod.author.gia.edu/gems-gemology/spring-2019-land-of-origins-gemological-expedition-ethiopia). No publisher tables or images are bundled.
- The common material gameplay baselines follow [Tinkers' Construct 1.7.10's material registrations](https://github.com/SlimeKnights/TinkersConstruct/blob/9ea7a0e60fe180aff591701b12c89da21da99289/src/main/java/tconstruct/tools/TinkerTools.java#L856-L879). Its intact and broken stock head layers, blue book cover, green slime crystal, and slimy mud sprites retain the packaged CC BY 3.0 attribution.

- The National Institute of Standards and Technology (NIST), [Atomic Weights and Isotopic Compositions](https://physics.nist.gov/cgi-bin/Compositions/stand_alone.pl?ele=&ascii=ascii2&isotype=some), supplied the atomic numbers, symbols and published weight notation. The project separated bracketed single mass numbers from standard weights and kept the source's weight ranges and uncertainty notation. [NIST copyright and data guidance](https://www.nist.gov/copyrights-disclaimers).
- The National Library of Medicine's NCBI [PubChem Periodic Table](https://pubchem.ncbi.nlm.nih.gov/periodic-table/) supplied English element names and a second check of atomic numbers and symbols. Only those basic identity facts were selected from the [CSV](https://pubchem.ncbi.nlm.nih.gov/rest/pug/periodictable/CSV). [PubChem data provenance and download guidance](https://pubchem.ncbi.nlm.nih.gov/docs/downloads).
- The Copper Development Association and the Canadian Copper & Brass Development Association's [Copper Brass Bronze Design Handbook (A4039)](https://live.copper.org/publications/pub_list/pdf/A4039-ArchitecturalApplications.pdf), Tables 1 and 4, are the sources of selected grade, density, tensile-strength and elongation facts for C11000 and C26000. The data files contain the selected values, unit conversions and conditions in a project-specific format. The density of C11000 is shared between the example tempers. No handbook text, imagery, layout or full table is distributed.
- The [CDA C26000 alloy entry](https://alloys.copper.org/alloy/C26000) supplies selected H02 flat-product reference facts. The C11000 H01 data also use selected thermal and electrical values from Table 1 of CDA A4039. The reported conductivity was reciprocated to obtain the reference electrical resistivity.
- NIST [SRD 150, evaluated sintered alpha-alumina](https://srdata.nist.gov/CeramicDataPortal/Pds/Scdaos) supplies selected numerical facts and reported standard uncertainties. The portal carries a Department of Commerce copyright notice. The NIST cryogenic coefficients for [6061-T6](https://trc.nist.gov/cryogenics/materials/6061%20Aluminum/6061_T6Aluminum_rev.htm) and [304 stainless steel](https://trc.nist.gov/cryogenics/materials/304Stainless/304Stainless_rev.htm) were evaluated at 293 K to produce scalar fit values. Other NIST references are [elemental densities](https://physics.nist.gov/PhysRefData/XrayMassCoef/tab1.html), the [ITS-90 copper fixed point](https://www.nist.gov/publications/binary-metal-carbon-phase-transition-temperatures), and the [S30400 permeability discussion](https://tsapps.nist.gov/publication/get_pdf.cfm?pub_id=919229).
- Jungwirth et al., [broadband relative permittivity of fused silica](https://www.nist.gov/publications/measuring-permittivity-fused-silica-planar-wafer-structures-325-ghz), supplied one wafer measurement. The source-reported uncertainty and frequency range are retained in its conditions.
- Selected specimen and reference facts come from NASA Technical Reports [19810016583, Table II-9](https://ntrs.nasa.gov/citations/19810016583), [19830015335, Table I](https://ntrs.nasa.gov/citations/19830015335), and [19840019767, Table 2](https://ntrs.nasa.gov/citations/19840019767). The selected composite values use the stated dry, unnotched, 0-degree coupon condition.
- Government references include USGS [mineral density](https://pubs.usgs.gov/of/1994/0260p/report.pdf) and [Mohs reference minerals](https://pubs.usgs.gov/gip/gemstones/mineral.html), as well as USDA Forest Products Laboratory [FPL-GTR-282, Chapter 5, Table 5-3a](https://research.fs.usda.gov/treesearch/62244). The white oak density was estimated from the stated specific gravity and moisture mass basis.
- Selected manufacturer values are from [Kaiser Aluminum 6061 technical data](https://online.kaiseraluminum.com/depot/PublicProductInformation/Document/1015/Kaiser_Aluminum_6061_Sheet_Coil_and_Plate.pdf), [Röhm technical information 211-1](https://www.plexiglas.de/files/plexiglas-content/pdf/technische-informationen/211-1-PLEXIGLAS-GS-XT-DE.pdf), and [Uddeholm Sverker 21 technical data](https://www.uddeholm.com/app/uploads/sites/241/2024/05/Tech-Uddeholm-Sverker-21-EN.pdf). These entries identify the supplied grades and retain the original test context.
- Gravimetric corrosion, oxide mass gain, and specific wear rates use Buruiană et al. [DOI 10.3390/ma17235979](https://doi.org/10.3390/ma17235979), Ma et al. [DOI 10.3390/coatings11080880](https://doi.org/10.3390/coatings11080880), and Liu et al. [DOI 10.3390/ma16124487](https://doi.org/10.3390/ma16124487), each under [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/). Each record selects one reported condition and normalizes units where needed.

Additional source entries include selected numerical facts, applicability notes and citations in the project's data format. External reports, graphics and tables remain at their publishers.

Castbound's own work is licensed under MIT. See [LICENSE](LICENSE).
