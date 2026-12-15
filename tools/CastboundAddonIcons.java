import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;

/** Original Castbound add-on emblems. Run with JDK 21 from the root of the project. */
public final class CastboundAddonIcons {
    private static final int INK = 0x0e1120, GOLD = 0xf4af47, LIGHT = 0xffebac, COPPER = 0xc46830;
    private static final int STEEL = 0x7793af, DARK = 0x36415f, WHITE = 0xe3f8ff;
    private static final String[] NAMES = {"progression","metallurgy","arsenal","integration",
            "engineering","arcana","expedition","agriculture"};
    private static final int[] COLORS = {0x5cd8a4,0xff8038,0xed455c,0x4ce5ef,0xffbe5a,0xc483ff,0x65bcff,0x95d845};
    private final BufferedImage tile = new BufferedImage(40, 40, BufferedImage.TYPE_INT_RGB);
    private final Graphics2D g = tile.createGraphics();

    private void r(int c, int x, int y, int w, int h) {
        g.setColor(new Color(c));
        g.fillRect(x,y,w,h);
    }

    private void p(int c, int... coords) {
        var shape = new java.awt.Polygon();
        for (int i=0;i<coords.length;i+=2) shape.addPoint(coords[i], coords[i+1]);
        g.setColor(new Color(c));
        g.fillPolygon(shape);
    }

    private void disc(int c,int radius) {
        for (int x=0;x<40;x++) for (int y=0;y<40;y++) {
            if (Math.hypot(x-19.5,y-19.5)<=radius) r(c,x,y,1,1);
        }
    }

    private void spark(int c,int x,int y) {
        r(c,x-2,y,5,1); r(c,x,y-2,1,5); r(LIGHT,x,y,1,1);
    }

    private void frame(int accent) {
        r(INK,0,0,40,40); r(0x303953,1,1,38,38); r(0x181c2c,2,2,36,36);
        disc(0x21273d,17);disc(0x252d47,14);
        for(int i=0;i<4;i++){
            r(INK,0,0,6,2); r(INK,0,0,2,6);
            r(accent,2,2,5,1); r(accent,2,3,1,4); r(accent,3,3,1,1);
            r(0x515c75,5,5,1,1);r(0x515c75,7,1,5,1);
            g.rotate(Math.PI/2,20,20);
        }
    }

    private void book(){
        for(int i=0;i<2;i++){
            p(INK,3,14,13,12,21,15,21,36,16,36,11,34,3,35);
            p(0x116066,4,15,13,14,20,16,20,34,13,32,4,33);
            p(0x32bd9d,4,15,13,14,20,16,20,32,13,30,4,31);
            p(0xc18a55,6,12,13,12,20,15,20,32,13,29,6,30);
            p(LIGHT,6,12,13,12,20,15,20,29,13,27,6,28);
            r(0xfffee2,7,12,6,2);r(0xedb466,8,19,6,1);r(0xedb466,8,22,7,1);r(0xedb466,8,25,5,1);
            g.translate(40,0);g.scale(-1,1);
        }
        r(INK,17,31,6,4);r(COPPER,18,31,4,3); r(GOLD,18,31,4,1);
        p(INK,20,3,31,15,24,15,24,23,16,23,16,15,9,15);
        p(0x27bd77,20,5,28,13,22,13,22,21,18,21,18,13,12,13);
        p(0xa8ff90,20,5,20,21,18,21,18,13,12,13);
        r(WHITE,19,7,2,3);r(0x51e997,18,24,4,2);spark(GOLD,31,9);
    }

    private void crucible(){
        p(INK,2,14,18,5,29,11,29,14,24,15,23,21,14,27,8,25);
        p(STEEL,4,14,18,7,27,12,21,14,21,20,13,24,9,23);
        p(DARK,5,15,17,10,23,12,19,14,19,19,12,22,10,22);
        p(0xff5b21,5,14,18,8,27,12,20,12,12,17);
        p(0xffc443,8,14,18,9,28,12,20,11,14,15);
        r(LIGHT,14,12,4,1);r(0xc9d9eb,8,18,2,3);
        p(INK,8,28,15,24,35,24,38,30,32,35,11,35);
        p(COPPER,10,29,16,25,34,25,36,30,31,33,12,33);
        p(0x644161,11,29,29,29,30,33,12,33);
        p(0xf7491c,10,28,16,25,34,25,29,30,11,30);
        p(GOLD,13,28,18,26,32,26,28,29,13,29);
        r(LIGHT,19,27,10,1); r(0xff5a20,25,11,4,7); r(0xff5a20,26,16,3,11);
        r(0xffdd48,26,12,2,5);r(LIGHT,27,17,1,7);r(0xff6728,23,28,2,4);
        spark(GOLD,32,17);r(0xff6828,34,21,1,2); r(0xffda69,22,18,1,2);
    }

