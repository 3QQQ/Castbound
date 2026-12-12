import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;

/** Original 40-pixel mark for Castbound, enlarged without filtering for the project page. */
public final class CastboundIcon {
    private static final BufferedImage TILE = new BufferedImage(40,40,BufferedImage.TYPE_INT_RGB);
    private static final Graphics2D G = TILE.createGraphics();
    private static void bar(int x,int y,int width,int height,int rgb) {
        G.setColor(new Color(rgb));
        G.fillRect(x,y,width,height);
    }
    private static void spark(int x,int y,int rgb) {
        bar(x,y-1,1,3,rgb);
        bar(x-1,y,3,1,rgb);
        bar(x,y,1,1,0xfff3be);
    }

    public static void main(String[] args) throws Exception {
        int ink=0x101320, steel=0x617595, copper=0xe1612a, gold=0xffaa45;
        bar(0,0,40,40,ink);
        bar(1,1,38,38,0x24283a);
        bar(2,2,36,36,0x191c2a);
        // Open cast-metal ring. Each row is bounded by the two radii.
        for (int y=4;y<37;y++) for (int x=3;x<36;x++) {
            double r=Math.hypot(x-19.5,y-19.5);
            if (r<10.5 || r>16.25 || x>21 && Math.abs(y-19.5)<10.5) continue;
            int c = r>15.45 ? ink : r>14.4 ? 0x963323 : r<11.5 ? 0xffcd6b : y<13 ? gold : copper;
            if (x+y<17 && r<15.45) c=0xffe994;
            if (x<8 && r<14.4) c=0xf48130;
            if (y>30 && r>13.4) c=0xba3921;
            bar(x,y,1,1,c);
        }
        bar(17,5,7,1,0xffd573);
        bar(21,6,5,2,0xffbc4e);
        bar(22,8,5,2,gold);
        bar(22,10,5,2,copper);
        bar(23,12,3,2,0xfb8030);
        bar(24,13,1,3,0xffeb95);
        bar(24,17,1,1,0xffed99);
        bar(23,18,3,2,0xff8831);
        bar(24,18,1,2,0xffed99);
        // Broad-faced anvil, long horn, dark waist and two feet.
        bar(10,19,27,3,ink);
        bar(12,22,23,2,ink);
        bar(14,24,17,2,ink);
        bar(16,26,12,2,ink);
        bar(14,28,17,2,ink);
        bar(12,20,15,1,0xfff2be);
        bar(27,20,9,1,0xc7e5ef);
        bar(11,21,17,1,0x97acc9);
        bar(28,21,7,1,0x8598bb);
        bar(12,22,14,2,steel);
        bar(26,22,7,1,steel);
        bar(26,23,4,1,0x384263);
        bar(14,24,12,1,0x394562);
        bar(15,25,10,1,0x303854);
        bar(17,26,7,2,0x384665);
        bar(17,26,2,1,0x7184a3);
        bar(16,27,3,1,0x94b3ce);
        bar(15,28,12,1,steel);
        bar(22,28,5,1,0x40516f);
        bar(15,28,4,1,0xc2e1e5);
        bar(12,22,3,1,0xb8d0de);
        bar(18,20,10,1,0xffb957);
        bar(20,20,7,1,0xffeb99);
        bar(22,20,3,1,0xfffae0);
        bar(21,21,6,1,0xe97b34);
        bar(23,21,2,2,0xe35426);
        bar(20,21,1,1,0xffb642);
        bar(21,30,7,1,0xffbb47);
        bar(21,31,9,1,0xf18b30);
        bar(20,32,7,1,0xf48229);
        spark(31,13,0xffb637);
        spark(16,16,0xff8c29);
        bar(20,13,1,1,0xf87730);
        bar(28,16,1,1,0xff7a35);
        bar(33,9,1,1,0x8d462d);
        bar(35,16,1,1,0xffba56);
        bar(10,31,1,1,0xffdd6e);
        G.dispose();
        var output=new BufferedImage(400,400,BufferedImage.TYPE_INT_RGB);
        var draw=output.createGraphics();
        draw.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
        draw.drawImage(TILE,0,0,400,400,null);
        draw.dispose();
        ImageIO.write(output,"png",new File("src/main/resources/castbound.png"));
    }
}
