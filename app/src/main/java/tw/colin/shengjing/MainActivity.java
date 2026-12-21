package tw.colin.shengjing;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.Window;
import android.view.WindowInsets;
import android.widget.BaseAdapter;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.PopupMenu;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import tw.colin.floatlyrics.core.Candidate;
import tw.colin.floatlyrics.core.Lyrics;
import tw.colin.floatlyrics.core.LyricsRepository;
import tw.colin.floatlyrics.core.TextNorm;
import tw.colin.floatlyrics.core.TrackInfo;
import tw.colin.shengjing.analysis.CorrTimeline;
import tw.colin.shengjing.analysis.LiveAnalyzer;
import tw.colin.shengjing.analysis.StereoMath;
import tw.colin.shengjing.analysis.WholeSongAnalyzer;
import tw.colin.shengjing.meta.AudioFileInfo;
import tw.colin.shengjing.ui.CorrMeterView;
import tw.colin.shengjing.ui.CorrStripView;
import tw.colin.shengjing.ui.GoniometerView;
import tw.colin.shengjing.ui.LyricsView;
import tw.colin.shengjing.ui.Pager;
import tw.colin.shengjing.ui.Segmented;
import tw.colin.shengjing.ui.SpectrogramView;
import tw.colin.shengjing.ui.SpectrumView;
import tw.colin.shengjing.ui.Ui;

/** Three swipeable pages: 音樂庫, 播放 (cover, controls, lyrics), 分析 (phase, sample rate, spectrum). */
public final class MainActivity extends Activity implements PlayerService.UiListener {
    private static final int REQ_PERMS = 1;
    private static final String[] PAGE_NAMES = {"音樂庫", "播放", "分析"};

    private final Handler main = new Handler(Looper.getMainLooper());
    private PlayerService svc;
    private SharedPreferences prefs;
    private boolean resumed;

    private Pager pager;
    private final TextView[] tabs = new TextView[3];
    private View indicator;
    private LinearLayout miniBar;
    private TextView miniTitle, miniSub;
    private ImageButton miniPlay;

    // library
    private EditText search;
    private ListView list;
    private SongAdapter adapter;
    private TextView libCount, libEmpty;
    private TextView grantBtn;
    private final List<Song> shown = new ArrayList<Song>();

    // now playing
    private ImageView cover;
    private TextView title, artist, badge, posText, durText, loopBtn, shuffleBtn;
    private SeekBar seek, volume;
    private ImageButton playBtn;
    private boolean seeking;
    private TextView lyrTitleChip, lyrSource, lyrExtra;
    private LyricsView lyricsView;

