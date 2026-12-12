package dev.forgebound.equipment;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.forgebound.Forgebound;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.font.TextFieldHelper;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RegisterColorHandlersEvent;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;

@EventBusSubscriber(modid = Forgebound.MOD_ID, value = Dist.CLIENT)
final class BattleSignClient {
    @SubscribeEvent public static void screen(RegisterMenuScreensEvent event) { event.register(PlacedBattleSign.MENU.get(), EditorScreen::new); }
    @SubscribeEvent public static void renderer(EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(PlacedBattleSign.TYPE.get(), Lettering::new);
    }
    @SubscribeEvent public static void colors(RegisterColorHandlersEvent.Block event) {
        event.register((state, level, pos, index) -> level != null && pos != null && level.getBlockEntity(pos) instanceof PlacedBattleSign.Sign sign
                ? LinkedEquipmentSprites.signColor(sign.material()) : 0xFFFFFF, PlacedBattleSign.BLOCK.get());
    }
    private static int ink(int rgb) {
        double light = (rgb >> 16 & 255)*.299 + (rgb >> 8 & 255)*.587 + (rgb & 255)*.114;
        return light >= 105 ? 0xFF000000 : light >= 93 ? 0xFFAAAAAA : 0xFFFFFFFF;
    }
    private static final class Lettering implements BlockEntityRenderer<PlacedBattleSign.Sign> {
        private final Font font;
        Lettering(BlockEntityRendererProvider.Context context) { font = context.getFont(); }
        @Override public void render(PlacedBattleSign.Sign sign, float tick, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
            var user = Minecraft.getInstance().player;
            var lines = sign.lines(user != null && user.isTextFilteringEnabled());
            int color = ink(LinkedEquipmentSprites.signColor(sign.material()));
            pose.pushPose();
            pose.translate(.5,1.065,.5);
            pose.mulPose(Axis.YP.rotationDegrees(-sign.getBlockState().getValue(BlockStateProperties.HORIZONTAL_FACING).toYRot()));
            pose.translate(0,0,.081);
            pose.scale(1F/90,-1F/90,1F/90);
            for(int i=0;i<lines.size();i++) {
                var line = font.plainSubstrByWidth(lines.get(i),PlacedBattleSign.WIDTH);
                font.drawInBatch(line,-font.width(line)/2F,10*i,color,false,pose.last().pose(),buffers,Font.DisplayMode.NORMAL,0,light);
            }
            pose.popPose();
        }
    }
    private static final class EditorScreen extends AbstractContainerScreen<PlacedBattleSign.Editor> {
        private static final ResourceLocation TEXTURE = EquipmentContent.id("textures/gui/workshop/battlesign_text.png");
        private final List<String> lines;
        private TextFieldHelper input;
        private int row;
        private boolean sent;
        EditorScreen(PlacedBattleSign.Editor menu, Inventory inv, Component title) {
            super(menu,inv,title);
            imageWidth=100; imageHeight=110;
            lines=new ArrayList<>(menu.lines);
        }
        @Override protected void init() {
            super.init();
            input=new TextFieldHelper(() -> lines.get(row), value -> lines.set(row,value),
                    TextFieldHelper.createClipboardGetter(minecraft),TextFieldHelper.createClipboardSetter(minecraft),
                    value -> value.length() <= PlacedBattleSign.WIDTH && font.width(value) <= PlacedBattleSign.WIDTH);
            addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, button -> onClose()).bounds(leftPos,topPos+100,100,20).build());
        }
        @Override protected void renderBg(GuiGraphics g,float tick,int mouseX,int mouseY) {
            int tint=LinkedEquipmentSprites.signColor(menu.material);
            g.setColor((tint>>16&255)/255F,(tint>>8&255)/255F,(tint&255)/255F,1);
            g.blit(TEXTURE,leftPos,topPos+3,0,0,100,103);
            g.setColor(1,1,1,1);
        }
        @Override protected void renderLabels(GuiGraphics g,int mouseX,int mouseY) {
            int color=ink(LinkedEquipmentSprites.signColor(menu.material));
            for(int i=0;i<lines.size();i++) {
                String line=lines.get(i);
                int x=50-font.width(line)/2, y=7+10*i;
                g.drawString(font,line,x,y,color,false);
                if(i==row) {
                    g.drawString(font,">",x-7,y,color,false); g.drawString(font,"<",x+font.width(line)+2,y,color,false);
                    int caret=x+font.width(line.substring(0,input.getCursorPos()));
                    if ((net.minecraft.Util.getMillis()/450)%2==0) g.fill(caret,y,caret+1,y+9,color);
                }
            }
        }
        private void select(int next) {
            row=Math.floorMod(next,lines.size()); input.setCursorToEnd();
        }
        @Override public boolean keyPressed(int key,int scan,int modifiers) {
            if(key==GLFW.GLFW_KEY_ESCAPE) {onClose();return true;}
            if(key==GLFW.GLFW_KEY_UP || key==GLFW.GLFW_KEY_DOWN || key==GLFW.GLFW_KEY_ENTER || key==GLFW.GLFW_KEY_KP_ENTER) {
                select(row+(key==GLFW.GLFW_KEY_UP?-1:1));return true;
            }
            if(key==GLFW.GLFW_KEY_F && Screen.hasAltDown()){input.insertText("§");return true;}
            input.keyPressed(key);
            return true;
        }
        @Override public boolean charTyped(char ch,int modifiers) {
            if(!Screen.hasAltDown()) input.charTyped(ch);
            return true;
        }
        @Override public boolean mouseClicked(double x,double y,int button) {
            int line=(int)Math.floor((y-topPos-7)/10);
            if(button==0 && x>=leftPos && x<leftPos+100 && line>=0 && line<lines.size()) { select(line);return true; }
            return super.mouseClicked(x,y,button);
        }
        @Override public void onClose() {
            if(!sent) { sent=true; PacketDistributor.sendToServer(new PlacedBattleSign.Submit(menu.containerId,List.copyOf(lines))); }
            super.onClose();
        }
    }
}
