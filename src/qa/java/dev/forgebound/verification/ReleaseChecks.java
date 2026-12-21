package dev.forgebound.verification;

import com.google.gson.GsonBuilder;
import com.mojang.logging.LogUtils;
import dev.forgebound.api.v1.ForgeboundApi;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.nio.file.Files;
import java.util.LinkedHashMap;
import java.util.Map;

/** Only enabled explicitly in a disposable world. This module is excluded from all runtime bundles. */
@Mod("forgebound_qa")
public final class ReleaseChecks {
    private final Map<String,Object> result = new LinkedHashMap<>();
    private final String stage = System.getProperty("forgebound.qa", "");
    private int ticks;
    private boolean done;
    private CatalogChecks catalog;
    private PriceChecks prices;
    private ReloadChecks reload;
    private EnergyChecks energy;
    private CastingContinuity casting;
    private FoundryEndurance endurance;
    private NuggetChecks nuggets;

    public ReleaseChecks() {
        if (!stage.isEmpty()) NeoForge.EVENT_BUS.addListener(this::tick);
    }

    private void tick(ServerTickEvent.Post event) {
        if (done || ++ticks < 25) return;
        var server = event.getServer();
        try {
            var dir = server.getWorldPath(LevelResource.ROOT).resolve("forgebound-qa");
            check(Files.isRegularFile(dir.resolve("disposable")), "Missing disposable world marker");
            result.put("stage", stage);
            result.put("api", ForgeboundApi.version().toString());
            switch (stage) {
                case "focus_seed", "focus", "focus_custom", "focus_curve", "focus_save", "focus_restore", "focus_switch" ->
                        new FocusChecks(new WorldChecks(server,dir,result)).run(stage);
                case "installation" -> new WorldChecks(server,dir,result).installation();
                case "paths","paths_restore","paths_farm","paths_combat","paths_old","paths_override","paths_core",
                        "paths_work","paths_guard","paths_range","paths_craft","paths_tiers","paths_service",
                        "arts_melee","arts_ranged","arts_defense","arts_area","arts_restore","arts_catalog","arts_crops",
                        "arts_travel","arts_newwork","arts_loadout","arts_travel_restore","arts_travel_water",
                        "arts_balance_cost","arts_balance_curve","arts_balance_combat","arts_balance_material","arts_balance_guard","arts_balance_custom",
                        "arts_balance_batch","arts_matrix_work","arts_matrix_melee","arts_matrix_defense","arts_matrix_curve","arts_matrix_stacked","arts_matrix_links","arts_matrix_mixedarmor","arts_matrix_sweep","arts_matrix_ceiling","arts_affinity_core","arts_affinity_pack","arts_affinity_retry","arts_affinity_r7","arts_affinity_r7_override" ->
                        new PathChecks(new WorldChecks(server,dir,result)).run(stage);
                case "merged_catalog" -> CatalogChecks.verifyMerged(server, result);
                case "arts_affinity_r7_sources" -> AffinityAcquisitionChecks.verifySources(server,result);
                case "extensions" -> {
                    var world = new WorldChecks(server, dir, result);
                    world.installation();
                    new ExtensionChecks(world).run();
                }
                case "nuggets" -> {
                    if (nuggets == null) nuggets = new NuggetChecks(new WorldChecks(server,dir,result));
                    if (!nuggets.advance()) return;
                }
                case "soak" -> {
                    if (endurance == null) endurance = new FoundryEndurance();
                    if (!endurance.advance(server, result)) return;
                }
                case "seed" -> new WorldChecks(server,dir,result).seed();
                case "restore" -> new WorldChecks(server,dir,result).restore();
                case "confirm" -> new WorldChecks(server,dir,result).confirm();
                case "service" -> new WorkshopChecks(new WorldChecks(server,dir,result)).run();
                case "links" -> new WorkshopChecks(new WorldChecks(server,dir,result)).externalContent();
                case "capture" -> new QuoteFixture().capture(server,dir,result);
                case "casting" -> {
                    if (casting==null) casting=new CastingContinuity(server.overworld(),result);
                    if (!casting.advance()) return;
                }
                case "energy" -> {
                    if (energy==null) energy=new EnergyChecks(new WorldChecks(server,dir,result));
                    if (!energy.advance()) return;
                }
                case "reload" -> {
                    if (reload==null) reload=new ReloadChecks(server,result);
                    if (!reload.advance()) return;
                }
                case "pricing" -> {
                    if (prices==null) prices=new PriceChecks(server,result);
                    if (!prices.advance()) return;
                }
                case "before", "after" -> {
                    if (catalog==null) catalog=new CatalogChecks(new WorldChecks(server,dir,result));
                    if (!catalog.advance()) return;
                }
                default -> throw new IllegalArgumentException("Unknown QA stage " + stage);
            }
            finish(server,null);
        } catch (Throwable failure) {
            finish(server, failure);
        }
    }

    private void finish(MinecraftServer server, Throwable failure) {
        done = true;
        if (failure != null) {
            result.put("failure", failure.toString());
            LogUtils.getLogger().error("FORGEBOUND QA FAILED " + stage, failure);
        }
        try {
            var dir = server.getWorldPath(LevelResource.ROOT).resolve("forgebound-qa");
            if (Files.isRegularFile(dir.resolve("disposable")) && stage.matches("[a-z0-9_-]+")) {
                Files.writeString(dir.resolve(stage+".json"),new GsonBuilder().setPrettyPrinting().create().toJson(result));
                if (failure == null) LogUtils.getLogger().info("FORGEBOUND QA PASS {}", stage);
            }
        } catch (Exception issue) {
            LogUtils.getLogger().error("FORGEBOUND QA REPORT FAILED",issue);
        } finally {
            server.halt(false);
        }
    }

    static void check(boolean ok,String description) {
        if (!ok) throw new IllegalStateException(description);
    }
}
