package dev.forgebound.progression;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.List;

/** Same 412 x 200 spread and text columns as the workshop manuals. */
final class StudyScreen extends Screen {
    private static final ResourceLocation BOOK=ResourceLocation.fromNamespaceAndPath("forgebound","textures/gui/manual/book.png");
    private static final int INK=0xff33281c, LINK=0xff1b5671, COPPER=0xff8a3e1d;
    private record Hit(int x,int y,int width,Runnable action) {}
    private record Row(FormattedCharSequence text,int color) {}
    private final List<Hit> links=new ArrayList<>();
    private final StudyBook.Offer offer;
    private int page;
    private boolean confirming;
    private double pointerX,pointerY;
    private float scale,x,y;

    static void open(StudyBook.Offer offer) { Minecraft.getInstance().setScreen(new StudyScreen(offer)); }

    private StudyScreen(StudyBook.Offer offer) {
        super(Component.translatable("item.forgebound_progression.training_manual"));
        this.offer=offer;
        page=Math.max(0,offer.selected());
    }
    @Override protected void init(){
        scale=Math.min(1F,Math.min((width-6)/412F,(height-6)/200F));
        x=(width-412*scale)/2;
        y=(height-200*scale)/2;
    }
    private static Component label(String key,Object... args){
        return Component.translatable(Progression.ID+"."+key,args);
    }
    private void line(GuiGraphics g,Component text,int px,int py,int color) {
        var pose=g.pose();
        pose.pushPose();
        pose.translate(px,py,0);
        float fit=Math.min(1F,163F/Math.max(1,font.width(text)));
        pose.scale(fit,fit,1);
        g.drawString(font,text,0,0,color,false);
        pose.popPose();
    }
    private void append(List<Row> rows,Component text,int color) {
        for(var part:font.split(text,164))rows.add(new Row(part,color));
    }
    private void paragraph(GuiGraphics g,List<Row> rows,int left,int top,int bottom) {
        var pose=g.pose();
        pose.pushPose();
        pose.translate(left,top,0);
        int height=font.lineHeight+2;
        float fit=Math.min(1F,(float)(bottom-top)/Math.max(1,rows.size()*height));
        pose.scale(fit,fit,1);
        for(int i=0;i<rows.size();i++){
            var row=rows.get(i);
            g.drawString(font,row.text,0,i*height,row.color,false);
        }
        pose.popPose();
    }
    private void link(GuiGraphics g,Component line,int px,int py,boolean selected,Runnable action){
        boolean hover=pointerX>=px-3 && pointerX<px+164 && pointerY>=py-2 && pointerY<py+11;
        if(selected || hover)g.fill(px-3,py-2,px+164,py+10,hover?0x4935949c:0x32a26725);
        line(g,line,px,py,selected?COPPER:LINK);
        links.add(new Hit(px-3,py-2,167,action));
    }
    @Override public void renderBackground(GuiGraphics g,int mouseX,int mouseY,float tick){
        renderTransparentBackground(g);
        links.clear();
        pointerX=(mouseX-x)/scale;
        pointerY=(mouseY-y)/scale;
        var pose=g.pose();
        pose.pushPose();
        pose.translate(x,y,0);
        pose.scale(scale,scale,1);
        g.blit(BOOK,0,0,0,0,412,200,512,512);
        g.blit(BOOK,0,0,0,200,412,200,512,512);
        line(g,title,23,18,INK);
        line(g,label("points",offer.practice(),offer.goal()),23,33,INK);
        for(int i=0;i<offer.choices().size();i++){
            int index=i;
            var choice=offer.choices().get(i);
            var name=i==offer.selected()?label("current",choice.title()):choice.title();
            link(g,name,23,49+i*16,page==i,()->{page=index;confirming=false;});
        }
        var hints=new ArrayList<Row>();
        append(hints,label(offer.selected()<0?"first":"choose_hint"),INK);
        paragraph(g,hints,23,148,181);
        var path=offer.choices().get(page);
        line(g,path.title(),225,18,COPPER);
        var rows=new ArrayList<Row>();
        append(rows,path.text("use"),INK);
        int practice=page==offer.selected()?offer.practice():offer.retained();
        int tier=(int)Math.min(4,4L*practice/offer.goal());
        if(confirming){
            append(rows,label("confirm_text",offer.cost(),offer.practice(),practice,tier),COPPER);
            append(rows,label("keep_xp"),INK);
            paragraph(g,rows,225,34,139);
            link(g,label("back"),225,145,false,()->confirming=false);
        } else {
            for(int i=1;i<=4;i++) {
                long required=(i*(long)offer.goal()+3)/4;
                append(rows,Component.literal((i<=tier?"◆ ":"◇ ")+required+"  ").append(path.text("step"+i)),i<=tier?COPPER:INK);
            }
            var linked=offer.linked().get(path);
            if(linked!=null) {
                append(rows,label("synergy",Component.translatable(linked.toLanguageKey("trait"))),LINK);
                append(rows,path.text("link"),LINK);
            }
            paragraph(g,rows,225,34,144);
            line(g,page!=offer.selected()?label("price_short",offer.cost(),practice)
                    :label("points",practice,offer.goal()),225,148,INK);
        }
        if(page!=offer.selected())link(g,label(confirming?"confirm":"review"),225,168,true,()->{
            if(!confirming){confirming=true;return;}
            PacketDistributor.sendToServer(new StudyBook.Select(offer.nonce(),page));
            onClose();
        });
        else line(g,label("current",path.title()),225,168,INK);
        pose.popPose();
    }
    @Override public boolean mouseClicked(double mx,double my,int button) {
        double a=(mx-x)/scale,b=(my-y)/scale;
        if(button==0)for(var hit:links)if(a>=hit.x && a<hit.x+hit.width && b>=hit.y && b<hit.y+13){
            hit.action.run();
            return true;
        }
        return super.mouseClicked(mx,my,button);
    }
    @Override public boolean isPauseScreen(){return false;}
}
