package tw.colin.shengjing;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ScrollView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowDialog;

import tw.colin.shengjing.ui.Segmented;

/** Fingers and the back key: swipes, lyrics, the seek bar, the correlation strip, menus, and what survives a restart. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "w390dp-h858dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class TouchTest {
    private static View v(Object o, String field) throws Exception {
        return (View) Rig.get(o, field);
    }

    @Test
    public void swipesDontFight() throws Exception {
        Rig r = Pages.ready("t_", 0, true);
        r.page(1);
        NowPage now = (NowPage) Rig.get(r.a, "now");
        now.showLyrics(true, false);
        r.settle();
        // a slightly slanted sideways swipe that starts on the lyrics still turns the page
        r.swipe(300, 300, 110, 335, 160, true);
        r.pass(600);
        assertEquals("slanted swipe turns the page", 2, r.pager.page());
        assertFalse((Boolean) Rig.get(now.lyrics, "manual"));
        r.page(1);
        // up / down on the lyrics scrolls them, also when slanted, and the page stays
        float before = (Float) Rig.get(now.lyrics, "scrollY");
        r.swipe(200, 420, 225, 260, 200, false);
        assertTrue((Boolean) Rig.get(now.lyrics, "manual"));
        assertTrue((Float) Rig.get(now.lyrics, "scrollY") > before + 50);
        assertEquals(1, r.pager.page());
        assertEquals(r.pager.getWidth(), r.pager.getScrollX());
        r.tap(2, 2);
        // dragging the seek bar moves the seek bar only
        float[] c = r.centre(now.seek);
        r.swipe(c[0] - 90, c[1], c[0] + 100, c[1], 200, false);
        assertTrue("seek bar moved: " + now.seek.getProgress(), now.seek.getProgress() > 600);
        assertEquals(r.pager.getWidth(), r.pager.getScrollX());
        r.end();
    }

    @Test
    @Config(sdk = 35, qualifiers = "w360dp-h640dp-xxhdpi")
    public void stripScrollsOrSeeks() throws Exception {
        Rig r = Pages.ready("t_", 0, true);
        r.page(2);
        r.analysis();
        AnalysisPage an = (AnalysisPage) Rig.get(r.a, "analysis");
        ((Segmented) Rig.get(an, "tabs")).select(1, true);
        r.settle();
        ScrollView sc = (ScrollView) v(an, "fieldScroll");
        View strip = v(an, "strip");
        final float[] sought = {-1};
        ((tw.colin.shengjing.ui.CorrStripView) strip).setOnSeek(new tw.colin.shengjing.ui.CorrStripView.OnSeek() {
            @Override
            public void onSeek(float f) {
                sought[0] = f;
            }
        });
        sc.scrollTo(0, Math.max(0, strip.getTop() - sc.getHeight() / 3));
        r.settle();
        float[] c = r.centre(strip);
        int y0 = sc.getScrollY();
        r.swipe(c[0], c[1], c[0] + 6, c[1] + 90, 200, true);
        assertTrue("page scrolls when the drag starts on the strip", sc.getScrollY() < y0 - 60);
        assertEquals("and the song doesn't jump", -1, sought[0], 0);
        r.pass(1500);
        r.settle();
        c = r.centre(strip);
        r.tap(c[0], c[1]);
        assertEquals("a tap jumps", 0.5, sought[0], 0.02);
        r.swipe(c[0], c[1], c[0] + 80, c[1] + 4, 200, true);
        assertTrue("a sideways drag scrubs", sought[0] > 0.65);
        assertEquals("without turning the page", 2, r.pager.page());
        r.end();
    }

    @Test
    public void backKeyAndLibrary() throws Exception {
        Rig r = Pages.ready("t_", 0, true);
        LibraryPage lib = (LibraryPage) Rig.get(r.a, "library");
        r.page(0);
        // tap the first album's cover
        android.widget.ListView list = (android.widget.ListView) v(lib, "list");
        View cell = ((ViewGroup) list.getChildAt(0)).getChildAt(1);
        float[] c = r.centre(cell);
        r.tap(c[0], c[1]);
        r.settle();
        assertNotNull("album opens", lib.openKey());
        r.a.onBackPressed();
        assertNull("back closes the album", lib.openKey());
        EditText se = (EditText) v(lib, "search");
        se.requestFocus();
        se.setText("spiral");
        r.settle();
        r.a.onBackPressed();
        assertEquals("", se.getText().toString());
        assertFalse(se.hasFocus());
        r.a.onBackPressed();
        r.pass(600);
        assertEquals("then to 播放", 1, r.pager.page());
        NowPage now = (NowPage) Rig.get(r.a, "now");
        c = r.centre(v(now, "cover"));
        r.settle();
        r.tap(c[0], c[1]);
        r.pass(600);
        assertTrue("cover opens the lyrics", now.showingLyrics());
        r.a.onBackPressed();
        r.pass(600);
        assertFalse("back returns to the cover", now.showingLyrics());
        // tapping a song plays it and shows 播放
        r.page(0);
        ((Segmented) Rig.get(lib, "modes")).select(2, true);
        r.settle();
        c = r.centre(list.getChildAt(3));
        r.tap(c[0] - 60, c[1]);
        assertEquals(r.songs.get(2).id, r.svc.current().id);        // (no decoder here: a moment later it skips to the next)
        assertEquals(1, r.pager.page());
        r.end();
    }

    @Test
    public void menusWork() throws Exception {
        Rig r = Pages.ready("t_", 0, true);
        r.page(1);
        r.a.nowMenu();
        r.shotDialog("menu");
        android.app.Dialog d = ShadowDialog.getLatestDialog();
        ViewGroup content = (ViewGroup) ((ViewGroup) d.findViewById(android.R.id.content)).getChildAt(0);
        java.util.ArrayList<View> found = new java.util.ArrayList<View>();
        content.findViewsWithText(found, "提前 0.5 秒", View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
        found.get(0).performClick();
        found.get(0).performClick();
        assertEquals(1000, r.svc.lyrics().songOffset());
        found.clear();
        content.findViewsWithText(found, "顏色設定", View.FIND_VIEWS_WITH_TEXT);
        View row = found.get(0);
        while (!row.isClickable()) row = (View) row.getParent();
        row.performClick();
        r.pass(500);
        assertFalse("the menu closes", d.isShowing());
        assertTrue("and the colours open", ShadowDialog.getLatestDialog() != d && ShadowDialog.getLatestDialog().isShowing());
        Rig.closeDialogs();
        r.svc.lyrics().adjustOffset(0);
        r.end();
    }

    /** Settings written by 1.0.3 (same keys, same package) come up unchanged, and a colour change keeps the place. */
    @Test
    public void keepsSettingsAndPlace() throws Exception {
        android.app.Application app = org.robolectric.RuntimeEnvironment.getApplication();
        app.getSharedPreferences("settings", 0).edit().putInt("theme_accent", 0xFF2DD4BF).putInt("theme_graph", 0xFFFACC15)
                .putInt("lib_mode", 1).putInt("loop", 1).putBoolean("shuffle", true).putBoolean("gonio_norm", false)
                .putFloat("gonio_zoom", 4f).putFloat("volume", 0.6f).putInt("sort", 1).putBoolean("show_roma", false).commit();
        Rig r = Pages.ready("t_", 0, true);
        assertEquals(0xFF2DD4BF, tw.colin.shengjing.ui.Ui.ACCENT);
        assertEquals(0xFFFACC15, tw.colin.shengjing.ui.Ui.GRAPH);
        LibraryPage lib = (LibraryPage) Rig.get(r.a, "library");
        assertEquals(1, ((Segmented) Rig.get(lib, "modes")).selected());
        assertEquals(1, r.svc.loopMode());
        assertTrue(r.svc.shuffle());
        assertEquals(0.6f, r.svc.volume(), 0.001);
        AnalysisPage an = (AnalysisPage) Rig.get(r.a, "analysis");
        assertEquals("放大 4×", ((android.widget.TextView) v(an, "zoomBtn")).getText().toString());
        r.page(0);
        Rig.call(lib, "open", ((java.util.List<?>) Rig.get(lib, "groups")).get(2));
        String key = lib.openKey();
        r.ctl.recreate();
        r.bind();
        assertEquals("same page after a colour change", 0, r.pager.page());
        assertEquals("same folder open", key, ((LibraryPage) Rig.get(r.a, "library")).openKey());
        r.end();
    }

    /** After letting go of the seek bar the position must not jump back to the old place while the decoder catches up. */
    @Test
    public void seekDoesntFlashBack() throws Exception {
        tw.colin.shengjing.audio.AudioEngine e = new tw.colin.shengjing.audio.AudioEngine(
                org.robolectric.RuntimeEnvironment.getApplication(), new tw.colin.shengjing.audio.AudioEngine.Listener() {
            @Override
            public void onFormat(tw.colin.shengjing.audio.AudioEngine.Format f) {
            }

            @Override
            public void onEnded() {
            }

            @Override
            public void onError(String m) {
            }
        });
        e.open(android.net.Uri.parse("content://x/1"), 1000, false);
        e.seekTo(90000);
        assertEquals(90000, e.positionMs());
        e.close();
    }
}
