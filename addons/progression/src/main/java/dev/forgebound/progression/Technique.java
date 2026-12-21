package dev.forgebound.progression;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.forgebound.equipment.EquipmentContent;
import dev.forgebound.api.v1.ForgeboundApi;
import dev.forgebound.equipment.ToolKind;
import dev.forgebound.material.MaterialReload;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.item.ItemStack;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import static dev.forgebound.progression.Progression.Focus.*;

/** One elected technique per equipment stack. Transient combat windows never go into the save. */
enum Technique implements StringRepresentable {
    TUNNEL(MINER,"cobalt_momentum"), PROSPECT(MINER,"magnetic"), SORT(MINER,"petramor"),
    GATHER(MINER,"magnetic"), FELL(MINER,"deciduous"),
    EXECUTE(COMBAT,"insatiable"), BREACH(COMBAT,"knightmetal_valiant"), FRENZY(COMBAT,"jagged"),
    MARKSMAN(COMBAT,"keen"), PIN(COMBAT,"spiny"),
    BRACE(DEFENSE,"stalwart"), ESCAPE(DEFENSE,"entwined"),
    WALL(DEFENSE,"cactus_spikes"), RIPOSTE(DEFENSE,"twilight_stalwart"), PROTECT(DEFENSE,"reinforced"),
    ROW(MINER,"reinforced"), SELECT(MINER,"ecological"), ROTATE(MINER,"ecological"),
    CULTIVATE(MINER,"ecological"), FLOCK(MINER,"reinforced"), ARTISAN(MINER,"reinforced"),
    SWEEP(COMBAT,"prickly",ToolKind.BROADSWORD,ToolKind.BATTLEAXE,ToolKind.WARHAMMER,ToolKind.SCYTHE,ToolKind.CUTLASS),
    LUNGE(COMBAT,"lightweight",ToolKind.LONGSWORD,ToolKind.BATTLEAXE,ToolKind.SPEAR),
    RETREAT(COMBAT,"jagged",ToolKind.RAPIER,ToolKind.DAGGER,ToolKind.LONGSWORD,ToolKind.CUTLASS),
    INTERCEPT(COMBAT,"heavy",ToolKind.SPEAR,ToolKind.WARHAMMER,ToolKind.FRYING_PAN,ToolKind.BATTLESIGN),
    DUEL(COMBAT,"knightmetal_valiant",ToolKind.RAPIER,ToolKind.BROADSWORD,ToolKind.DAGGER,ToolKind.CLEAVER),
    DRIVE(COMBAT,"dense",ToolKind.FRYING_PAN,ToolKind.WARHAMMER,ToolKind.CLEAVER,ToolKind.BATTLESIGN),
    QUICKDRAW(COMBAT,"unburdened",ToolKind.SHORTBOW),
    RANGEFINDER(COMBAT,"woodwind",ToolKind.LONGBOW,ToolKind.CROSSBOW,ToolKind.JAVELIN),
    PURSUIT(COMBAT,"spiny_throw",ToolKind.SHURIKEN,ToolKind.THROWING_KNIFE,ToolKind.JAVELIN),
    FLANK(COMBAT,"keen",ToolKind.SHURIKEN,ToolKind.THROWING_KNIFE,ToolKind.SHORTBOW,ToolKind.LONGBOW),
    SENTRY(DEFENSE,"warded",ToolKind.PLATE_HELMET),
    RALLY(DEFENSE,"stalwart",ToolKind.PLATE_CHESTPLATE),
    SIDESTEP(DEFENSE,"entwined",ToolKind.PLATE_LEGGINGS),
    LANDING(DEFENSE,"skyfall",ToolKind.PLATE_BOOTS),
    SCREENING(DEFENSE,"enderclearance",ToolKind.TRAVELERS_SHIELD,ToolKind.PLATE_SHIELD,ToolKind.BATTLESIGN),
    TRENCH(MINER,"dense_wear",ToolKind.EXCAVATOR,ToolKind.HAMMER),
    PRESERVE(MINER,"petramor",ToolKind.HAMMER,ToolKind.EXCAVATOR),
    TRAIL(DEFENSE,"upgrade_traveler_night_vision",ToolKind.PLATE_HELMET),
    NIGHTWATCH(DEFENSE,"upgrade_traveler_night_vision",ToolKind.PLATE_HELMET),
    STEALTH(DEFENSE,"upgrade_traveler_stealth",ToolKind.PLATE_CHESTPLATE),
    SWIMMER(DEFENSE,"upgrade_traveler_dodge",ToolKind.PLATE_CHESTPLATE),
    DESCENT(DEFENSE,"upgrade_feather_fall",ToolKind.PLATE_LEGGINGS),
    TOUCHDOWN(DEFENSE,"upgrade_double_jump",ToolKind.PLATE_LEGGINGS),
    WADING(DEFENSE,"upgrade_waterwalk",ToolKind.PLATE_BOOTS),
    STEPPER(DEFENSE,"upgrade_double_jump",ToolKind.PLATE_BOOTS),
    LEVELING(MINER,"dense_wear",ToolKind.SHOVEL,ToolKind.EXCAVATOR),
    TENDING(MINER,"ecological",ToolKind.SCYTHE,ToolKind.MATTOCK),
    STRIPWOOD(MINER,"reinforced",ToolKind.HATCHET,ToolKind.LUMBER_AXE),
    PATTERN(MINER,"ductile",ToolKind.CHISEL),
    DRAWKNIFE(COMBAT,"jagged",ToolKind.DAGGER),
    SUPPRESS(COMBAT,"entangled_bowstring",ToolKind.CROSSBOW),
    LOADOUT(COMBAT,"entangled_bowstring",ToolKind.CROSSBOW);

