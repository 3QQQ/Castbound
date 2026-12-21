package dev.forgebound.progression;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.forgebound.api.v1.ForgeboundApi;
import dev.forgebound.equipment.EquipmentContent;
import dev.forgebound.material.MaterialReload;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import java.util.List;
import java.util.UUID;
import java.util.WeakHashMap;

import static dev.forgebound.progression.Progression.*;

/** The client chooses an entry in an expiring server quote; it cannot supply a price or a stack. */
final class StudyBook {
    private static final ResourceLocation MANUAL=ResourceLocation.fromNamespaceAndPath(ID,"training_manual");
    private StudyBook() {}
    record Offer(UUID nonce, List<Technique> choices, java.util.Map<Technique,ResourceLocation> linked, int selected,
                 int cost, int retained, int goal, int practice) implements CustomPacketPayload {
        static final Type<Offer> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(ID,"study"));
        static final StreamCodec<ByteBuf,Offer> CODEC = ByteBufCodecs.fromCodec(RecordCodecBuilder.create(i->i.group(
                UUIDUtil.CODEC.fieldOf("nonce").forGetter(Offer::nonce),
                Technique.CODEC.listOf().fieldOf("choices").forGetter(Offer::choices),
                Codec.unboundedMap(Technique.CODEC,ResourceLocation.CODEC).fieldOf("linked").forGetter(Offer::linked),
                Codec.INT.fieldOf("selected").forGetter(Offer::selected),
                Codec.INT.fieldOf("cost").forGetter(Offer::cost),
                Codec.INT.fieldOf("retained").forGetter(Offer::retained),
                Codec.INT.fieldOf("goal").forGetter(Offer::goal),
                Codec.INT.fieldOf("practice").forGetter(Offer::practice)
        ).apply(i,Offer::new)));
        @Override public Type<Offer> type(){return TYPE;}
    }

    record Select(UUID nonce, int index) implements CustomPacketPayload {
        static final Type<Select> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(ID,"choose"));
        static final StreamCodec<ByteBuf,Select> CODEC = StreamCodec.composite(
                UUIDUtil.STREAM_CODEC,Select::nonce,ByteBufCodecs.VAR_INT,Select::index,Select::new);
        @Override public Type<Select> type(){return TYPE;}
    }

    static void packets(RegisterPayloadHandlersEvent event) {
        event.registrar("1")
                .playToClient(Offer.TYPE, Offer.CODEC,(offer,ctx)->StudyScreen.open(offer))
                .playToServer(Select.TYPE,Select.CODEC,(request,ctx)->{
                    if (ctx.player() instanceof ServerPlayer player) confirm(player,request);
                });
    }

    private record Pending(Offer offer, InteractionHand hand, ItemStack gear, ItemStack snapshot,
                           UUID revision, long expires) {}
    private static final WeakHashMap<ServerPlayer,Pending> PENDING = new WeakHashMap<>();

    static int price(Player player, ItemStack stack, Training state) {
        var current=study(stack);
        return current==null || player.hasInfiniteMaterials() ? 0
                : FOCUS.price(Math.max(current.peak(),FOCUS.stage(state.practice(),state.practiceBase(),true)));
    }

    private static ItemStack gear(Player player,InteractionHand hand) {
        return player.getItemInHand(hand==InteractionHand.MAIN_HAND ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND);
    }

    private static boolean reject(ServerPlayer player,String reason) {
        player.displayClientMessage(Component.translatable(ID+"."+reason),true);
        return false;
    }

    static boolean open(ServerPlayer player,InteractionHand hand) {
        PENDING.remove(player);
        var stack=gear(player,hand);
        if(!EquipmentContent.isWorkingGear(stack) || player.isSpectator())return false;
        var level=player.serverLevel();
        var state=projected(level,stack,get(stack));
        var options=Technique.choices(level,stack);
        if (Technique.field(stack) && (!workHooks || !FieldPractice.ready(stack)))
            return reject(player,workHooks?"farm_locked":"old_core");
        if(options.isEmpty())return reject(player,"unavailable");
        if(displayedRank(state)<1 || state.practiceBase()==0)return reject(player,"locked");
        var current=study(stack);
        if(current!=null && !options.contains(current.path()))return reject(player,"paused");
        var traits=ForgeboundApi.traitLevels(level,stack);
        var linked=new java.util.EnumMap<Technique,ResourceLocation>(Technique.class);
        for(var path:options) {
            var id=path.match(level,traits);
            if(id!=null)linked.put(path,id);
        }
        var offer=new Offer(UUID.randomUUID(),options,linked,current==null?-1:options.indexOf(current.path()),
                price(player,stack,state),current==null?state.practice():FOCUS.retained(state.practice()),
                FOCUS.techniqueGoal(selectedBase(level,stack,state.practiceBase())),state.practice());
        PENDING.put(player,new Pending(offer,hand,stack,stack.copy(),MaterialReload.revision(level.getServer().getResourceManager()),
                level.getGameTime()+1200));
        if (player.connection.hasChannel(Offer.TYPE)) PacketDistributor.sendToPlayer(player,offer);
        return true;
    }

    static Offer pending(ServerPlayer player) {
        var pending=PENDING.get(player);
        return pending==null?null:pending.offer;
    }

    static boolean confirm(ServerPlayer player, Select request) {
        var pending=PENDING.get(player);
        if(pending==null || !pending.offer.nonce.equals(request.nonce))return false;
        PENDING.remove(player);
        var offer=pending.offer;
        if(request.index<0 || request.index>=offer.choices.size() || request.index==offer.selected)return false;
        var level=player.serverLevel();
        var stack=gear(player,pending.hand);
        if(!player.isAlive() || player.isSpectator() || level.getGameTime()>pending.expires ||
                stack!=pending.gear || !ItemStack.matches(stack,pending.snapshot) ||
                !player.getItemInHand(pending.hand).is(net.minecraft.core.registries.BuiltInRegistries.ITEM.get(MANUAL)) ||
                !EquipmentContent.isWorkingGear(stack) ||
                !pending.revision.equals(MaterialReload.revision(level.getServer().getResourceManager())) ||
                !offer.choices.equals(Technique.choices(level,stack)))return reject(player,"stale");
        var state=projected(level,stack,get(stack));
        int selectedBase=selectedBase(level,stack,state.practiceBase());
        int keep=study(stack)==null ? state.practice() : FOCUS.retained(state.practice());
        if(displayedRank(state)<1 || price(player,stack,state)!=offer.cost || keep!=offer.retained ||
                FOCUS.techniqueGoal(selectedBase)!=offer.goal)return reject(player,"stale");
        if(player.experienceLevel<offer.cost){
            player.displayClientMessage(Component.translatable(ID+".insufficient",offer.cost),true);
            return false;
        }
        var target=offer.choices.get(request.index);
        if(offer.cost>0)player.giveExperienceLevels(-offer.cost);
        stack.set(TRAINING.get(),new Training(state.experience(),keep,state.awarded(),target.focus,
                state.level(),state.next(),selectedBase));
        stack.set(STUDY.get(),new Technique.Study(target,UUID.randomUUID(),FOCUS.stage(keep,selectedBase,true)));
        player.getCooldowns().addCooldown(player.getItemInHand(pending.hand).getItem(),10);
        player.displayClientMessage(Component.translatable(ID+".chosen",target.title(),keep,offer.goal),true);
        return true;
    }
}
