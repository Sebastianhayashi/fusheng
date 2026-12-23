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
public class ScreensStatesTest {
    @Test
    public void states() throws Exception {
        Rig r = new Rig().library(true);
        r.prefix = "s_";
        r.start(true);
        System.out.println("start page with nothing to play: " + r.pager.page());
        r.shot("first_start");
        r.page(1);
        r.shot("play_empty");
        r.page(2);
        r.shot("ana_empty");
        r.play(r.songs.get(10), Rig.art(5));
        r.page(1);
        r.lyrics(null, LyricsController.ST_NOT_FOUND);
        r.shot("play_nolyrics");
        ((NowPage) Rig.get(r.a, "now")).showLyrics(true, false);
        r.shot("lyrics_none");
        r.lyrics(null, LyricsController.ST_LOADING);
        r.shot("lyrics_loading");
        tw.colin.floatlyrics.core.Lyrics est = Rig.sampleLyrics();
        est.estimated = true;
        r.lyrics(est, LyricsController.ST_FOUND);
        r.at(23000);
        r.shot("lyrics_estimated");
        ((NowPage) Rig.get(r.a, "now")).showLyrics(false, false);
        r.lyrics(Rig.sampleLyrics(), LyricsController.ST_FOUND);
        Settings.get(r.app).edit().putInt(Settings.LOOP, 2).putBoolean(Settings.SHUFFLE, true).commit();
        r.at(23000);
        r.a.onPlayerChanged();
        r.shot("play_longline");
        // half way through a swipe
        r.pager.scrollTo(r.pager.getWidth() / 2, 0);
        Rig.call(r.a, "follow", 0.5f);
        r.insets(0);
        Rig.save(Rig.draw(r.root), "s_midswipe");
        r.page(0);
        r.insets(300);
        Rig.save(Rig.draw(r.root), "s_keyboard");
        r.end();
    }

    @Test
    public void noPermission() throws Exception {
        Rig r = new Rig();
        r.prefix = "s_";
        r.svc = org.robolectric.Robolectric.buildService(PlayerService.class).create().get();
        r.ctl = org.robolectric.Robolectric.buildActivity(MainActivity.class).setup();
        r.bind();
        r.page(0);
        r.shot("no_permission");
        r.end();
    }
}
