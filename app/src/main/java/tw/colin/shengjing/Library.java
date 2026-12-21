package tw.colin.shengjing;

import android.content.ContentUris;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.provider.MediaStore;

import java.io.File;
import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/** Reads the device's music from MediaStore. */
public final class Library {
    public static final int SORT_TITLE = 0, SORT_ARTIST = 1, SORT_ADDED = 2, SORT_FOLDER = 3;

    private Library() {}

    @SuppressWarnings("deprecation")
    public static List<Song> scan(Context ctx) {
        List<Song> out = new ArrayList<Song>();
        Uri base = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI;
        String[] cols = {
                MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST,
                MediaStore.Audio.Media.ALBUM, MediaStore.Audio.Media.DATA, MediaStore.Audio.Media.MIME_TYPE,
                MediaStore.Audio.Media.DISPLAY_NAME, MediaStore.Audio.Media.DURATION,
                MediaStore.Audio.Media.DATE_ADDED, MediaStore.Audio.Media.SIZE,
        };
        // Music, plus untagged long audio that isn't a ringtone / alarm / notification sound
        String sel = MediaStore.Audio.Media.IS_MUSIC + " != 0 OR (" + MediaStore.Audio.Media.DURATION + " >= 30000 AND "
                + MediaStore.Audio.Media.IS_RINGTONE + " = 0 AND " + MediaStore.Audio.Media.IS_ALARM + " = 0 AND "
                + MediaStore.Audio.Media.IS_NOTIFICATION + " = 0)";
        Cursor c = null;
        try {
            c = ctx.getContentResolver().query(base, cols, sel, null, null);
            if (c == null) return out;
            while (c.moveToNext()) {
                long id = c.getLong(0);
                String path = c.getString(4);
                String folder = "";
                if (path != null) {
                    File parent = new File(path).getParentFile();
                    if (parent != null) folder = parent.getName();
                }
                out.add(new Song(id, ContentUris.withAppendedId(base, id), c.getString(1), c.getString(2),
                        c.getString(3), path, c.getString(5), c.getString(6), folder, c.getLong(7),
                        c.getLong(8), c.getLong(9)));
            }
        } catch (RuntimeException ignored) {
        } finally {
            if (c != null) c.close();
        }
        return out;
    }

    public static void sort(List<Song> list, final int mode) {
        final Collator col = Collator.getInstance(Locale.TRADITIONAL_CHINESE);
        col.setStrength(Collator.PRIMARY);
        Collections.sort(list, new Comparator<Song>() {
            @Override
            public int compare(Song a, Song b) {
                int r;
                switch (mode) {
                    case SORT_ARTIST:
                        r = col.compare(a.artist, b.artist);
                        if (r == 0) r = col.compare(a.album, b.album);
                        break;
                    case SORT_ADDED:
                        r = Long.compare(b.dateAdded, a.dateAdded);
                        break;
                    case SORT_FOLDER:
                        r = col.compare(a.folder, b.folder);
                        if (r == 0) r = col.compare(a.fileName, b.fileName);
                        break;
                    default:
                        r = 0;
                }
                if (r == 0) r = col.compare(a.title, b.title);
                return r;
            }
        });
    }

    public static boolean matches(Song s, String q) {
        if (q == null || q.isEmpty()) return true;
        String l = q.toLowerCase(Locale.ROOT);
        return s.title.toLowerCase(Locale.ROOT).contains(l) || s.artist.toLowerCase(Locale.ROOT).contains(l)
                || s.album.toLowerCase(Locale.ROOT).contains(l) || s.fileName.toLowerCase(Locale.ROOT).contains(l);
    }

    public static boolean canRead(Context ctx) {
        String perm = Build.VERSION.SDK_INT >= 33 ? "android.permission.READ_MEDIA_AUDIO"
                : "android.permission.READ_EXTERNAL_STORAGE";
        return ctx.checkSelfPermission(perm) == android.content.pm.PackageManager.PERMISSION_GRANTED;
    }
}
