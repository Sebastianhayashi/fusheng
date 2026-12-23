package tw.colin.shengjing;

import android.graphics.Bitmap;

import tw.colin.shengjing.ui.Segmented;

/** Walks through every page, and optionally every menu and dialog, drawing each. */
final class Pages {
    static void allPages(Rig r, boolean menus) throws Exception {
        r.page(1);
        r.shot("play_cover");
        NowPage now = (NowPage) Rig.get(r.a, "now");
        now.showLyrics(true, false);
        r.shot("play_lyrics");
        now.showLyrics(false, false);
        r.page(0);
        LibraryPage lib = (LibraryPage) Rig.get(r.a, "library");
        Segmented modes = (Segmented) Rig.get(lib, "modes");
        r.shot("lib_albums");
        java.util.List<?> groups = (java.util.List<?>) Rig.get(lib, "groups");
        for (Object g : groups) if (((Library.Group) g).title.equals("spiral")) Rig.call(lib, "open", g);
        r.shot("lib_album_open");
        lib.back();
        modes.select(1, true);
        r.shot("lib_folders");
        Rig.call(lib, "open", ((java.util.List<?>) Rig.get(lib, "groups")).get(0));
        r.shot("lib_folder_open");
        lib.back();
        modes.select(2, true);
        r.shot("lib_songs");
        modes.select(0, true);
        android.widget.EditText se = (android.widget.EditText) Rig.get(lib, "search");
        se.setText("spiral");
        r.shot("lib_search");
        se.setText("zzz");
        r.shot("lib_search_none");
        se.setText("");
        r.page(2);
        r.analysis();
        r.shot("ana_spectrum");
        AnalysisPage an = (AnalysisPage) Rig.get(r.a, "analysis");
        ((Segmented) Rig.get(an, "tabs")).select(1, true);
        Rig.call(r.a, "onTick");
        r.shot("ana_field");
        ((android.widget.ScrollView) Rig.get(an, "fieldScroll")).scrollTo(0, 100000);
        r.shot("ana_field_end");
        if (!menus) return;
        Rig.call(an, "howToRead");
        r.shotDialog("sheet_help");
        Rig.closeDialogs();
        r.page(1);
        r.a.nowMenu();
        r.shotDialog("sheet_now");
        Rig.closeDialogs();
        Rig.call(r.a, "lyricsSettings");
        r.shotDialog("sheet_lyrics");
        Rig.closeDialogs();
        Rig.call(r.a, "chooseSource");
        r.shotDialog("sheet_source");
        Rig.closeDialogs();
        r.a.showSearchDialog();
        r.shotDialog("dialog_search");
        Rig.closeDialogs();
        ColorSettingsDialog.show(r.a);
        r.shotDialog("dialog_colors");
        Rig.closeDialogs();
        r.page(0);
        Rig.call(lib, "menu");
        r.shotDialog("sheet_library");
        Rig.closeDialogs();
        Rig.call(lib, "songMenu", r.songs.get(4));
        r.shotDialog("sheet_song");
        Rig.closeDialogs();
        TrackInfoDialog.show(r.a, r.songs.get(0));
        for (int i = 0; i < 40; i++) {
            Thread.sleep(30);
            Rig.idle();
            if (org.robolectric.shadows.ShadowDialog.getLatestDialog().isShowing()) break;
        }
        r.shotDialog("dialog_info");
        Rig.closeDialogs();
    }

    static Rig ready(String prefix, int song, boolean covers) throws Exception {
        Rig r = new Rig().library(covers);
        r.prefix = prefix;
        r.start(covers);
        Bitmap b = covers ? Rig.art((int) r.songs.get(song).albumId) : null;
        r.play(r.songs.get(song), b).lyrics(Rig.sampleLyrics(), LyricsController.ST_FOUND);
        r.at(35500);
        return r;
    }
}