    final Progression.Focus focus;
    final ResourceLocation affinity;
    boolean travel() {
        return switch(this) {
            case TRAIL,NIGHTWATCH,STEALTH,SWIMMER,DESCENT,TOUCHDOWN,WADING,STEPPER -> true;
            default -> false;
        };
    }
    private final java.util.Set<ToolKind> eligible;
    Technique(Progression.Focus focus,String trait,ToolKind... kinds) {
        eligible=java.util.Set.of(kinds);
        this.focus=focus;
        this.affinity=ResourceLocation.fromNamespaceAndPath("forgebound",trait);
    }

    public String getSerializedName() { return name().toLowerCase(Locale.ROOT); }

    Component title() { return text("title"); }
    boolean projectile() {
        return this==MARKSMAN || this==PIN || this==QUICKDRAW || this==RANGEFINDER || this==PURSUIT || this==FLANK
                || this==DRAWKNIFE || this==SUPPRESS || this==LOADOUT;
    }
    Component text(String part) { return Component.translatable(Progression.ID+".path."+getSerializedName()+"."+part); }
    static final Codec<Technique> CODEC=StringRepresentable.fromEnum(Technique::values);
    record Study(Technique path, UUID identity, int peak) {
        static final Codec<Study> CODEC=RecordCodecBuilder.create(i->i.group(
                Technique.CODEC.fieldOf("path").forGetter(Study::path),
                UUIDUtil.CODEC.fieldOf("identity").forGetter(Study::identity),
                Codec.intRange(0,FocusRules.STAGES).fieldOf("peak").forGetter(Study::peak)
        ).apply(i,Study::new));
    }

    private static final Codec<List<Technique>> OPTIONS=CODEC.listOf().validate(list ->
            list.size()<=6 && list.stream().distinct().count()==list.size()
                    ? com.mojang.serialization.DataResult.success(list)
                    : com.mojang.serialization.DataResult.error(()->"Expected at most six unique workshop techniques"));
    static final MaterialReload.Extension<Map<ResourceLocation,List<Technique>>> PROFILES=MaterialReload.registerData(
            ResourceLocation.fromNamespaceAndPath(Progression.ID,"specializations"), (packs,catalog)->{
                var values=new java.util.HashMap<ResourceLocation,List<Technique>>();
                packs.read("forgebound/specializations",OPTIONS).forEach((id,entry)->values.put(id,List.copyOf(entry.value())));
                return Map.copyOf(values);
            });

    private static final MaterialReload.Extension<Map<ResourceLocation,List<ResourceLocation>>> LINKS=
            MaterialReload.registerData(ResourceLocation.fromNamespaceAndPath(Progression.ID,"focus_links"), (packs,catalog)->{
                var links=new java.util.HashMap<ResourceLocation,List<ResourceLocation>>();
                packs.read("forgebound/focus_links",ResourceLocation.CODEC.listOf())
                        .forEach((id,entry)->links.put(id,List.copyOf(entry.value())));
                return Map.copyOf(links);
            });