    private void shield(){
        p(INK,4,10,20,3,36,10,34,24,30,30,20,38,10,30,6,24);
        p(COPPER,6,11,20,5,34,11,32,24,27,30,20,35,12,29,8,24);
        p(GOLD,6,11,20,5,34,11,32,21,26,29,20,33,13,28,8,22);
        p(LIGHT,6,11,20,5,20,12,10,14,8,21);
        p(INK,9,13,20,8,31,13,30,22,26,28,20,32,13,26,10,22);
        p(0x8d284c,10,14,20,9,30,14,29,22,25,27,20,30,14,25,11,21);
        p(0xe13e50,10,14,20,9,20,30,14,25,11,21);
        p(0xff8758,11,14,19,11,12,19);
        p(0x341d45,13,15,20,19,27,15,26,21,20,27,14,21);
        p(GOLD,13,14,20,18,27,14,26,18,20,24,14,18);
        p(LIGHT,13,14,20,18,20,24,14,18);
        r(WHITE,19,12,2,3);spark(GOLD,33,7);
    }

    private void power(){
        r(INK,8,7,24,28);r(INK,12,3,6,5);r(INK,22,3,6,5);
        r(GOLD,13,4,4,4);r(GOLD,23,4,4,4);r(LIGHT,13,4,4,1);r(LIGHT,23,4,4,1);
        r(STEEL,10,8,20,25);r(0xbeddeb,10,8,20,2);r(DARK,11,11,18,21);
        r(INK,12,11,16,20);r(0x154967,13,12,14,18);
        for(int i=0;i<4;i++){r(0x188999,13,15+i*4,14,2);r(0x62f9e5,13,15+i*4,2,2);}
        for(int i=0;i<2;i++){r(INK,4,14,6,13);r(GOLD,5,15,4,3);r(COPPER,5,19,4,3);r(GOLD,5,23,4,3);g.translate(40,0);g.scale(-1,1);}
        p(INK,21,10,27,10,23,18,29,18,16,33,18,23,11,23);
        p(0x52fff9,22,11,25,11,21,19,27,19,17,30,20,22,14,22);
        p(WHITE,22,11,24,11,19,20,25,20,15,21);
        r(0x86ffff,12,32,16,1);spark(0x5efcff,33,10);
    }

    private void cog(){
        for(int i=0;i<8;i++){
            r(INK,16,3,8,8);r(COPPER,17,4,6,7);r(GOLD,17,4,5,5);r(LIGHT,17,4,5,1);
            g.rotate(Math.PI/4,20,20);
        }
        disc(INK,13);disc(0x8f4a34,12);disc(GOLD,11);disc(COPPER,9);disc(INK,8);
        for(int i=0;i<4;i++){r(0xd57225,18,10,4,8);r(GOLD,19,10,2,7);g.rotate(Math.PI/2,20,20);}
        disc(INK,6);disc(STEEL,5);disc(DARK,3);r(WHITE,17,15,6,1);r(0xbacde4,16,16,3,2);r(INK,19,18,2,4);
        for(int i=0;i<4;i++){r(LIGHT,18,8,4,2);r(INK,19,8,1,1);g.rotate(Math.PI/2,20,20);}
        spark(LIGHT,10,11);
    }

