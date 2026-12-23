package tw.colin.shengjing;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.View;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import tw.colin.shengjing.ui.Pager;
import tw.colin.shengjing.ui.Segmented;

/** Android 8 and 10: every page and menu opens without reaching for something those versions don't have. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {26, 29}, qualifiers = "w390dp-h800dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class OldPhonesTest {
    @Test
    public void opens() throws Exception {
        Shadows.shadowOf(RuntimeEnvironment.getApplication()).grantPermissions("android.permission.READ_EXTERNAL_STORAGE");
        Rig r = new Rig().library(false);
        ActivityController<MainActivity> ctl = Robolectric.buildActivity(MainActivity.class).setup();
        MainActivity a = r.a = ctl.get();
        Rig.idle();
        r.play(r.songs.get(0), null).lyrics(Rig.sampleLyrics(), LyricsController.ST_FOUND);
        View root = a.getWindow().getDecorView();
        LibraryPage lib = (LibraryPage) Rig.get(a, "library");
        Object an = Rig.get(a, "analysis");
        for (int p = 0; p < 3; p++) {
            ((Pager) Rig.get(a, "pager")).setPage(p, false);
            Rig.call(a, "onTick");
            for (int m = 0; m < (p == 0 ? 3 : p == 2 ? 2 : 1); m++) {
                if (p == 0) ((Segmented) Rig.get(lib, "modes")).select(m, true);
                if (p == 2) ((Segmented) Rig.get(an, "tabs")).select(m, true);
                Rig.idle();
                Rig.layout(root);
                Bitmap b = Bitmap.createBitmap(root.getWidth(), root.getHeight(), Bitmap.Config.ARGB_8888);
                root.draw(new Canvas(b));
                Rig.save(b, "old" + android.os.Build.VERSION.SDK_INT + "_" + p + m);
            }
        }
        a.nowMenu();
        Rig.closeDialogs();
        Rig.call(a, "lyricsSettings");
        Rig.closeDialogs();
        Rig.call(lib, "songMenu", r.songs.get(4));
        Rig.closeDialogs();
        a.showSearchDialog();
        Rig.closeDialogs();
        ColorSettingsDialog.show(a);
        Rig.closeDialogs();
        a.onBackPressed();
        ctl.pause().stop().destroy();
    }
}
