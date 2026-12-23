package tw.colin.shengjing;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.net.Uri;
import android.view.View;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import tw.colin.shengjing.ui.Segmented;

/** 575 songs, like the real library: lists build quickly and the scroll handle gets you anywhere in them. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "w390dp-h858dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class BigLibraryTest {
    @Test
    public void handle() throws Exception {
        Rig r = new Rig().library(true);
        r.prefix = "big_";
        for (int i = 0; i < 560; i++) {
            Song s = new Song(1000 + i, Uri.parse("content://media/external/audio/media/" + (1000 + i)),
                    (char) ('A' + i * 26 / 560) + " song " + i, "Artist " + i % 90, "Album " + i % 230,
                    "/storage/emulated/0/Music/F" + i % 40 + "/" + i + ".flac", "audio/flac", i + ".flac", "F" + i % 40, 200000, i, 1000);
            s.albumId = 1000 + i % 230;
            s.folderPath = "/storage/emulated/0/Music/F" + i % 40;
            r.songs.add(s);
        }
        Library.sort(r.songs, Library.SORT_TITLE);
        r.start(true);
        r.page(0);
        LibraryPage lib = (LibraryPage) Rig.get(r.a, "library");
        long t = System.nanoTime();
        ((Segmented) Rig.get(lib, "modes")).select(2, true);
        System.out.println("all songs: " + (System.nanoTime() - t) / 1000000 + " ms");
        r.settle();
        android.widget.ListView list = (android.widget.ListView) Rig.get(lib, "list");
        // a flick shows the handle, dragging it to the middle lands near the middle
        r.swipe(180, 700, 185, 380, 120, false);
        View thumb = ((android.view.ViewGroup) list.getParent()).getChildAt(1);
        assertTrue("handle shows while scrolling", thumb.getAlpha() > 0.9f);
        int[] at = new int[2];
        list.getLocationInWindow(at);
        float y0 = at[1] / 3f + ((Float) Rig.call(thumb, "thumbTop")) / 3f + 20;
        r.swipe(382, y0, 378, y0 + 260, 300, false);
        assertEquals(0, r.pager.page());
        assertEquals(0, r.pager.getScrollX());
        int pos = list.getFirstVisiblePosition();
        assertTrue("jumped into the middle: " + pos, pos > 200 && pos < 450);
        r.insets(0);
        r.pass(16);
        Rig.save(Rig.draw(r.root), "big_handle");
        r.end();
    }
}