    private void crystal(){
        p(INK,20,3,30,14,27,26,20,34,13,26,10,14);
        p(0x6441b1,20,5,28,14,26,25,20,32,14,25,12,14);
        p(0xaa63f6,20,5,28,14,24,16,20,13);
        p(0xd6adff,20,5,20,13,15,16,12,14);
        p(0x8e5afe,12,14,18,17,20,32,14,25);
        p(0x4e2b8f,25,16,28,14,26,25,20,32);
        p(0xf4d0ff,20,9,24,16,20,27,16,16);
        p(WHITE,20,10,20,23,17,16);
        p(0xd46aff,6,18,11,17,5,22,7,26,14,28,24,26,34,20,37,17,35,23,24,29,12,31,5,28,3,24);
        p(LIGHT,5,25,10,28,21,27,31,23,25,27,11,30,5,28);
        spark(0xffbbfd,31,10);spark(0xffb3e8,9,15);spark(GOLD,25,30);
        r(0xb87aff,15,6,1,2);r(0xffe6c7,31,29,1,2);
    }

    private void compass(){
        r(INK,16,2,8,6);r(GOLD,17,3,6,4);r(INK,19,4,2,2);
        disc(INK,15);disc(COPPER,14);disc(GOLD,13);disc(LIGHT,12);disc(INK,11);disc(0x184264,10);
        for(int i=0;i<4;i++){r(0x91c9e2,19,10,2,4);r(0x4c7897,13,13,2,2);g.rotate(Math.PI/2,20,20);}
        p(INK,30,8,24,24,10,32,16,16);
        p(0xdd3f42,29,10,23,23,17,17);
        p(0xff8461,29,10,20,20,17,17);
        p(0x72acdd,11,30,17,17,23,23);
        p(WHITE,11,30,17,17,20,20);
        disc(INK,3);disc(GOLD,2);r(LIGHT,19,19,1,1);spark(WHITE,8,10);
    }

    private void wheat(){
        p(0x487245,9,35,12,35,28,12,26,11);p(LIGHT,9,34,11,34,27,11);
        p(0x469b51,10,33,5,25,5,18,12,22,14,29);p(0xa7d73d,5,18,11,22,13,30);
        p(0x317745,12,33,19,26,28,25,34,23,28,30,20,34);
        p(0x88c93f,13,33,19,27,29,26,33,24,29,28,17,32);
        for(int n=0; n<3; n++){
            int x=15+4*n,y=22-5*n;
            p(INK,x,y+1,x-6,y-3,x-6,y-10,x-1,y-7,x+2,y-3);
            p(GOLD,x,y,x-5,y-4,x-5,y-9,x-1,y-6,x+1,y-3);
            p(LIGHT,x-5,y-9,x-2,y-6,x-1,y-3,x-5,y-6);
            p(INK,x+1,y+2,x+4,y-3,x+12,y-3,x+9,y+2,x+5,y+3);
            p(COPPER,x+1,y+2,x+5,y-2,x+11,y-2,x+8,y+1,x+6,y+2);
            p(GOLD,x+2,y+1,x+5,y-2,x+11,y-2,x+8,y);
        }
        p(INK,24,11,25,5,32,3,31,9,26,13);p(GOLD,25,11,26,6,31,4,30,9);
        r(LIGHT,27,6,2,2);spark(0xffe291,8,9);
    }

    private BufferedImage render(int index){
        frame(COLORS[index]);
        switch(index){
            case 0 -> book(); case 1 -> crucible(); case 2 -> shield(); case 3 -> power();
            case 4 -> cog(); case 5 -> crystal(); case 6 -> compass(); case 7 -> wheat();
        }
        g.dispose();
        var out=new BufferedImage(400,400,BufferedImage.TYPE_INT_RGB);
        var ctx=out.createGraphics();
        ctx.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
        ctx.drawImage(tile,0,0,400,400,null);
        ctx.dispose();
        return out;
    }

    public static void main(String[] args) throws Exception {
        var proof=new BufferedImage(800,400,BufferedImage.TYPE_INT_RGB);
        var sheet=proof.createGraphics();
        sheet.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
        for(int i=0;i<NAMES.length;i++){
            String name=NAMES[i];
            var img=new CastboundAddonIcons().render(i);
            var root = switch (name) {
                case "progression", "metallurgy" -> "addons/" + name + "/";
                default -> "";
            };
            ImageIO.write(img,"png",new File(root+"src/main/resources/forgebound_"+name+".png"));
            sheet.drawImage(img,i%4*200,i/4*200,200,200,null);
        }
        sheet.dispose();
        if(args.length==1) ImageIO.write(proof,"png",new File(args[0]));
    }
}