    // analysis
    private Segmented phaseTabs, rateTabs;
    private GoniometerView gonio;
    private CorrMeterView meter;
    private TextView zoomBtn, dbL, dbR, stripStart, stripEnd, stripNote, wholeBtn, jumpBtn, howTo, howBody, specRange;
    private CheckBox normBox;
    private Ui.Stat sCorr, sSide, sBal, sMean, sMin, sNeg, rRate, rBits, rCh;
    private TextView rateNote;
    private CorrStripView strip;
    private SpectrumView spectrum;
    private SpectrogramView gram;
    private final float[] stripValues = new float[CorrTimeline.CELLS];
    private long lastSlow;
    private long lastSnapSeq = -1;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = Settings.get(this);
        Ui.applyTheme(prefs.getInt(Settings.THEME_ACCENT, 0), prefs.getInt(Settings.THEME_GRAPH, 0));
        Window w = getWindow();
        w.setStatusBarColor(Color.TRANSPARENT);
        w.setNavigationBarColor(Color.TRANSPARENT);
        if (Build.VERSION.SDK_INT >= 30) w.setDecorFitsSystemWindows(false);
        else w.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        setContentView(buildRoot());
        startService(new Intent(this, PlayerService.class));
        askPermissions();
    }

    private void askPermissions() {
        List<String> want = new ArrayList<String>();
        if (!Library.canRead(this))
            want.add(Build.VERSION.SDK_INT >= 33 ? "android.permission.READ_MEDIA_AUDIO" : "android.permission.READ_EXTERNAL_STORAGE");
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED)
            want.add("android.permission.POST_NOTIFICATIONS");
        if (!want.isEmpty()) requestPermissions(want.toArray(new String[0]), REQ_PERMS);
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] perms, int[] results) {
        if (svc != null) svc.loadLibrary(true);
        refreshLibrary();
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        attach();
        main.post(tick);
    }

    @Override
    protected void onPause() {
        resumed = false;
        main.removeCallbacks(tick);
        if (svc != null) svc.setUiActive(false);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        if (svc != null) svc.removeListener(this);
        super.onDestroy();
    }

    private void attach() {
        PlayerService s = PlayerService.get();
        if (s == null) {
            main.postDelayed(new Runnable() {
                @Override
                public void run() {
                    if (resumed) attach();
                }
            }, 50);
            return;
        }
        if (svc != s) {
            if (svc != null) svc.removeListener(this);
            svc = s;
            svc.addListener(this);
        }
        svc.setUiActive(true);
        svc.loadLibrary(false);
        volume.setProgress(Math.round(svc.volume() * 100));
        refreshLibrary();
        onPlayerChanged();
        onLyricsChanged();
        onWholeChanged();
    }

    // ================================================================== layout

    private int dp(float v) {
        return Ui.dp(this, v);
    }

    private View buildRoot() {
        final LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BG);
        root.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override
            public WindowInsets onApplyWindowInsets(View v, WindowInsets in) {
                int l, t, r, bt;
                if (Build.VERSION.SDK_INT >= 30) {
                    android.graphics.Insets s = in.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                    android.graphics.Insets ime = in.getInsets(WindowInsets.Type.ime());
                    l = s.left;
                    t = s.top;
                    r = s.right;
                    bt = Math.max(s.bottom, ime.bottom);
                } else {
                    l = in.getSystemWindowInsetLeft();
                    t = in.getSystemWindowInsetTop();
                    r = in.getSystemWindowInsetRight();
                    bt = in.getSystemWindowInsetBottom();
                }
                v.setPadding(l, t, r, bt);
                return in;
            }
        });
        pager = new Pager(this);
        pager.addView(buildLibraryPage());
        pager.addView(buildNowPage());
        pager.addView(buildAnalysisPage());
        pager.setOnPageChange(new Pager.OnPageChange() {
            @Override
            public void onPageChanged(int p) {
                updateTabs(p);
                if (p == 2 && svc != null) refreshAnalysisSlow(true);
            }

            @Override
            public void onScrolled(float pos) {
                moveIndicator(pos);
            }
        });
        root.addView(pager, Ui.lp(-1, 0, 1));
        root.addView(buildMiniBar(), Ui.lp(-1, -2));
        root.addView(buildTabBar(), Ui.lp(-1, -2));
        pager.post(new Runnable() {
            @Override
            public void run() {
                pager.setPage(1, false);
                updateTabs(1);
                moveIndicator(1);
            }
        });
        return root;
    }

    private View buildTabBar() {
        FrameLayout f = new FrameLayout(this);
        f.setBackgroundColor(Ui.PANEL);
        LinearLayout r = Ui.row(this);
        for (int i = 0; i < 3; i++) {
            final int idx = i;
            TextView t = Ui.text(this, PAGE_NAMES[i], 14, Ui.TEXT2);
            t.setGravity(Gravity.CENTER);
            t.setPadding(0, dp(14), 0, dp(14));
            t.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    pager.setPage(idx, true);
                }
            });
            tabs[i] = t;
            r.addView(t, Ui.lp(0, -2, 1));
        }
        f.addView(r, new FrameLayout.LayoutParams(-1, -2));
        indicator = new View(this);
        indicator.setBackground(Ui.round(Ui.ACCENT, dp(2)));
        f.addView(indicator, new FrameLayout.LayoutParams(dp(28), dp(3), Gravity.TOP | Gravity.START));
        View line = new View(this);
        line.setBackgroundColor(Ui.BORDER);
        f.addView(line, new FrameLayout.LayoutParams(-1, 1, Gravity.TOP));
        return f;
    }

    private void moveIndicator(float pos) {
        if (indicator == null || tabs[0].getWidth() == 0) return;
        float tw = tabs[0].getWidth();
        indicator.setTranslationX(pos * tw + (tw - indicator.getWidth()) / 2f);
    }

    private void updateTabs(int p) {
        for (int i = 0; i < 3; i++) {
            tabs[i].setTextColor(i == p ? Ui.TEXT : Ui.TEXT2);
            tabs[i].setTypeface(Typeface.create(Typeface.DEFAULT, i == p ? Typeface.BOLD : Typeface.NORMAL));
        }
        moveIndicator(p);
        updateMiniBar();
    }

    private View buildMiniBar() {
        miniBar = Ui.row(this);
        miniBar.setBackgroundColor(Ui.PANEL);
        miniBar.setPadding(dp(16), dp(8), dp(8), dp(8));
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        miniTitle = Ui.text(this, "", 14, Ui.TEXT);
        miniTitle.setSingleLine(true);
        miniTitle.setEllipsize(TextUtils.TruncateAt.END);
        miniSub = Ui.text(this, "", 12, Ui.TEXT2);
        miniSub.setSingleLine(true);
        miniSub.setEllipsize(TextUtils.TruncateAt.END);
        texts.addView(miniTitle);
        texts.addView(miniSub, Ui.margins(Ui.lp(-2, -2), 0, dp(3), 0, 0));
        miniBar.addView(texts, Ui.lp(0, -2, 1));
        miniPlay = iconButton(R.drawable.ic_play, 40, false);
        miniPlay.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (svc != null) svc.toggle();
            }
        });
        miniBar.addView(miniPlay, Ui.lp(dp(44), dp(44)));
        miniBar.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pager.setPage(1, true);
            }
        });
        miniBar.setVisibility(View.GONE);
        return miniBar;
    }

    private void updateMiniBar() {
        boolean show = svc != null && svc.current() != null && pager.page() != 1;
        miniBar.setVisibility(show ? View.VISIBLE : View.GONE);
    }

    private ImageButton iconButton(int res, int sizeDp, boolean filled) {
        ImageButton b = new ImageButton(this);
        b.setImageResource(res);
        b.setScaleType(ImageView.ScaleType.CENTER);
        b.setImageTintList(ColorStateList.valueOf(Ui.TEXT));
        if (filled) b.setBackground(Ui.ripple(Ui.round(Ui.ACCENT_DIM, dp(sizeDp / 2f)), dp(sizeDp / 2f)));
        else b.setBackground(Ui.ripple(Ui.round(0x00000000, dp(sizeDp / 2f)), dp(sizeDp / 2f)));
        return b;
    }

    private TextView pill(String s) {
        TextView t = Ui.text(this, s, 13, Ui.TEXT2);
        t.setBackground(Ui.ripple(Ui.round(Ui.CARD, dp(8), Ui.BORDER, 1), dp(8)));
        t.setPadding(dp(10), dp(6), dp(10), dp(6));
        t.setGravity(Gravity.CENTER);
        return t;
    }

    private SeekBar slider() {
        SeekBar s = new SeekBar(this);
        s.setProgressTintList(ColorStateList.valueOf(Ui.ACCENT));
        s.setProgressBackgroundTintList(ColorStateList.valueOf(0xFF4A4660));
        s.setThumbTintList(ColorStateList.valueOf(Ui.ACCENT));
        s.setSplitTrack(false);
        pager.addNoSwipe(s);
        return s;
    }

    // ------------------------------------------------------------------ page 1: library

    private static final int MODE_ALBUM = 0, MODE_FOLDER = 1, MODE_ALL = 2;
    private Segmented libModes;
    private LinearLayout groupBar;
    private TextView groupTitle, groupSub;
    private Library.Group openGroup;
    private List<Library.Group> groups = new ArrayList<Library.Group>();
    private List<Song> groupedFrom;
    private int groupedMode = -1;
    private final List<Object> items = new ArrayList<Object>();
    private int savedPos = -1, savedTop;
    private final android.util.LruCache<Long, Bitmap> art = new android.util.LruCache<Long, Bitmap>(120);
    private final java.util.Set<Long> artLoading = new java.util.HashSet<Long>();
    private final java.util.concurrent.ExecutorService artExec = java.util.concurrent.Executors.newFixedThreadPool(2);

    private View buildLibraryPage() {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(12), dp(12), dp(12), 0);
        LinearLayout card = Ui.card(this);
        card.setPadding(dp(12), dp(14), dp(6), dp(6));
        LinearLayout head = Ui.row(this);
        head.setPadding(dp(4), 0, 0, 0);
        head.addView(Ui.bold(this, "我的音樂", 18, Ui.TEXT));
        libCount = Ui.text(this, "", 13, Ui.TEXT2);
        head.addView(libCount, Ui.margins(Ui.lp(0, -2, 1), dp(10), 0, 0, 0));
        ImageButton more = iconButton(R.drawable.ic_more, 36, false);
        more.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                libraryMenu(v);
            }
        });
        head.addView(more, Ui.lp(dp(40), dp(40)));
        card.addView(head);
        search = new EditText(this);
        search.setHint("搜尋全部歌曲：歌名、歌手、專輯、檔名");
        search.setHintTextColor(Ui.TEXT3);
        search.setTextColor(Ui.TEXT);
        search.setTextSize(14);
        search.setSingleLine(true);
        search.setBackground(Ui.round(Ui.CARD, dp(10)));
        search.setPadding(dp(12), dp(9), dp(12), dp(9));
        search.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void onTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                refreshLibrary();
            }
        });
        card.addView(search, Ui.margins(Ui.lp(-1, -2), 0, dp(8), dp(6), 0));
        libModes = new Segmented(this, "專輯", "資料夾", "全部歌曲");
        libModes.select(prefs.getInt(Settings.LIB_MODE, MODE_ALBUM), false);
        libModes.setOnSelect(new Segmented.OnSelect() {
            @Override
            public void onSelect(int i) {
                prefs.edit().putInt(Settings.LIB_MODE, i).apply();
                openGroup = null;
                savedPos = -1;
                refreshLibrary();
                list.setSelection(0);
            }
        });
        card.addView(libModes, Ui.margins(Ui.lp(-1, -2), 0, dp(8), dp(6), dp(4)));

        groupBar = Ui.row(this);
        groupBar.setPadding(0, dp(4), 0, dp(4));
        TextView back = Ui.text(this, "‹", 26, Ui.TEXT);
        back.setPadding(dp(8), 0, dp(12), dp(2));
        LinearLayout gt = new LinearLayout(this);
        gt.setOrientation(LinearLayout.VERTICAL);
        groupTitle = Ui.bold(this, "", 15, Ui.TEXT);
        groupTitle.setSingleLine(true);
        groupTitle.setEllipsize(TextUtils.TruncateAt.END);
        groupSub = Ui.text(this, "", 12, Ui.TEXT2);
        groupSub.setSingleLine(true);
        groupSub.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        gt.addView(groupTitle);
        gt.addView(groupSub, Ui.margins(Ui.lp(-2, -2), 0, dp(3), 0, 0));
        groupBar.addView(back);
        groupBar.addView(gt, Ui.lp(0, -2, 1));
        TextView playAll = pill("播放全部");
        playAll.setTextColor(Ui.TEXT);
        playAll.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (svc != null && openGroup != null) {
                    svc.setShuffle(false);
                    svc.playList(openGroup.songs, 0);
                    pager.setPage(1, true);
                }
            }
        });
        groupBar.addView(playAll, Ui.margins(Ui.lp(-2, -2), 0, 0, dp(6), 0));
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                closeGroup();
            }
        });
        gt.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                closeGroup();
            }
        });
        groupBar.setVisibility(View.GONE);
        card.addView(groupBar, Ui.lp(-1, -2));

        FrameLayout listFrame = new FrameLayout(this);
        list = new ListView(this);
        list.setDivider(null);
        list.setSelector(new android.graphics.drawable.ColorDrawable(0));
        list.setFastScrollEnabled(true);
        list.setVerticalScrollBarEnabled(true);
        adapter = new SongAdapter();
        list.setAdapter(adapter);
        list.setOnItemClickListener(new android.widget.AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(android.widget.AdapterView<?> p, View v, int pos, long id) {
                if (svc == null || pos >= items.size()) return;
                Object o = items.get(pos);
                if (o instanceof Library.Group) {
                    savedPos = list.getFirstVisiblePosition();
                    View first = list.getChildAt(0);
                    savedTop = first == null ? 0 : first.getTop();
                    openGroup = (Library.Group) o;
                    refreshLibrary();
                    list.setSelection(0);
                    return;
                }
                svc.playList(new ArrayList<Song>(shown), shown.indexOf(o));
                pager.setPage(1, true);
            }
        });
        list.setOnItemLongClickListener(new android.widget.AdapterView.OnItemLongClickListener() {
            @Override
            public boolean onItemLongClick(android.widget.AdapterView<?> p, View v, int pos, long id) {
                if (svc == null || pos >= items.size()) return false;
                Object o = items.get(pos);
                if (o instanceof Song) songMenu(v, (Song) o);
                else groupMenu(v, (Library.Group) o);
                return true;
            }
        });
        listFrame.addView(list, new FrameLayout.LayoutParams(-1, -1));
        LinearLayout empty = new LinearLayout(this);
        empty.setOrientation(LinearLayout.VERTICAL);
        empty.setGravity(Gravity.CENTER);
        libEmpty = Ui.text(this, "", 14, Ui.TEXT2);
        libEmpty.setGravity(Gravity.CENTER);
        libEmpty.setLineSpacing(0, 1.3f);
        empty.addView(libEmpty);
        grantBtn = pill("允許讀取音樂");
        grantBtn.setTextColor(Ui.TEXT);
        grantBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                askPermissions();
                if (!shouldShowRequestPermissionRationale(Build.VERSION.SDK_INT >= 33
                        ? "android.permission.READ_MEDIA_AUDIO" : "android.permission.READ_EXTERNAL_STORAGE"))
                    openAppSettings();
            }
        });
        empty.addView(grantBtn, Ui.margins(Ui.lp(-2, -2), 0, dp(14), 0, 0));
        listFrame.addView(empty, new FrameLayout.LayoutParams(-1, -1));
        card.addView(listFrame, Ui.lp(-1, 0, 1));
        page.addView(card, Ui.margins(Ui.lp(-1, 0, 1), 0, 0, 0, dp(12)));
        return page;
    }

    private void songMenu(View anchor, final Song song) {
        PopupMenu m = new PopupMenu(this, anchor, Gravity.END);
        Menu menu = m.getMenu();
        menu.add(0, 1, 0, "歌曲資訊");
        menu.add(0, 2, 0, "播放這首");
        if (!song.album.isEmpty()) menu.add(0, 3, 0, "前往專輯");
        menu.add(0, 4, 0, "前往資料夾");
        m.setOnMenuItemClickListener(new PopupMenu.OnMenuItemClickListener() {
            @Override
            public boolean onMenuItemClick(MenuItem it) {
                switch (it.getItemId()) {
                    case 1: TrackInfoDialog.show(MainActivity.this, song); break;
                    case 2:
                        svc.playList(new ArrayList<Song>(shown), Math.max(0, shown.indexOf(song)));
                        pager.setPage(1, true);
                        break;
                    case 3: showGroupOf(song, MODE_ALBUM); break;
                    case 4: showGroupOf(song, MODE_FOLDER); break;
                }
                return true;
            }
        });
        m.show();
    }

    private void groupMenu(View anchor, final Library.Group g) {
        PopupMenu m = new PopupMenu(this, anchor, Gravity.END);
        m.getMenu().add(0, 1, 0, "播放全部");
        m.getMenu().add(0, 2, 0, "隨機播放");
        m.setOnMenuItemClickListener(new PopupMenu.OnMenuItemClickListener() {
            @Override
            public boolean onMenuItemClick(MenuItem it) {
                if (it.getItemId() == 1) {
                    svc.setShuffle(false);
                    svc.playList(g.songs, 0);
                } else svc.shuffleAll(g.songs);
                pager.setPage(1, true);
                return true;
            }
        });
        m.show();
    }

    /** Switch the library to the album / folder view with the group holding song open. */
    private void showGroupOf(Song song, int mode) {
        search.setText("");
        prefs.edit().putInt(Settings.LIB_MODE, mode).apply();
        libModes.select(mode, false);
        openGroup = null;
        savedPos = -1;
        refreshLibrary();
        for (Library.Group g : groups) {
            if (g.contains(song)) {
                openGroup = g;
                break;
            }
        }
        refreshLibrary();
        int i = shown.indexOf(song);
        list.setSelection(Math.max(0, i - 2));
        pager.setPage(0, true);
    }

    private void closeGroup() {
        if (openGroup == null) return;
        openGroup = null;
        refreshLibrary();
        if (savedPos >= 0) list.setSelectionFromTop(savedPos, savedTop);
    }

    private void openAppSettings() {
        try {
            startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + getPackageName())));
        } catch (Exception ignored) {
        }
    }

    private void libraryMenu(View anchor) {
        PopupMenu m = new PopupMenu(this, anchor);
        Menu menu = m.getMenu();
        menu.add(0, 1, 0, openGroup != null ? "隨機播放這個" + (libModes.selected() == MODE_FOLDER ? "資料夾" : "專輯") : "隨機播放全部");
        menu.add(0, 2, 0, "全部歌曲：依歌名排序");
        menu.add(0, 3, 0, "全部歌曲：依歌手排序");
        menu.add(0, 4, 0, "全部歌曲：依加入時間排序");
        menu.add(0, 6, 0, "重新掃描音樂");
        menu.add(0, 7, 0, "顏色設定…");
        m.setOnMenuItemClickListener(new PopupMenu.OnMenuItemClickListener() {
            @Override
            public boolean onMenuItemClick(MenuItem it) {
                if (svc == null) return true;
                switch (it.getItemId()) {
                    case 1:
                        svc.shuffleAll(openGroup != null || !shown.isEmpty() ? shown : svc.library());
                        pager.setPage(1, true);
                        break;
                    case 2: svc.setSort(Library.SORT_TITLE); break;
                    case 3: svc.setSort(Library.SORT_ARTIST); break;
                    case 4: svc.setSort(Library.SORT_ADDED); break;
                    case 6:
                        svc.loadLibrary(true);
                        toast("重新掃描中…");
                        break;
                    case 7:
                        ColorSettingsDialog.show(MainActivity.this);
                        break;
                }
                return true;
            }
        });
        m.show();
    }

    private void refreshLibrary() {
        shown.clear();
        items.clear();
        boolean canRead = Library.canRead(this);
        List<Song> all = svc == null ? new ArrayList<Song>() : svc.library();
        String q = search == null ? "" : search.getText().toString().trim();
        int mode = libModes.selected();
        boolean searching = !q.isEmpty();
        if (searching) {
            for (Song s : all) if (Library.matches(s, q)) shown.add(s);
            items.addAll(shown);
        } else if (mode == MODE_ALL) {
            shown.addAll(all);
            items.addAll(shown);
        } else {
            if (groupedFrom != all || groupedMode != mode) {
                groups = mode == MODE_FOLDER ? Library.byFolder(all) : Library.byAlbum(all);
                groupedFrom = all;
                groupedMode = mode;
                if (openGroup != null) {          // library rescanned: find the same group again
                    Library.Group again = null;
                    for (Library.Group g : groups) if (g.key.equals(openGroup.key)) again = g;
                    openGroup = again;
                }
            }
            if (openGroup != null) {
                shown.addAll(openGroup.songs);
                items.addAll(shown);
            } else {
                items.addAll(groups);
            }
        }
        boolean inGroup = !searching && mode != MODE_ALL && openGroup != null;
        groupBar.setVisibility(inGroup ? View.VISIBLE : View.GONE);
        libModes.setVisibility(searching ? View.GONE : View.VISIBLE);
        if (inGroup) {
            groupTitle.setText(openGroup.title);
            groupSub.setText(openGroup.subtitle);
        }
        adapter.notifyDataSetChanged();
        if (searching) libCount.setText(shown.size() + " / " + all.size() + " 首");
        else if (mode == MODE_ALBUM) libCount.setText(all.size() + " 首 · " + groups.size() + " 張專輯");
        else if (mode == MODE_FOLDER) libCount.setText(all.size() + " 首 · " + groups.size() + " 個資料夾");
        else libCount.setText(all.size() + " 首");
        View empty = (View) libEmpty.getParent();
        if (!canRead) {
            libEmpty.setText("需要讀取音樂的權限，才能列出手機裡的歌");
            grantBtn.setVisibility(View.VISIBLE);
            empty.setVisibility(View.VISIBLE);
        } else if (svc == null || !svc.libraryLoaded()) {
            libEmpty.setText("正在掃描音樂…");
            grantBtn.setVisibility(View.GONE);
            empty.setVisibility(View.VISIBLE);
        } else if (items.isEmpty()) {
            libEmpty.setText(all.isEmpty() ? "手機裡沒有找到音樂檔" : "沒有符合的歌曲");
            grantBtn.setVisibility(View.GONE);
            empty.setVisibility(View.VISIBLE);
        } else {
            empty.setVisibility(View.GONE);
        }
    }

    /** Album / folder cover: the first song's picture, loaded in the background. */
    private void bindArt(final ImageView iv, final Library.Group g) {
        final Song s = g.songs.get(0);
        final long key = s.id;
        iv.setTag(key);
        Bitmap b = art.get(key);
        if (b != null) {
            iv.setImageBitmap(b);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            return;
        }
        iv.setImageResource(R.drawable.ic_note_small);
        iv.setScaleType(ImageView.ScaleType.CENTER);
        if (Build.VERSION.SDK_INT < 29 || artLoading.contains(key)) return;
        artLoading.add(key);
        artExec.execute(new Runnable() {
            @Override
            public void run() {
                Bitmap bm = null;
                try {
                    bm = getContentResolver().loadThumbnail(s.uri, new android.util.Size(dp(52), dp(52)), null);
                } catch (Exception ignored) {
                }
                final Bitmap res = bm;
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        artLoading.remove(key);
                        if (res == null) return;
                        art.put(key, res);
                        if (Long.valueOf(key).equals(iv.getTag())) {
                            iv.setImageBitmap(res);
                            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                        }
                    }
                });
            }
        });
    }

    private final class SongAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return items.size();
        }

        @Override
        public Object getItem(int i) {
            return items.get(i);
        }

        @Override
        public long getItemId(int i) {
            return i;
        }

        @Override
        public int getViewTypeCount() {
            return 2;
        }

        @Override
        public int getItemViewType(int i) {
            return items.get(i) instanceof Library.Group ? 1 : 0;
        }

        @Override
        public View getView(int i, View v, ViewGroup parent) {
            Object o = items.get(i);
            Song cur = svc == null ? null : svc.current();
            if (o instanceof Library.Group) return groupRow((Library.Group) o, v, cur);
            LinearLayout row;
            if (v == null) {
                row = new LinearLayout(MainActivity.this);
                row.setOrientation(LinearLayout.VERTICAL);
                row.setPadding(dp(12), dp(11), dp(12), dp(11));
                TextView t1 = Ui.text(MainActivity.this, "", 15, Ui.TEXT);
                t1.setMaxLines(2);
                t1.setEllipsize(TextUtils.TruncateAt.END);
                TextView t2 = Ui.text(MainActivity.this, "", 12.5f, Ui.TEXT2);
                t2.setSingleLine(true);
                t2.setEllipsize(TextUtils.TruncateAt.END);
                row.addView(t1);
                row.addView(t2, Ui.margins(Ui.lp(-2, -2), 0, dp(5), 0, 0));
                row.setLayoutParams(new AbsListLp());
                row.setTag(new TextView[]{t1, t2});
            } else {
                row = (LinearLayout) v;
            }
            TextView[] tv = (TextView[]) row.getTag();
            Song s = (Song) o;
            boolean album = openGroup != null && libModes.selected() == MODE_ALBUM && search.getText().length() == 0;
            tv[0].setText(album && s.track % 1000 > 0 ? (s.track % 1000) + ".  " + s.title : s.title);
            tv[1].setText(album ? (s.artist.isEmpty() ? s.fileName : s.artist) + " · " + Ui.time(s.durationMs) : s.subtitle());
            boolean on = cur != null && cur.id == s.id;
            row.setBackground(on ? Ui.round(Ui.SEL_BG, dp(10), Ui.SEL_BORDER, dp(1)) : null);
            tv[0].setTextColor(on ? Ui.ACCENT_LIGHT : Ui.TEXT);
            return row;
        }

        private View groupRow(Library.Group g, View v, Song cur) {
            LinearLayout row;
            if (v == null) {
                row = Ui.row(MainActivity.this);
                row.setPadding(dp(8), dp(8), dp(12), dp(8));
                ImageView iv = new ImageView(MainActivity.this);
                iv.setBackground(Ui.round(Ui.CARD_HI, dp(8)));
                iv.setOutlineProvider(new ViewOutlineProvider() {
                    @Override
                    public void getOutline(View view, Outline o) {
                        o.setRoundRect(0, 0, view.getWidth(), view.getHeight(), dp(8));
                    }
                });
                iv.setClipToOutline(true);
                row.addView(iv, Ui.lp(dp(52), dp(52)));
                LinearLayout texts = new LinearLayout(MainActivity.this);
                texts.setOrientation(LinearLayout.VERTICAL);
                TextView t1 = Ui.text(MainActivity.this, "", 15, Ui.TEXT);
                t1.setMaxLines(2);
                t1.setEllipsize(TextUtils.TruncateAt.END);
                TextView t2 = Ui.text(MainActivity.this, "", 12.5f, Ui.TEXT2);
                t2.setSingleLine(true);
                t2.setEllipsize(TextUtils.TruncateAt.MIDDLE);
                texts.addView(t1);
                texts.addView(t2, Ui.margins(Ui.lp(-2, -2), 0, dp(5), 0, 0));
                row.addView(texts, Ui.margins(Ui.lp(0, -2, 1), dp(12), 0, 0, 0));
                TextView chev = Ui.text(MainActivity.this, "›", 22, Ui.TEXT3);
                row.addView(chev, Ui.margins(Ui.lp(-2, -2), dp(8), 0, 0, 0));
                row.setLayoutParams(new AbsListLp());
                row.setTag(new Object[]{iv, t1, t2});
            } else {
                row = (LinearLayout) v;
            }
            Object[] tag = (Object[]) row.getTag();
            ((TextView) tag[1]).setText(g.title);
            ((TextView) tag[2]).setText(g.subtitle);
            bindArt((ImageView) tag[0], g);
            boolean on = g.contains(cur);
            row.setBackground(on ? Ui.round(Ui.SEL_BG, dp(10), Ui.SEL_BORDER, dp(1)) : null);
            ((TextView) tag[1]).setTextColor(on ? Ui.ACCENT_LIGHT : Ui.TEXT);
            return row;
        }
    }

    private static final class AbsListLp extends android.widget.AbsListView.LayoutParams {
        AbsListLp() {
            super(-1, -2);
        }
    }

    // ------------------------------------------------------------------ page 2: now playing

    private View buildNowPage() {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(12), dp(12), dp(12), dp(12));

        LinearLayout top = Ui.card(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        cover = new ImageView(this);
        cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
        cover.setBackground(Ui.round(Ui.CARD_HI, dp(10)));
        cover.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View v, Outline o) {
                o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), dp(10));
            }
        });
        cover.setClipToOutline(true);
        top.addView(cover, Ui.lp(dp(84), dp(84)));
        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);
        title = Ui.bold(this, "還沒選歌", 20, Ui.TEXT);
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        artist = Ui.text(this, "到「音樂庫」點一首歌開始播放", 14, Ui.TEXT2);
        artist.setMaxLines(1);
        artist.setEllipsize(TextUtils.TruncateAt.END);
        badge = Ui.text(this, "", 12, Ui.ACCENT_PALE);
        badge.setBackground(Ui.round(0x00000000, dp(6), Ui.SEL_BORDER, dp(1)));
        badge.setPadding(dp(8), dp(4), dp(8), dp(4));
        info.addView(title);
        info.addView(artist, Ui.margins(Ui.lp(-2, -2), 0, dp(6), 0, 0));
        info.addView(badge, Ui.margins(Ui.lp(-2, -2), 0, dp(8), 0, 0));
        top.addView(info, Ui.margins(Ui.lp(0, -2, 1), dp(14), 0, 0, 0));
        ImageButton infoBtn = iconButton(R.drawable.ic_info, 40, false);
        infoBtn.setImageTintList(ColorStateList.valueOf(Ui.TEXT2));
        View.OnClickListener openInfo = new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (svc != null && svc.current() != null) TrackInfoDialog.show(MainActivity.this, svc.current());
            }
        };
        infoBtn.setOnClickListener(openInfo);
        cover.setOnClickListener(openInfo);
        info.setOnClickListener(openInfo);
        top.addView(infoBtn, Ui.margins(Ui.lp(dp(44), dp(44)), dp(4), 0, 0, 0));
        page.addView(top, Ui.lp(-1, -2));

        LinearLayout ctl = Ui.card(this);
        ctl.setPadding(dp(8), dp(10), dp(8), dp(10));
        seek = slider();
        seek.setMax(1000);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar s, int p, boolean user) {
                if (user && svc != null) posText.setText(Ui.time(svc.duration() * p / 1000));
            }

            @Override
            public void onStartTrackingTouch(SeekBar s) {
                seeking = true;
            }

            @Override
            public void onStopTrackingTouch(SeekBar s) {
                seeking = false;
                if (svc != null) svc.seekTo(svc.duration() * s.getProgress() / 1000);
            }
        });
        ctl.addView(seek, Ui.lp(-1, dp(32)));
        LinearLayout times = Ui.row(this);
        times.setPadding(dp(14), 0, dp(14), 0);
        posText = Ui.text(this, "0:00", 12, Ui.TEXT2);
        durText = Ui.text(this, "0:00", 12, Ui.TEXT2);
        durText.setGravity(Gravity.END);
        times.addView(posText, Ui.lp(0, -2, 1));
        times.addView(durText, Ui.lp(0, -2, 1));
        ctl.addView(times);
        LinearLayout buttons = Ui.row(this);
        buttons.setGravity(Gravity.CENTER);
        loopBtn = Ui.text(this, "循環關", 13, Ui.TEXT2);
        loopBtn.setGravity(Gravity.CENTER);
        loopBtn.setPadding(dp(4), dp(10), dp(4), dp(10));
        loopBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (svc != null) svc.cycleLoop();
            }
        });
        ImageButton prev = iconButton(R.drawable.ic_prev, 48, false);
        prev.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (svc != null) svc.prev();
            }
        });
        playBtn = iconButton(R.drawable.ic_play, 58, true);
        playBtn.setBackground(Ui.ripple(Ui.round(Ui.ACCENT, dp(29)), dp(29)));
        playBtn.setImageTintList(ColorStateList.valueOf(Ui.onColor(Ui.ACCENT)));
        playBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (svc != null) svc.toggle();
            }
        });
        ImageButton next = iconButton(R.drawable.ic_next, 48, false);
        next.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (svc != null) svc.next(true);
            }
        });
        shuffleBtn = Ui.text(this, "隨機關", 13, Ui.TEXT2);
        shuffleBtn.setGravity(Gravity.CENTER);
        shuffleBtn.setPadding(dp(4), dp(10), dp(4), dp(10));
        shuffleBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (svc != null) svc.setShuffle(!svc.shuffle());
            }
        });
        buttons.addView(loopBtn, Ui.lp(0, -2, 1));
        buttons.addView(prev, Ui.lp(dp(52), dp(52)));
        buttons.addView(playBtn, Ui.margins(Ui.lp(dp(58), dp(58)), dp(14), 0, dp(14), 0));
        buttons.addView(next, Ui.lp(dp(52), dp(52)));
        buttons.addView(shuffleBtn, Ui.lp(0, -2, 1));
        ctl.addView(buttons, Ui.margins(Ui.lp(-1, -2), 0, dp(4), 0, 0));
        LinearLayout vol = Ui.row(this);
        vol.setPadding(dp(14), 0, dp(4), 0);
        vol.addView(Ui.text(this, "音量", 12, Ui.TEXT2));
        volume = slider();
        volume.setMax(100);
        volume.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar s, int p, boolean user) {
                if (user && svc != null) svc.setVolume(p / 100f);
            }

            @Override
            public void onStartTrackingTouch(SeekBar s) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar s) {
            }
        });
        vol.addView(volume, Ui.lp(0, dp(32), 1));
        ctl.addView(vol, Ui.margins(Ui.lp(-1, -2), 0, dp(2), 0, 0));
        page.addView(ctl, Ui.margins(Ui.lp(-1, -2), 0, dp(10), 0, 0));

        LinearLayout lyr = Ui.card(this);
        lyr.setPadding(dp(14), dp(12), dp(6), dp(6));
        LinearLayout lh = Ui.row(this);
        lh.addView(Ui.bold(this, "隨聲歌詞", 16, Ui.TEXT), Ui.lp(0, -2, 1));
        lyrTitleChip = pill("逐句同步");
        lyrTitleChip.setTextSize(12);
        lyrTitleChip.setVisibility(View.GONE);
        lh.addView(lyrTitleChip);
        ImageButton lm = iconButton(R.drawable.ic_more, 36, false);
        lm.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                lyricsMenu(v);
            }
        });
        lh.addView(lm, Ui.margins(Ui.lp(dp(40), dp(40)), dp(4), 0, 0, 0));
        lyr.addView(lh);
        lyrSource = Ui.text(this, "", 12, Ui.TEXT2);
        lyrSource.setSingleLine(true);
        lyrSource.setEllipsize(TextUtils.TruncateAt.END);
        lyrExtra = Ui.text(this, "", 11, Ui.TEXT3);
        lyrExtra.setMaxLines(2);
        lyrExtra.setEllipsize(TextUtils.TruncateAt.END);
        lyr.addView(lyrSource, Ui.margins(Ui.lp(-1, -2), 0, dp(2), dp(8), 0));
        lyr.addView(lyrExtra, Ui.margins(Ui.lp(-1, -2), 0, dp(3), dp(8), 0));
        lyricsView = new LyricsView(this);
        lyricsView.setPadding(dp(4), 0, dp(12), 0);
        lyricsView.setOnLineTap(new LyricsView.OnLineTap() {
            @Override
            public void onLineTap(long t) {
                if (svc == null) return;
                svc.seekTo(Math.max(0, t - svc.lyrics().songOffset()));
            }
        });
        lyr.addView(lyricsView, Ui.margins(Ui.lp(-1, 0, 1), 0, dp(6), 0, 0));
        page.addView(lyr, Ui.margins(Ui.lp(-1, 0, 1), 0, dp(10), 0, 0));
        return page;
    }

    private void lyricsMenu(View anchor) {
        if (svc == null) return;
        final LyricsController lc = svc.lyrics();
        PopupMenu m = new PopupMenu(this, anchor);
        Menu menu = m.getMenu();
        menu.add(0, 1, 0, "歌詞提前 0.5 秒");
        menu.add(0, 2, 0, "歌詞延後 0.5 秒");
        if (lc.songOffset() != 0) menu.add(0, 3, 0, "重設本曲時間偏移（" + LyricsController.formatOffset(lc.songOffset()) + "）");
        menu.add(0, 4, 0, "手動搜尋歌詞…");
        menu.add(0, 5, 0, "重新自動搜尋");
        if (lc.sourceLine().contains("本機")) menu.add(0, 6, 0, "這次改用網路歌詞");
        if (lc.lyrics() != null && lc.lyrics().foreign) menu.add(0, 7, 0, "重新翻譯");
        menu.add(0, 10, 0, "顯示翻譯").setCheckable(true).setChecked(prefs.getBoolean(Settings.SHOW_TRANS, true));
        menu.add(0, 11, 0, "顯示羅馬音").setCheckable(true).setChecked(prefs.getBoolean(Settings.SHOW_ROMA, true));
        menu.add(0, 12, 0, "逐字填色").setCheckable(true).setChecked(prefs.getBoolean(Settings.WORD_SYNC, true));
        menu.add(0, 13, 0, "外語歌自動翻譯（Google）").setCheckable(true)
                .setChecked(!"off".equals(prefs.getString(Settings.MT_MODE, "google")));
        menu.add(0, 14, 0, "簡體轉繁體").setCheckable(true).setChecked(prefs.getBoolean(Settings.S2T, true));
        menu.add(0, 15, 0, "優先用檔案內的歌詞").setCheckable(true).setChecked(prefs.getBoolean(Settings.LOCAL_FIRST, true));
        menu.add(0, 16, 0, "優先的歌詞來源…");
        menu.add(0, 18, 0, "顏色設定…");
        if (Build.VERSION.SDK_INT >= 30 && !Environment.isExternalStorageManager())
            menu.add(0, 17, 0, "允許讀取同資料夾的 .lrc 檔…");
        m.setOnMenuItemClickListener(new PopupMenu.OnMenuItemClickListener() {
            @Override
            public boolean onMenuItemClick(MenuItem it) {
                switch (it.getItemId()) {
                    case 1: lc.adjustOffset(500); toast("本曲歌詞" + LyricsController.formatOffset(lc.songOffset())); break;
                    case 2: lc.adjustOffset(-500); toast("本曲歌詞" + LyricsController.formatOffset(lc.songOffset())); break;
                    case 3: lc.adjustOffset(0); break;
                    case 4: showSearchDialog(); break;
                    case 5: lc.research(); break;
                    case 6: lc.searchOnlineInstead(); break;
                    case 7: lc.retranslate(); break;
                    case 10: toggle(Settings.SHOW_TRANS, true); onLyricsChanged(); break;
                    case 11: toggle(Settings.SHOW_ROMA, true); onLyricsChanged(); break;
                    case 12: toggle(Settings.WORD_SYNC, true); lc.settingsChanged(); break;
                    case 13:
                        prefs.edit().putString(Settings.MT_MODE, "off".equals(prefs.getString(Settings.MT_MODE, "google")) ? "google" : "off").apply();
                        lc.settingsChanged();
                        break;
                    case 14: toggle(Settings.S2T, true); lc.settingsChanged(); break;
                    case 15: toggle(Settings.LOCAL_FIRST, true); lc.settingsChanged(); break;
                    case 16: chooseSource(); break;
                    case 17: askAllFiles(); break;
                    case 18: ColorSettingsDialog.show(MainActivity.this); break;
                }
                return true;
            }
        });
        m.show();
    }

    private void toggle(String key, boolean def) {
        prefs.edit().putBoolean(key, !prefs.getBoolean(key, def)).apply();
    }

    private void chooseSource() {
        final String[] ids = {"netease", "qq", "kugou", "lrclib"};
        String[] names = {"網易雲音樂", "QQ音樂", "酷狗音樂", "LRCLIB"};
        String cur = prefs.getString(Settings.SOURCE_FIRST, "netease");
        int sel = 0;
        for (int i = 0; i < ids.length; i++) if (ids[i].equals(cur)) sel = i;
        new AlertDialog.Builder(this)
                .setTitle("先找哪個來源（找不到會換下一個）")
                .setSingleChoiceItems(names, sel, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        prefs.edit().putString(Settings.SOURCE_FIRST, ids[which]).apply();
                        d.dismiss();
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void askAllFiles() {
        new AlertDialog.Builder(this)
                .setTitle("讀取 .lrc 歌詞檔")
                .setMessage("Android 只讓 App 讀音樂檔本身。要讀和歌曲放在一起的 .lrc 檔，需要在系統設定開啟「所有檔案存取權」。不開也可以，會用檔案內嵌的歌詞或上網找。")
                .setPositiveButton("前往設定", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        try {
                            startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                                    Uri.parse("package:" + getPackageName())));
                        } catch (Exception e) {
                            openAppSettings();
                        }
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void showSearchDialog() {
        if (svc == null || svc.lyrics().track() == null) {
            toast("先播放一首歌");
            return;
        }
        TrackInfo t = svc.lyrics().track();
        final EditText et = new EditText(this);
        et.setText(t.artist.isEmpty() ? t.title : t.title + " " + t.artist);
        et.setSelectAllOnFocus(true);
        et.setInputType(InputType.TYPE_CLASS_TEXT);
        FrameLayout f = new FrameLayout(this);
        f.setPadding(dp(20), dp(8), dp(20), 0);
        f.addView(et);
        new AlertDialog.Builder(this)
                .setTitle("搜尋歌詞")
                .setView(f)
                .setPositiveButton("搜尋", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        runSearch(et.getText().toString().trim());
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void runSearch(String q) {
        if (q.isEmpty() || svc == null) return;
        final AlertDialog progress = new AlertDialog.Builder(this).setMessage("搜尋中…").setCancelable(true).show();
        svc.lyrics().search(q, new LyricsRepository.ListCallback() {
            @Override
            public void onResult(final List<Candidate> list, String error) {
                if (isFinishing() || isDestroyed()) return;
                progress.dismiss();
                if (list.isEmpty()) {
                    toast(error != null ? error : "沒有找到結果，換個關鍵字試試");
                    return;
                }
                int n = Math.min(list.size(), 20);
                String[] items = new String[n];
                for (int i = 0; i < n; i++) {
                    Candidate c = list.get(i);
                    StringBuilder sb = new StringBuilder(c.title);
                    if (!c.artist.isEmpty()) sb.append(" — ").append(c.artist);
                    sb.append("\n");
                    if (!c.album.isEmpty()) sb.append(c.album).append(" · ");
                    sb.append(TextNorm.formatDuration(c.durationMs)).append(" · ").append(LyricsController.sourceName(c.source));
                    if (c.durationMatch) sb.append(" · 長度相符");
                    if (c.instrumental) sb.append(" · 純音樂");
                    else if (c.synced == null && c.plain != null) sb.append(" · 沒有時間軸");
                    items[i] = sb.toString();
                }
                new AlertDialog.Builder(MainActivity.this)
                        .setTitle("選擇正確的歌曲")
                        .setItems(items, new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface d, int which) {
                                if (svc != null) svc.lyrics().select(list.get(which));
                            }
                        })
                        .setNegativeButton("取消", null)
                        .show();
            }
        });
    }

    // ------------------------------------------------------------------ page 3: analysis

    private View buildAnalysisPage() {
        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(12), dp(12), dp(12), dp(12));
        sv.addView(col);

        // --- phase
        LinearLayout ph = Ui.card(this);
        ph.addView(Ui.header(this, "聲場與相位分析", Ui.text(this, "動態分布", 12, Ui.TEXT2)));
        phaseTabs = new Segmented(this, "即時", "整首抽樣分析");
        phaseTabs.setSelectedColor(Ui.GRAPH_DIM);
        phaseTabs.setOnSelect(new Segmented.OnSelect() {
            @Override
            public void onSelect(int i) {
                if (i == 1 && svc != null && svc.wholeResult() == null && !svc.wholeRunning()) svc.startWholeAnalysis();
                refreshAnalysisSlow(true);
                onWholeChanged();
            }
        });
        ph.addView(phaseTabs, Ui.margins(Ui.lp(-1, -2), 0, dp(10), 0, 0));
        LinearLayout plot = Ui.row(this);
        gonio = new GoniometerView(this);
        meter = new CorrMeterView(this);
        plot.addView(gonio, Ui.lp(0, -1, 1));
        plot.addView(meter, Ui.margins(Ui.lp(dp(34), -1), dp(6), 0, 0, 0));
        ph.addView(plot, Ui.margins(Ui.lp(-1, dp(290)), 0, dp(10), 0, 0));
        LinearLayout opts = Ui.row(this);
        opts.addView(Ui.text(this, "圖形放大", 12, Ui.TEXT2));
        zoomBtn = pill("2×");
        zoomBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                float z = prefs.getFloat(Settings.GONIO_ZOOM, 2f);
                z = z >= 4 ? 1 : z * 2;
                prefs.edit().putFloat(Settings.GONIO_ZOOM, z).apply();
                applyGonioOptions();
            }
        });
        opts.addView(zoomBtn, Ui.margins(Ui.lp(-2, -2), dp(8), 0, 0, 0));
        opts.addView(Ui.space(this, 0, 0), Ui.lp(0, 1, 1));
        normBox = new CheckBox(this);
        normBox.setText("標準化");
        normBox.setTextColor(Ui.TEXT2);
        normBox.setTextSize(13);
        normBox.setButtonTintList(ColorStateList.valueOf(Ui.GRAPH));
        normBox.setChecked(prefs.getBoolean(Settings.GONIO_NORM, true));
        normBox.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(android.widget.CompoundButton b, boolean on) {
                prefs.edit().putBoolean(Settings.GONIO_NORM, on).apply();
                applyGonioOptions();
            }
        });
        opts.addView(normBox);
        ph.addView(opts, Ui.margins(Ui.lp(-1, -2), 0, dp(8), 0, 0));
        ph.addView(Ui.text(this, "立體聲相位分布", 12, Ui.TEXT2), Ui.margins(Ui.lp(-2, -2), 0, dp(4), 0, 0));
        sCorr = new Ui.Stat(this, "左右相關度");
        sSide = new Ui.Stat(this, "側向能量占比");
        sBal = new Ui.Stat(this, "左右能量平衡");
        ph.addView(Ui.statRow(this, sCorr, sSide, sBal), Ui.margins(Ui.lp(-1, -2), 0, dp(8), 0, 0));
        LinearLayout dbRow = Ui.row(this);
        dbL = Ui.text(this, "L —", 12, Ui.GRAPH_LIGHT);
        dbR = Ui.text(this, "R —", 12, Ui.GRAPH_LIGHT);
        dbR.setGravity(Gravity.END);
        dbRow.addView(dbL, Ui.lp(0, -2, 1));
        dbRow.addView(dbR, Ui.lp(0, -2, 1));
        ph.addView(dbRow, Ui.margins(Ui.lp(-1, -2), 0, dp(8), 0, 0));
        ph.addView(Ui.header(this, "相關度隨時間", Ui.text(this, "點選跳轉", 12, Ui.TEXT2)),
                Ui.margins(Ui.lp(-1, -2), 0, dp(10), 0, 0));
        strip = new CorrStripView(this);
        strip.setOnSeek(new CorrStripView.OnSeek() {
            @Override
            public void onSeek(float f) {
                if (svc != null) svc.seekTo((long) (svc.duration() * f));
            }
        });
        pager.addNoSwipe(strip);
        ph.addView(strip, Ui.margins(Ui.lp(-1, dp(64)), 0, dp(8), 0, 0));
        LinearLayout st = Ui.row(this);
        stripStart = Ui.text(this, "0:00", 11, Ui.TEXT2);
        stripEnd = Ui.text(this, "0:00", 11, Ui.TEXT2);
        stripEnd.setGravity(Gravity.END);
        st.addView(stripStart, Ui.lp(0, -2, 1));
        st.addView(stripEnd, Ui.lp(0, -2, 1));
        ph.addView(st, Ui.margins(Ui.lp(-1, -2), 0, dp(4), 0, 0));
        stripNote = Ui.text(this, "", 12, Ui.TEXT2);
        ph.addView(stripNote, Ui.margins(Ui.lp(-1, -2), 0, dp(8), 0, 0));
        wholeBtn = pill("開始整首抽樣分析");
        wholeBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (svc != null && !svc.wholeRunning()) {
                    svc.startWholeAnalysis();
                    phaseTabs.select(1, false);
                    refreshAnalysisSlow(true);
                }
            }
        });
        ph.addView(wholeBtn, Ui.margins(Ui.lp(-1, -2), 0, dp(8), 0, 0));
        jumpBtn = pill("跳到最低相關處");
        jumpBtn.setTextColor(Ui.TEXT);
        jumpBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                CorrTimeline tl = activeTimeline();
                if (tl == null || svc == null) return;
                CorrTimeline.Summary s = tl.summary();
                if (s.minCell >= 0) svc.seekTo(tl.cellStart(s.minCell));
            }
        });
        ph.addView(jumpBtn, Ui.margins(Ui.lp(-1, -2), 0, dp(8), 0, 0));
        sMean = new Ui.Stat(this, "取樣格平均相關");
        sMin = new Ui.Stat(this, "最低相關 / 時間");
        sNeg = new Ui.Stat(this, "負相關格占比");
        ph.addView(Ui.statRow(this, sMean, sMin, sNeg), Ui.margins(Ui.lp(-1, -2), 0, dp(8), 0, 0));
        howTo = Ui.text(this, "▸ 如何讀圖", 12, Ui.TEXT2);
        howTo.setPadding(0, dp(10), 0, dp(4));
        howBody = Ui.text(this, "圖的方向代表聲音偏向哪裡：上方是左右一樣（單聲道、同相），左右兩側是只有單邊有聲音，下方是左右相反（反相）。"
                + "形狀越往上集中，聲音越集中在中間；越往兩側張開，立體聲越寬。往下延伸代表有反相成分，轉成單聲道播放時會互相抵消、變小聲。\n\n"
                + "左右相關度：+1 完全一樣，0 互不相關，負數代表反相。一般音樂大多在 +0.3 到 +0.9。\n"
                + "側向能量占比：左右差異（Side）占全部能量的比例，越高聲場越寬。\n"
                + "相關度隨時間：每一格是歌曲的一小段，往上是正相關、往下是負相關，空白是還沒分析或是靜音。"
                + "「即時」只記錄實際播放過的地方；「整首抽樣分析」會在背景把整首每一格各取一小段來算。", 12, Ui.TEXT2);
        howBody.setLineSpacing(0, 1.35f);
        howBody.setVisibility(View.GONE);
        howTo.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                boolean open = howBody.getVisibility() != View.VISIBLE;
                howBody.setVisibility(open ? View.VISIBLE : View.GONE);
                howTo.setText(open ? "▾ 如何讀圖" : "▸ 如何讀圖");
            }
        });
        ph.addView(howTo);
        ph.addView(howBody);
        col.addView(ph, Ui.lp(-1, -2));

        // --- sample rate
        LinearLayout sr = Ui.card(this);
        sr.addView(Ui.header(this, "採樣率分析", null));
        rateTabs = new Segmented(this, "檔案", "裝置");
        rateTabs.setSelectedColor(Ui.GRAPH_DIM);
        rateTabs.setOnSelect(new Segmented.OnSelect() {
            @Override
            public void onSelect(int i) {
                refreshRate();
            }
        });
        sr.addView(rateTabs, Ui.margins(Ui.lp(-1, -2), 0, dp(10), 0, 0));
        rRate = new Ui.Stat(this, "原始採樣率");
        rBits = new Ui.Stat(this, "原始位元深度");
        rCh = new Ui.Stat(this, "聲道");
        sr.addView(Ui.statRow(this, rRate, rBits, rCh), Ui.margins(Ui.lp(-1, -2), 0, dp(10), 0, 0));
        for (Ui.Stat cell : new Ui.Stat[]{sCorr, sSide, sBal, sMean, sMin, sNeg, rRate, rBits, rCh})
            cell.value.setTextColor(Ui.GRAPH_LIGHT);
        rateNote = Ui.text(this, "", 12, Ui.TEXT2);
        rateNote.setLineSpacing(0, 1.3f);
        sr.addView(rateNote, Ui.margins(Ui.lp(-1, -2), 0, dp(8), 0, 0));
        col.addView(sr, Ui.margins(Ui.lp(-1, -2), 0, dp(10), 0, 0));

        // --- spectrum
        LinearLayout sp = Ui.card(this);
        specRange = Ui.text(this, "0 – 24 kHz", 12, Ui.TEXT2);
        sp.addView(Ui.header(this, "即時頻譜", specRange));
        spectrum = new SpectrumView(this);
        sp.addView(spectrum, Ui.margins(Ui.lp(-1, dp(220)), 0, dp(10), 0, 0));
        col.addView(sp, Ui.margins(Ui.lp(-1, -2), 0, dp(10), 0, 0));

        // --- spectrogram
        LinearLayout sg = Ui.card(this);
        sg.addView(Ui.header(this, "時間頻譜圖", Ui.text(this, "最近約 30 秒", 12, Ui.TEXT2)));
        gram = new SpectrogramView(this);
        sg.addView(gram, Ui.margins(Ui.lp(-1, dp(220)), 0, dp(10), 0, 0));
        col.addView(sg, Ui.margins(Ui.lp(-1, -2), 0, dp(10), 0, 0));
        applyGonioOptions();
        return sv;
    }

    private void applyGonioOptions() {
        float z = prefs.getFloat(Settings.GONIO_ZOOM, 2f);
        boolean norm = prefs.getBoolean(Settings.GONIO_NORM, true);
        zoomBtn.setText(String.format(Locale.US, "%d×", (int) z));
        zoomBtn.setAlpha(norm ? 0.45f : 1f);
        zoomBtn.setEnabled(!norm);
        gonio.setOptions(norm, z);
    }

    private CorrTimeline activeTimeline() {
        if (svc == null) return null;
        if (phaseTabs.selected() == 1) {
            WholeSongAnalyzer.Result r = svc.wholeResult();
            return r == null ? null : r.timeline;
        }
        return svc.analyzer().timeline();
    }

    // ================================================================== refresh

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (!resumed) return;
            onTick();
            main.postDelayed(this, 33);
        }
    };

    private void onTick() {
        if (svc == null) return;
        long pos = svc.position(), dur = svc.duration();
        if (!seeking) {
            seek.setProgress(dur > 0 ? (int) (pos * 1000 / dur) : 0);
            posText.setText(Ui.time(pos));
        }
        if (pager.isVisible(1)) lyricsView.setTime(svc.lyrics().lyricTime(pos));
        if (pager.isVisible(2)) {
            LiveAnalyzer.Snapshot s = svc.analyzer().snapshot();
            if (s.seq != lastSnapSeq) {
                lastSnapSeq = s.seq;
                if (s.spectrum != null) {
                    spectrum.setData(s.spectrum, s.rate);
                    specRange.setText("0 – " + AudioFileInfo.rateText(s.rate / 2).replace(" kHz", "") + " kHz");
                }
                if (phaseTabs.selected() == 0) {
                    gonio.setBins(s.polar, svc.isPlaying() ? "等待聲音…" : "播放時顯示");
                    showStereo(s.corr, s.side, s.balance);
                    dbL.setText(String.format(Locale.US, "L %s dBFS", dbText(s.dbL)));
                    dbR.setText(String.format(Locale.US, "R %s dBFS", dbText(s.dbR)));
                }
            }
            gram.update(svc.analyzer().gram());
            long now = System.currentTimeMillis();
            if (now - lastSlow > 400) refreshAnalysisSlow(false);
        }
    }

    private static String dbText(double v) {
        if (Double.isInfinite(v) || Double.isNaN(v)) return "−∞";
        return String.format(Locale.US, "%.1f", v);
    }

    private void showStereo(double corr, double side, double bal) {
        sCorr.value.setText(StereoMath.corrLabel(corr));
        sSide.value.setText(Double.isNaN(side) ? "—" : String.format(Locale.US, "%d %%", Math.round(side * 100)));
        sBal.value.setText(StereoMath.balanceLabel(bal));
        meter.setValue(corr);
    }

    /** Timeline, summary numbers, whole-song view: a few times a second is plenty. */
    private void refreshAnalysisSlow(boolean force) {
        lastSlow = System.currentTimeMillis();
        if (svc == null) return;
        long dur = svc.duration();
        stripEnd.setText(Ui.time(dur));
        CorrTimeline tl = activeTimeline();
        boolean whole = phaseTabs.selected() == 1;
        float play = dur > 0 ? Math.min(1f, svc.position() / (float) dur) : -1;
        if (tl == null) {
            strip.setValues(null, play, -1);
            sMean.value.setText("—");
            sMin.value.setText("—");
            sNeg.value.setText("—");
        } else {
            tl.values(stripValues);
            CorrTimeline.Summary s = tl.summary();
            strip.setValues(stripValues, play, s.minCell);
            sMean.value.setText(Double.isNaN(s.mean) ? "—" : String.format(Locale.US, "%.2f", s.mean));
            sMin.value.setText(s.minCell < 0 ? "—" : String.format(Locale.US, "%.2f · %s", s.min, Ui.time(s.minMs)));
            sNeg.value.setText(Double.isNaN(s.negShare) ? "—" : String.format(Locale.US, "%.1f %%", s.negShare * 100));
            if (!whole) stripNote.setText("播放期間取樣 · " + tl.touched() + " / " + CorrTimeline.CELLS + " 格，空白為未分析或靜音");
        }
        if (whole) {
            WholeSongAnalyzer.Result r = svc.wholeResult();
            if (r != null) {
                gonio.setBins(r.polar, "");
                showStereo(r.total.corr(), r.total.sideShare(), r.total.balanceDb());
                dbL.setText(String.format(Locale.US, "L %s dBFS（取樣平均）", dbText(r.total.dbfsL())));
                dbR.setText(String.format(Locale.US, "R %s dBFS", dbText(r.total.dbfsR())));
            } else if (force) {
                gonio.setBins(null, svc.wholeRunning() ? "分析中…" : "按下方按鈕開始");
                showStereo(Double.NaN, Double.NaN, Double.NaN);
                dbL.setText("L —");
                dbR.setText("R —");
            }
        }
        refreshRate();
    }

    private void refreshRate() {
        if (svc == null) return;
        if (rateTabs.selected() == 0) {
            rRate.label.setText("原始採樣率");
            rBits.label.setText("原始位元深度");
            rCh.label.setText("聲道");
            AudioFileInfo fi = svc.fileInfo();
            Song s = svc.current();
            if (fi == null) {
                rRate.value.setText("—");
                rBits.value.setText("—");
                rCh.value.setText("—");
                rateNote.setText(s == null ? "播放一首歌後顯示檔案的格式" : "讀取中…");
            } else {
                rRate.value.setText(fi.rateText());
                rBits.value.setText(fi.bitsText());
                rCh.value.setText(AudioFileInfo.channelText(fi.channels));
                StringBuilder n = new StringBuilder("格式 ").append(fi.format.isEmpty() && s != null ? s.formatBadge() : fi.format);
                if (fi.totalFrames > 0 && fi.sampleRate > 0)
                    n.append(" · 長度 ").append(Ui.time(fi.totalFrames * 1000 / fi.sampleRate));
                if (fi.format.equals("Opus")) n.append(" · Opus 一律以 48 kHz 解碼，這裡是編碼前的原始採樣率");
                n.append(" · 從檔頭讀取");
                rateNote.setText(n);
            }
        } else {
            rRate.label.setText("輸出採樣率");
            rBits.label.setText("送出格式");
            rCh.label.setText("聲道");
            String[] d = svc.deviceInfo();
            rRate.value.setText(d[0]);
            rBits.value.setText(d[1]);
            rCh.value.setText(d[2]);
            rateNote.setText(d[3]);
        }
    }

    // ================================================================== service callbacks

    @Override
    public void onPlayerChanged() {
        if (svc == null) return;
        Song s = svc.current();
        boolean playing = svc.wantsPlaying();
        playBtn.setImageResource(playing ? R.drawable.ic_pause : R.drawable.ic_play);
        miniPlay.setImageResource(playing ? R.drawable.ic_pause : R.drawable.ic_play);
        if (s != null) {
            title.setText(s.title);
            artist.setText(s.artist.isEmpty() ? s.fileName : s.artist + (s.album.isEmpty() ? "" : " · " + s.album));
            miniTitle.setText(s.title);
            miniSub.setText(s.subtitle());
            AudioFileInfo fi = svc.fileInfo();
            String b = s.formatBadge();
            if (fi != null && fi.sampleRate > 0) {
                b += " · " + AudioFileInfo.rateText(fi.sampleRate);
                if (fi.bits > 0) b += " / " + fi.bits + " bit";
            }
            badge.setText(b);
            badge.setVisibility(View.VISIBLE);
            durText.setText(Ui.time(svc.duration()));
            Bitmap art = svc.cover();
            if (art != null) cover.setImageBitmap(art);
            else cover.setImageResource(R.drawable.ic_note);
        } else {
            badge.setVisibility(View.GONE);
            cover.setImageResource(R.drawable.ic_note);
        }
        int loop = svc.loopMode();
        loopBtn.setText(loop == PlayerService.LOOP_ONE ? "單曲循環" : loop == PlayerService.LOOP_ALL ? "全部循環" : "循環關");
        loopBtn.setTextColor(loop == PlayerService.LOOP_OFF ? Ui.TEXT2 : Ui.ACCENT);
        shuffleBtn.setText(svc.shuffle() ? "隨機開" : "隨機關");
        shuffleBtn.setTextColor(svc.shuffle() ? Ui.ACCENT : Ui.TEXT2);
        adapter.notifyDataSetChanged();
        updateMiniBar();
        if (pager.isVisible(2)) refreshAnalysisSlow(true);
        if (s != null && lastShownSong != s.id) {
            lastShownSong = s.id;
            spectrum.clear();
        }
    }

    private long lastShownSong = -1;

    @Override
    public void onLyricsChanged() {
        if (svc == null) return;
        LyricsController lc = svc.lyrics();
        Lyrics l = lc.status() == LyricsController.ST_FOUND ? lc.lyrics() : null;
        lyricsView.setLyrics(l, prefs.getBoolean(Settings.SHOW_TRANS, true), prefs.getBoolean(Settings.SHOW_ROMA, true),
                prefs.getBoolean(Settings.WORD_SYNC, true));
        String msg;
        switch (lc.status()) {
            case LyricsController.ST_LOADING: msg = "正在找歌詞…"; break;
            case LyricsController.ST_INSTRUMENTAL: msg = "純音樂"; break;
            case LyricsController.ST_NOT_FOUND: msg = "找不到歌詞"; break;
            case LyricsController.ST_ERROR: msg = "連線失敗，稍後會再試"; break;
            case LyricsController.ST_FOUND: msg = ""; break;
            default: msg = svc.current() == null ? "播放歌曲時顯示歌詞" : "";
        }
        lyricsView.setMessage(msg);
        lyrSource.setText(lc.sourceLine());
        String ex = lc.extraLine();
        lyrExtra.setText(ex);
        lyrExtra.setVisibility(ex.isEmpty() ? View.GONE : View.VISIBLE);
        String mode = lc.modeLabel();
        lyrTitleChip.setText(mode);
        lyrTitleChip.setVisibility(mode.isEmpty() ? View.GONE : View.VISIBLE);
    }

    @Override
    public void onLibraryChanged() {
        refreshLibrary();
        onPlayerChanged();
    }

    @Override
    public void onWholeChanged() {
        if (svc == null) return;
        boolean whole = phaseTabs.selected() == 1;
        if (svc.wholeRunning()) {
            wholeBtn.setText("整首抽樣分析中… " + svc.wholeDone() + " / " + CorrTimeline.CELLS + " 格");
            wholeBtn.setEnabled(false);
        } else if (svc.wholeResult() != null) {
            wholeBtn.setText("整首抽樣分析完成");
            wholeBtn.setEnabled(false);
        } else {
            String err = svc.wholeError();
            wholeBtn.setText(err != null ? "分析失敗（" + err + "），再試一次" : "開始整首抽樣分析");
            wholeBtn.setEnabled(svc.current() != null);
        }
        wholeBtn.setVisibility(whole ? View.VISIBLE : View.GONE);
        if (whole) {
            WholeSongAnalyzer.Result r = svc.wholeResult();
            stripNote.setText(r != null ? "整首抽樣 · 每格取中間一小段，" + r.timeline.touched() + " / " + CorrTimeline.CELLS
                    + " 格，空白為靜音" : "會在背景把整首每一格各解碼一小段來算，不影響播放");
        }
        if (pager.isVisible(2)) refreshAnalysisSlow(true);
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    @Override
    public void onBackPressed() {
        if (pager.page() == 0 && search.getText().length() > 0) search.setText("");
        else if (pager.page() == 0 && openGroup != null) closeGroup();
        else if (pager.page() != 1) pager.setPage(1, true);
        else moveTaskToBack(true);
    }
}
