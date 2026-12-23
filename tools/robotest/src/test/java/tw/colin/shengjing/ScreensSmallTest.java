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
public class ScreensSmallTest {
    @Test
    @Config(sdk = 35, qualifiers = "w320dp-h568dp-xhdpi", fontScale = 1.3f)
    public void smallBigFont() throws Exception {
        Rig r = Pages.ready("small_", 10, true);
        r.top = 24;
        r.bottom = 48;
        Pages.allPages(r, true);
        r.end();
    }
}