    ResourceLocation match(ServerLevel level,Map<ResourceLocation,Integer> traits) {
        var overrides=LINKS.get(level.getServer().getResourceManager());
        var id=ResourceLocation.fromNamespaceAndPath(Progression.ID,getSerializedName());
        for(var trait:overrides.getOrDefault(id,List.of(affinity)))
            if(traits.getOrDefault(trait,0)>0)return trait;
        return null;
    }

    boolean linked(ServerLevel level,ItemStack gear) {
        return !gear.isEmpty() && match(level,ForgeboundApi.traitLevels(level,gear))!=null;
    }

    static boolean field(ItemStack tool) {
        var id=EquipmentContent.gearDefinition(tool);
        return id!=null && id.getNamespace().equals("forgebound_agriculture")
                && (id.getPath().equals("field_hoe") || id.getPath().equals("harvest_sickle"));
    }

    private boolean supports(ToolKind kind,ItemStack tool) {
        if(travel()) {
            var id=EquipmentContent.gearDefinition(tool);
            if(id==null || !id.getNamespace().equals("forgebound") || !eligible.contains(kind))return false;
            return id.getPath().equals(switch(this){
                case TRAIL,NIGHTWATCH -> "travel_goggles";
                case STEALTH,SWIMMER -> "travel_vest";
                case DESCENT,TOUCHDOWN -> "travel_wings";
                case WADING,STEPPER -> "travel_boots";
                default -> "";
            });
        }
        if (field(tool)) {
            if (!Progression.workHooks) return false;
            boolean hoe=kind==ToolKind.HOE;
            return this==SELECT || (hoe ? this==ROW : this==ROTATE);
        }
        if(!eligible.isEmpty())return eligible.contains(kind) && (focus!=MINER || Progression.workHooks)
                && (this!=LOADOUT && this!=PATTERN || Progression.extendedWorkHooks);
        if(kind.isShield())return this==WALL || this==RIPOSTE || this==PROTECT;
        if(kind.isPlateArmor())return this==BRACE || this==ESCAPE;
        if(kind==ToolKind.ARROW || kind==ToolKind.BOLT)return false;
        if(kind.isRanged())return this==MARKSMAN || this==PIN;
        if(this==CULTIVATE)return Progression.workHooks && (kind==ToolKind.HOE || kind==ToolKind.MATTOCK);
        if(this==FLOCK)return Progression.workHooks && kind==ToolKind.SHEARS;
        if(this==ARTISAN)return Progression.workHooks && (kind==ToolKind.CHISEL || kind==ToolKind.HATCHET
                || kind==ToolKind.SHOVEL || kind==ToolKind.MATTOCK || kind==ToolKind.LUMBER_AXE);
        if(this==SORT)return Progression.workHooks && (kind==ToolKind.HAMMER || kind==ToolKind.EXCAVATOR
                || kind==ToolKind.LUMBER_AXE || kind==ToolKind.SCYTHE || kind==ToolKind.BATTLEAXE);
        if(this==FELL)return kind==ToolKind.HATCHET || kind==ToolKind.LUMBER_AXE || kind==ToolKind.BATTLEAXE;
        if(this==WALL || this==RIPOSTE)return kind==ToolKind.BATTLESIGN;
        if(this==BREACH && kind==ToolKind.RAPIER)return false;
        return this==EXECUTE || this==BREACH || this==FRENZY || this==TUNNEL || this==PROSPECT || this==GATHER;
    }

    static List<Technique> choices(ServerLevel level,ItemStack tool) {
        var kind=EquipmentContent.gearKind(tool);
        if(kind==null)return List.of();
        var profiles=PROFILES.get(level.getServer().getResourceManager());
        var gear=EquipmentContent.gearDefinition(tool);
        var group=profiles.get(kind.typeId().withPrefix("type/"));
        var chosen=gear==null ? group : profiles.getOrDefault(gear.withPrefix("gear/"),group);
        return chosen==null ? List.of() : chosen.stream().filter(p->p.supports(kind,tool)).toList();
    }

    static Technique active(ServerLevel level,ItemStack stack) {
        Study study=Progression.study(stack);
        if(study==null || !EquipmentContent.isWorkingGear(stack))return null;
        return choices(level,stack).contains(study.path) ? study.path : null;
    }
}
