package tw.colin.shengjing;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.net.Uri;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import tw.colin.shengjing.ui.Segmented;

/** 全部歌曲 by file name and in album order. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "w390dp-h858dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class SortTest {
    private static long next = 1;

    static Song song(String title, String file, String album, long albumId, int track) {
        Song s = new Song(next, Uri.parse("content://media/external/audio/media/" + next), title, "x", album,
                "/storage/emulated/0/Music/" + file, "audio/flac", file, "Music", 200000, next, 1);
        next++;
        s.albumId = albumId;
        s.track = track;
        s.folderPath = "/storage/emulated/0/Music";
        return s;
    }

    static String titles(List<Song> l) {
        StringBuilder b = new StringBuilder();
        for (Song s : l) b.append(s.title).append(' ');
        return b.toString().trim();
    }

    @Test
    public void orders() {
        List<Song> l = new ArrayList<Song>();
        l.add(song("d2t1", "10.flac", "Vol. 2", 5, 2001));       // second disc, first track
        l.add(song("d1t2", "2.flac", "Vol. 2", 5, 1002));
        l.add(song("d1t10", "1.flac", "Vol. 2", 5, 1010));
        l.add(song("bonus", "zz.flac", "Vol. 2", 5, 0));         // no track number: after the numbered ones
        l.add(song("ten", "b.flac", "Vol. 10", 6, 1));
        l.add(song("bestB1", "c.flac", "Best", 9, 1));           // two different albums called Best
        l.add(song("bestA1", "d.flac", "Best", 8, 1));
        l.add(song("bestA2", "a.flac", "Best", 8, 2));
        l.add(song("loose2", "y 2.flac", "", -1, 0));            // no album: at the end
        l.add(song("loose1", "y 10.flac", "", -1, 0));
        String album = null, file = null;
        for (int seed = 0; seed < 10; seed++) {                  // the order before must not matter
            Collections.shuffle(l, new Random(seed));
            Library.sort(l, Library.SORT_ALBUM);
            if (album == null) album = titles(l);
            assertEquals(album, titles(l));
            Collections.shuffle(l, new Random(seed + 100));
            Library.sort(l, Library.SORT_FILE);
            if (file == null) file = titles(l);
            assertEquals(file, titles(l));
        }
        assertEquals("bestA1 bestA2 bestB1 d1t2 d1t10 d2t1 bonus ten loose1 loose2", album.replace("bestB1 bestA1 bestA2", "bestA1 bestA2 bestB1"));
        assertEquals("d1t10 d1t2 d2t1 bestA2 ten bestB1 bestA1 loose2 loose1 bonus", file);
        // the same order as walking through the albums page
        List<Song> walk = new ArrayList<Song>();
        for (Library.Group g : Library.byAlbum(l)) walk.addAll(g.songs);
        assertEquals(album, titles(walk));
        // and the folder page lists by file name in the same way
        assertEquals(file, titles(Library.byFolder(l).get(0).songs));
    }

    @Test
    public void inTheApp() throws Exception {
        Settings.get(RuntimeEnvironment.getApplication()).edit().putInt(Settings.LIB_MODE, 2).commit();
        Rig r = new Rig().library(true).start(true);
        r.prefix = "sort_";
        r.play(r.songs.get(4), Rig.art(3));
        LibraryPage lib = (LibraryPage) Rig.get(r.a, "library");
        ((Segmented) Rig.get(lib, "modes")).select(2, true);
        r.page(0);
        for (int mode : new int[]{Library.SORT_FILE, Library.SORT_ALBUM}) {
            r.svc.setSort(mode);
            assertEquals(mode, Settings.get(r.app).getInt(Settings.SORT, -1));                      // remembered
            assertEquals(mode == Library.SORT_FILE ? "依檔案名稱" : "依專輯順序", Rig.call(lib, "sortName"));
            r.page(0);
            r.covers();
            Rig.idle();
            List<Song> all = r.svc.library();
            r.shot(mode == Library.SORT_FILE ? "file" : "album");
            // the letters on the scroll handle go with the order on screen
            assertEquals(mode == Library.SORT_FILE ? NaturalOrder.mark(all.get(0).fileName) : NaturalOrder.mark(all.get(0).album), Rig.call(lib, "letter", 1));
            // tapping a song plays on in that order
            Rig.call(lib, "playShown", all.get(3));
            assertEquals(all, r.svc.queue());
            r.svc.next(true);
            assertEquals(all.get(4).id, r.svc.current().id);
            r.svc.prev();
            assertEquals(all.get(3).id, r.svc.current().id);
        }
        r.page(0);
        Rig.call(lib, "sortMenu");
        r.shotDialog("menu");
        Rig.closeDialogs();
        r.end();
    }
}
