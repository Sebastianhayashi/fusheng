package tw.colin.shengjing;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Path;
import android.graphics.drawable.AdaptiveIconDrawable;
import android.graphics.drawable.Drawable;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

/** The launcher icon in two shapes, the themed one, the status bar one at real size and enlarged, and every button icon. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class IconsTest {
    @Test
    public void draw() throws Exception {
        Context c = RuntimeEnvironment.getApplication();
        Bitmap b = Bitmap.createBitmap(1500, 1000, Bitmap.Config.ARGB_8888);
        Canvas g = new Canvas(b);
        g.drawColor(0xFF3A4660);
        AdaptiveIconDrawable d = (AdaptiveIconDrawable) c.getDrawable(R.mipmap.ic_launcher);
        for (int i = 0; i < 2; i++) {
            Path p = new Path();
            if (i == 0) p.addCircle(180, 180, 150, Path.Direction.CW);
            else p.addRoundRect(30, 30, 330, 330, 80, 80, Path.Direction.CW);
            g.save();
            g.translate(i * 350, 0);
            g.clipPath(p);
            int o = 75;       // the outer quarter of an adaptive icon is outside the mask
            for (Drawable l : new Drawable[]{d.getBackground(), d.getForeground()}) {
                l.setBounds(30 - o, 30 - o, 330 + o, 330 + o);
                l.draw(g);
            }
            g.restore();
        }
        Drawable m = d.getMonochrome();
        m.setBounds(725 - 75, 30 - 75, 1025 + 75, 330 + 75);
        m.draw(g);
        Drawable n = c.getDrawable(R.drawable.ic_notif);
        n.setBounds(1100, 60, 1172, 132);
        n.draw(g);
        n.setBounds(1200, 60, 1440, 300);
        n.draw(g);
        java.lang.reflect.Field[] fs = R.drawable.class.getFields();
        int x = 40, y = 420;
        for (java.lang.reflect.Field f : fs) {
            if (!f.getName().startsWith("ic_") || f.getName().startsWith("ic_launcher")) continue;
            Drawable i = c.getDrawable(f.getInt(null));
            i.setBounds(x, y, x + 110, y + 110);
            i.draw(g);
            x += 145;
            if (x > 1380) {
                x = 40;
                y += 145;
            }
        }
        Rig.save(b, "icons");
    }
}
