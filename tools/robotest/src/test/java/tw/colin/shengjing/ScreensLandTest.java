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
public class ScreensLandTest {
    @Test
    @Config(sdk = 35, qualifiers = "w858dp-h390dp-land-xxhdpi")
    public void landscape() throws Exception {
        Rig r = Pages.ready("land_", 9, true);
        r.top = 24;
        r.bottom = 20;
        Pages.allPages(r, false);
        r.end();
    }
}
