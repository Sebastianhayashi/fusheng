package tw.colin.shengjing;

import android.graphics.Bitmap;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import tw.colin.shengjing.ui.Segmented;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "w390dp-h858dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class ScreensTealTest {
    @Test
    public void themedNoCovers() throws Exception {
        Settings.get(RuntimeEnvironment.getApplication()).edit()
                .putInt(Settings.THEME_ACCENT, 0xFF2DD4BF).putInt(Settings.THEME_GRAPH, 0xFFFACC15).commit();
        Rig r = Pages.ready("teal_", 10, false);
        Pages.allPages(r, false);
        r.end();
    }
}
