package dev.forgebound.equipment;

import dev.forgebound.processing.BlockInventoryDrops;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.Filterable;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Containers;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.*;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.extensions.IMenuTypeExtension;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.registries.DeferredRegister;
import org.jetbrains.annotations.Nullable;

import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

final class PlacedBattleSign extends BaseEntityBlock {
    static final int LINES = 5, WIDTH = 90;
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks("forgebound");
    private static final DeferredRegister<BlockEntityType<?>> ENTITIES = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE,"forgebound");
    private static final DeferredRegister<MenuType<?>> MENUS = DeferredRegister.create(Registries.MENU,"forgebound");
    static final Supplier<PlacedBattleSign> BLOCK = BLOCKS.register("placed_battlesign", () ->
            new PlacedBattleSign(Properties.of().strength(0.3F).noOcclusion().sound(SoundType.WOOD)));
    static final Supplier<BlockEntityType<Sign>> TYPE = ENTITIES.register("placed_battlesign", () ->
            BlockEntityType.Builder.of(Sign::new,BLOCK.get()).build(null));
    static final Supplier<MenuType<Editor>> MENU = MENUS.register("battlesign_text", () -> IMenuTypeExtension.create(Editor::new));
    private static final MapCodec<PlacedBattleSign> CODEC = simpleCodec(PlacedBattleSign::new);
    private static final VoxelShape POST = box(7.2,0,7.2,8.8,18,8.8);
    private static final VoxelShape NORTH = Shapes.or(POST,box(0,8,6.72,16,17.6,8));
    private static final VoxelShape SOUTH = Shapes.or(POST,box(0,8,8,16,17.6,9.28));
    private static final VoxelShape EAST = Shapes.or(POST,box(8,8,0,9.28,17.6,16));
    private static final VoxelShape WEST = Shapes.or(POST,box(6.72,8,0,8,17.6,16));

    private PlacedBattleSign(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(BlockStateProperties.HORIZONTAL_FACING,Direction.SOUTH));
    }

    static void register(IEventBus bus) {
        BLOCKS.register(bus);
        ENTITIES.register(bus);
        MENUS.register(bus);
        bus.addListener(PlacedBattleSign::packets);
    }

    static InteractionResult place(UseOnContext context) {
        return PlacedEquipment.place(context,BLOCK.get().defaultBlockState()
                .setValue(BlockStateProperties.HORIZONTAL_FACING,context.getHorizontalDirection().getOpposite()));
    }

    @Override protected MapCodec<? extends BaseEntityBlock> codec() { return CODEC; }
    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block,BlockState> state) { state.add(BlockStateProperties.HORIZONTAL_FACING); }
    @Override protected RenderShape getRenderShape(BlockState state) { return RenderShape.MODEL; }
    @Override protected BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(BlockStateProperties.HORIZONTAL_FACING,rotation.rotate(state.getValue(BlockStateProperties.HORIZONTAL_FACING)));
    }
    @Override protected BlockState mirror(BlockState state, Mirror mirror) { return state.rotate(mirror.getRotation(state.getValue(BlockStateProperties.HORIZONTAL_FACING))); }
    @Override public BlockEntity newBlockEntity(BlockPos pos, BlockState state) { return new Sign(pos,state); }
    @Override protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return switch (state.getValue(BlockStateProperties.HORIZONTAL_FACING)) {
            case NORTH -> NORTH; case EAST -> EAST; case WEST -> WEST; default -> SOUTH;
        };
    }
    @Override protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        if (level.getBlockEntity(pos) instanceof Sign sign && sign.placer != null) {
            var user = level.getServer().getPlayerList().getPlayer(sign.placer);
            sign.placer = null;
            if (user != null) sign.open(user);
        }
    }
    @Override protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (player instanceof ServerPlayer user && level.getBlockEntity(pos) instanceof Sign sign) sign.open(user);
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
    @Override protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState next, boolean moving) {
        if (BlockInventoryDrops.onRemoval(level, state, next) && level.getBlockEntity(pos) instanceof Sign sign) {
            if (!sign.gear.isEmpty()) Containers.dropItemStack(level,pos.getX(),pos.getY(),pos.getZ(),sign.gear);
        }
        super.onRemove(state,level,pos,next,moving);
    }

    static final class Sign extends BlockEntity implements PlacedEquipment {
        private static final Codec<List<Filterable<String>>> TEXT = Filterable.codec(Codec.string(0,WIDTH)).listOf(LINES,LINES);
        private static final List<Filterable<String>> BLANK = Collections.nCopies(LINES,Filterable.passThrough(""));
        private ItemStack gear = ItemStack.EMPTY;
        private List<Filterable<String>> text = BLANK;
        private UUID placer, editor;
        private long session;
        Sign(BlockPos pos,BlockState state) { super(TYPE.get(),pos,state); }
        @Override public void receive(ItemStack stack, Player player) {
            gear = stack;
            placer = player.getUUID();
            changed();
            // A cancelled placement is rolled back before this tick can open an editor.
            level.scheduleTick(worldPosition, BLOCK.get(), 1);
        }
        ResourceLocation material() {
            var parts = InstalledParts.read(gear);
            var head = parts == null ? null : parts.part(0);
            return head == null ? EquipmentContent.id("iron_element_reference") : head.material();
        }
        List<String> lines(boolean filtered) { return text.stream().map(line -> line.get(filtered)).toList(); }
        private boolean accessible(Player player) {
            return !player.isRemoved() && level != null && player.level() == level && player.mayBuild()
                    && level.hasChunkAt(worldPosition) && level.getBlockEntity(worldPosition) == this
                    && player.canInteractWithBlock(worldPosition,4) && level.mayInteract(player,worldPosition);
        }
        private void open(ServerPlayer user) {
            if (!accessible(user) || gear.isEmpty()) return;
            if (editor != null) {
                var previous = user.getServer().getPlayerList().getPlayer(editor);
                if (previous != null && previous.containerMenu instanceof Editor menu && menu.sign == this && menu.stillValid(previous)) return;
            }
            long ticket = ++session;
            editor = user.getUUID();
            var lines = lines(user.isTextFilteringEnabled());
            user.openMenu(new SimpleMenuProvider((id, inv, p) -> new Editor(id,this,ticket,material(),lines), BLOCK.get().getName()),
                    buf -> { buf.writeResourceLocation(material()); lines.forEach(line -> buf.writeUtf(line,WIDTH)); });
        }
        private void changed() {
            setChanged();
            if (level instanceof ServerLevel server) server.sendBlockUpdated(worldPosition,getBlockState(),getBlockState(),Block.UPDATE_CLIENTS);
        }
        @Override protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.saveAdditional(tag,registries);
            tag.put("gear",gear.saveOptional(registries));
            TEXT.encodeStart(NbtOps.INSTANCE,text).result().ifPresent(lines -> tag.put("lines",lines));
        }
        @Override protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.loadAdditional(tag,registries);
            gear = ItemStack.parseOptional(registries,tag.getCompound("gear"));
            text = tag.contains("lines") ? TEXT.parse(NbtOps.INSTANCE,tag.get("lines")).result().orElse(BLANK) : BLANK;
        }
        @Override public CompoundTag getUpdateTag(HolderLookup.Provider registries) { return saveWithoutMetadata(registries); }
        @Override public ClientboundBlockEntityDataPacket getUpdatePacket() { return ClientboundBlockEntityDataPacket.create(this); }
    }

    static final class Editor extends AbstractContainerMenu {
        @Nullable private final Sign sign;
        private final long ticket;
        final ResourceLocation material;
        final List<String> lines;
        private boolean submitted;
        Editor(int id, Inventory inventory, RegistryFriendlyByteBuf buf) {
            this(id,null,0,buf.readResourceLocation(),java.util.stream.IntStream.range(0,LINES).mapToObj(i -> buf.readUtf(WIDTH)).toList());
        }
        Editor(int id,@Nullable Sign sign,long ticket,ResourceLocation material,List<String> lines) {
            super(MENU.get(),id);
            this.sign=sign; this.ticket=ticket; this.material=material; this.lines=lines;
        }
        @Override public ItemStack quickMoveStack(Player player,int slot) { return ItemStack.EMPTY; }
        @Override public boolean stillValid(Player player) {
            return sign == null || sign.session == ticket && player.getUUID().equals(sign.editor) && sign.accessible(player);
        }
        @Override public void removed(Player player) {
            super.removed(player);
            if (sign != null && sign.session == ticket && player.getUUID().equals(sign.editor)) sign.editor=null;
        }
        void submit(ServerPlayer user,List<String> lines) {
            if (submitted || sign == null || user.containerMenu != this || !stillValid(user) || lines.size()!=LINES
                    || lines.stream().anyMatch(line -> line.length()>WIDTH || !line.chars().allMatch(c -> net.minecraft.util.StringUtil.isAllowedChatCharacter((char)c) || c=='§'))) return;
            submitted=true;
            user.getTextFilter().processMessageBundle(lines).thenAcceptAsync(filtered -> {
                if (sign.session != ticket || !sign.accessible(user) || filtered.size()!=LINES) return;
                sign.text=filtered.stream().map(value -> user.isTextFilteringEnabled()
                        ? Filterable.passThrough(value.filteredOrEmpty()) : Filterable.from(value)).toList();
                sign.changed();
            },user.getServer());
        }
    }

    record Submit(int container, List<String> lines) implements CustomPacketPayload {
        static final Type<Submit> TYPE = new Type<>(EquipmentContent.id("write_battlesign"));
        static final StreamCodec<ByteBuf,Submit> CODEC = StreamCodec.composite(ByteBufCodecs.VAR_INT,Submit::container,
                ByteBufCodecs.stringUtf8(WIDTH).apply(ByteBufCodecs.list(LINES)),Submit::lines,Submit::new);
        @Override public Type<Submit> type() { return TYPE; }
    }
    private static void packets(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToServer(Submit.TYPE,Submit.CODEC,(payload,context) -> {
            if (context.player() instanceof ServerPlayer user && user.containerMenu instanceof Editor menu
                    && menu.containerId == payload.container()) menu.submit(user,payload.lines());
        });
    }
}
