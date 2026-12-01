package com.junze.fntv.lite;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.StateListDrawable;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 咔一下子音乐 · 轻装版 —— 给 Android 4.0+ 的老电视用。
 *
 * 为什么另起一个 App：
 *   正式 TV 版的整套界面在 WebView 里，用了 CSS 变量和 async/await。
 *   Android 4.0~4.3 的 WebView 是 2012 年的 WebKit 534，这两个特性都不支持，
 *   页面会直接塌成白底黑字。硬要兼容等于把界面用老语法重写一遍，
 *   还不如用系统原生控件做一套 —— 老盒子的 GPU 也扛不住那堆毛玻璃和动画。
 *
 * 因此这里：
 *   · 零 WebView、零网页资源，全部系统控件
 *   · 只有三件事：登录、找歌、播放
 *   · 皮肤 / 歌词滚动 / 律动条 / 专辑墙全部不做（那是 TV 版的活）
 *
 * 签名、登录、接口和 TV 版共用同一份 FnApi（纯 Java 8 写法，能降到 API 14 编译）。
 */
public class MainActivity extends Activity {

    /* ---------- 配色：跟着 TV 版的主色，但只用最素的几种 ---------- */
    static final int C_BG    = 0xFF081120;
    static final int C_PANEL = 0xFF0E2038;
    static final int C_LINE  = 0xFF1C3A5E;
    static final int C_TXT   = 0xFFEAF4FF;
    static final int C_DIM   = 0xFF9FC0E0;
    static final int C_ACC   = 0xFF4DA8FF;
    static final int C_SEL   = 0xFF1A4470;

    FnApi api;
    SharedPreferences sp;

    /* ---------- 登录页 ---------- */
    LinearLayout loginBox;
    EditText eBase, eUser, ePass;
    TextView tLoginMsg;
    Button bLogin;

    /* ---------- 主界面 ---------- */
    EditText eSearch;
    TextView tCount, tNow, tTime;
    ListView list;
    TrackAdapter adapter;
    ProgressBar bar;
    TextView bPrev, bPlay, bNext;
    LinearLayout mainBox;

    /* ---------- 数据 ---------- */
    final ArrayList<Track> tracks = new ArrayList<Track>();
    int curIndex = -1;
    MediaPlayer mp;
    boolean playing = false;
    String base = "";

    final Handler ui = new Handler(Looper.getMainLooper());
    final Runnable tick = new Runnable() {
        public void run() {
            refreshTime();
            ui.postDelayed(this, 1000);
        }
    };

    /* ================= 生命周期 ================= */

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        api = new FnApi(this);
        sp = getSharedPreferences("fntv-lite", Context.MODE_PRIVATE);

        showLogin();
        ui.postDelayed(tick, 1000);

        // 上次连过就直接试一把，失败再让用户手填
        String sb = sp.getString("base", "");
        String su = sp.getString("user", "");
        String spw = sp.getString("pass", "");
        if (sb.length() > 0 && su.length() > 0 && spw.length() > 0) {
            eBase.setText(sb);
            eUser.setText(su);
            ePass.setText(spw);
            doLogin(true);
        }
    }

    @Override
    protected void onDestroy() {
        ui.removeCallbacksAndMessages(null);
        releasePlayer();
        super.onDestroy();
    }

    /* ================= 登录页 ================= */

    void showLogin() {
        loginBox = new LinearLayout(this);
        loginBox.setOrientation(LinearLayout.VERTICAL);
        loginBox.setBackgroundColor(C_BG);
        loginBox.setGravity(Gravity.CENTER_VERTICAL);
        loginBox.setPadding(dp(96), dp(40), dp(96), dp(40));

        TextView title = text("咔一下子音乐 · 轻装版", 34, C_TXT, true);
        loginBox.addView(title);

        TextView sub = text("给 Android 4.0 以上的老电视用 · 只连自家的飞牛 NAS", 15, C_DIM, false);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(-2, -2);
        subLp.topMargin = dp(6);
        subLp.bottomMargin = dp(22);
        loginBox.addView(sub, subLp);

        loginBox.addView(label("NAS 地址（例：192.168.1.100:5666）"));
        eBase = input("192.168.1.100:5666");

        loginBox.addView(label("账号"));
        eUser = input("");

        loginBox.addView(label("密码"));
        ePass = input("");
        ePass.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);

        bLogin = new Button(this);
        bLogin.setText("连接并登录");
        bLogin.setTextSize(16);
        bLogin.setFocusable(true);
        bLogin.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { doLogin(false); }
        });
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(dp(200), dp(46));
        blp.topMargin = dp(22);
        loginBox.addView(bLogin, blp);

        tLoginMsg = text("", 14, 0xFFFF9E9E, false);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(-2, -2);
        mlp.topMargin = dp(14);
        loginBox.addView(tLoginMsg, mlp);

        setContentView(loginBox);
    }

    void doLogin(final boolean auto) {
        final String b = eBase.getText().toString().trim();
        final String u = eUser.getText().toString().trim();
        final String p = ePass.getText().toString();
        if (b.length() == 0 || u.length() == 0 || p.length() == 0) {
            if (!auto) tLoginMsg.setText("地址 / 账号 / 密码都要填");
            return;
        }
        tLoginMsg.setText("正在连接 " + b + " …");
        bLogin.setEnabled(false);

        new Thread(new Runnable() {
            public void run() {
                final String root = FnApi.resolveBase(b);
                String err = null;
                // 公开版没内置签名常量，先试着从这台 NAS 的音乐前端取回来
                if (FnApi.needSignKey()) {
                    String kerr = FnApi.fetchSignKeyFrom(root);
                    if (kerr != null) err = kerr;
                }
                if (err == null) err = api.login(root, u, p, "");

                final String fErr = err;
                final String fRoot = root;
                ui.post(new Runnable() {
                    public void run() {
                        bLogin.setEnabled(true);
                        if (fErr != null) {
                            tLoginMsg.setText(fErr);
                            return;
                        }
                        base = fRoot;
                        sp.edit().putString("base", b).putString("user", u)
                                .putString("pass", p).apply();
                        showMain();
                        loadTracks("");
                    }
                });
            }
        }).start();
    }

    /* ================= 主界面 ================= */

    void showMain() {
        mainBox = new LinearLayout(this);
        mainBox.setOrientation(LinearLayout.VERTICAL);
        mainBox.setBackgroundColor(C_BG);

        /* —— 顶栏：搜索 —— */
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setBackgroundColor(C_PANEL);
        top.setPadding(dp(24), dp(12), dp(24), dp(12));

        TextView brand = text("咔一下子音乐", 20, C_TXT, true);
        top.addView(brand);

        eSearch = new EditText(this);
        eSearch.setHint("搜索歌名 / 歌手（遥控器 OK 调出键盘）");
        eSearch.setSingleLine(true);
        eSearch.setTextSize(16);
        eSearch.setTextColor(C_TXT);
        eSearch.setHintTextColor(C_DIM);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(0, dp(44), 1f);
        slp.leftMargin = dp(24);
        top.addView(eSearch, slp);
        eSearch.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            public boolean onEditorAction(TextView v, int actionId, KeyEvent e) {
                loadTracks(eSearch.getText().toString().trim());
                return true;
            }
        });

        tCount = text("", 14, C_DIM, false);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-2, -2);
        clp.leftMargin = dp(18);
        top.addView(tCount, clp);

        TextView bReload = text("重新连接", 14, C_ACC, false);
        bReload.setPadding(dp(18), dp(6), dp(6), dp(6));
        bReload.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { loadTracks(eSearch.getText().toString().trim()); }
        });
        top.addView(bReload);

        mainBox.addView(top, new LinearLayout.LayoutParams(-1, -2));

        /* —— 列表 —— */
        list = new ListView(this);
        list.setBackgroundColor(C_BG);
        list.setDividerHeight(0);
        list.setCacheColorHint(0);
        /* 焦点高亮交给 selector 画：老电视上 D-pad 移动时必须一眼看出选中哪一行。
           行背景保持透明，否则会把 selector 盖住。 */
        StateListDrawable sel = new StateListDrawable();
        sel.addState(new int[]{android.R.attr.state_focused}, new ColorDrawable(0xFF1E4B7A));
        sel.addState(new int[]{android.R.attr.state_pressed}, new ColorDrawable(0xFF1E4B7A));
        sel.addState(new int[]{}, new ColorDrawable(C_BG));
        list.setSelector(sel);
        adapter = new TrackAdapter();
        list.setAdapter(adapter);
        list.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            public void onItemClick(AdapterView<?> p, View v, int pos, long id) {
                play(pos);
            }
        });
        mainBox.addView(list, new LinearLayout.LayoutParams(-1, 0, 1f));

        /* —— 底部：正在播放 —— */
        LinearLayout bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.VERTICAL);
        bottom.setBackgroundColor(C_PANEL);
        bottom.setPadding(dp(24), dp(10), dp(24), dp(10));

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        tNow = text("没在放歌 · 选一首按 OK", 16, C_TXT, false);
        tNow.setSingleLine(true);
        tNow.setEllipsize(TextUtils.TruncateAt.END);
        row.addView(tNow, new LinearLayout.LayoutParams(0, -2, 1f));

        bPrev = ctl("◀◀");
        bPrev.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { step(-1); }
        });
        row.addView(bPrev);

        bPlay = ctl("▶");
        bPlay.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { toggle(); }
        });
        row.addView(bPlay);

        bNext = ctl("▶▶");
        bNext.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { step(1); }
        });
        row.addView(bNext);

        tTime = text("00:00 / 00:00", 13, C_DIM, false);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(-2, -2);
        tlp.leftMargin = dp(16);
        row.addView(tTime, tlp);

        bottom.addView(row);
        bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(1000);
        LinearLayout.LayoutParams blp2 = new LinearLayout.LayoutParams(-1, dp(4));
        blp2.topMargin = dp(8);
        bottom.addView(bar, blp2);

        mainBox.addView(bottom, new LinearLayout.LayoutParams(-1, -2));

        setContentView(mainBox);
    }

    /* ================= 取数据 ================= */

    void loadTracks(final String q) {
        tCount.setText("加载中…");
        new Thread(new Runnable() {
            public void run() {
                final ArrayList<Track> got = new ArrayList<Track>();
                String err = null;
                try {
                    JSONObject data = null;
                    if (q == null || q.length() == 0) {
                        /* 飞牛 size 有硬上限：给 1000 就是 1000，给 2001 反而退回 50 条。
                           所以按页拉，一直拉到够 total —— 实测 1379 首要两页。 */
                        for (int page = 1; page <= 10; page++) {
                            Map<String, String> m = new HashMap<String, String>();
                            m.put("page", String.valueOf(page));
                            m.put("size", "1000");
                            data = getJson("/track/list", m);
                            JSONArray a = data.optJSONArray("list");
                            int cnt = a == null ? 0 : a.length();
                            for (int i = 0; i < cnt; i++) {
                                Track t = Track.from(a.optJSONObject(i));
                                if (t != null) got.add(t);
                            }
                            final int have = got.size();
                            ui.post(new Runnable() {
                                public void run() { tCount.setText("已加载 " + have + " 首…"); }
                            });
                            if (cnt < 1000) break;
                        }
                        data = null;
                    } else {
                        Map<String, String> m = new HashMap<String, String>();
                        m.put("q", q);
                        m.put("page", "1");
                        m.put("size", "200");
                        data = getJson("/search/track", m);
                    }
                    if (data != null) {
                        JSONArray arr = data.optJSONArray("list");
                        int n = arr == null ? 0 : arr.length();
                        for (int i = 0; i < n; i++) {
                            Track t = Track.from(arr.optJSONObject(i));
                            if (t != null) got.add(t);
                        }
                    }
                    if (got.size() == 0) err = (q == null || q.length() == 0) ? "曲库是空的" : "没找到「" + q + "」";
                } catch (Exception e) {
                    err = e.getMessage();
                }
                final String fErr = err;
                ui.post(new Runnable() {
                    public void run() {
                        tracks.clear();
                        tracks.addAll(got);
                        adapter.notifyDataSetChanged();
                        if (fErr != null) {
                            tCount.setText(fErr);
                        } else {
                            tCount.setText(tracks.size() + " 首");
                        }
                        if (list.getChildCount() > 0) list.setSelection(0);
                    }
                });
            }
        }).start();
    }

    /** GET 一次私有接口，返回 data 对象。token 过期（401）自动重登一次再试。 */
    JSONObject getJson(String sub, Map<String, String> q) throws Exception {
        try {
            return requestOnce(sub, q);
        } catch (TokenExpired e) {
            String u = sp.getString("user", "");
            String pw = sp.getString("pass", "");
            if (u.length() == 0 || pw.length() == 0) throw new Exception("登录已过期，重新填一次密码");
            String err = api.login(base, u, pw, "");
            if (err != null) throw new Exception("登录已过期：" + err);
            return requestOnce(sub, q);
        }
    }

    /** 401 单独拎出来：说明是会话过期，不是网络问题 */
    static class TokenExpired extends Exception {}

    JSONObject requestOnce(String sub, Map<String, String> q) throws Exception {
        String pathname = FnApi.API_BASE + sub;
        String qs = FnApi.canonicalQuery(q);
        String url = base + pathname + (qs.length() > 0 ? ("?" + qs) : "");

        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setRequestMethod("GET");
        c.setConnectTimeout(8000);
        c.setReadTimeout(20000);
        c.setRequestProperty("Accept", "application/json");
        c.setRequestProperty("Accept-Language", "zh-CN");
        c.setRequestProperty("User-Agent", "fnmusic-tv-lite/0.1");
        c.setRequestProperty("authx", api.makeAuthx("GET", pathname, q, null));
        if (api.token.length() > 0) {
            c.setRequestProperty("Cookie", "music-token=" + FnApi.enc(api.token));
        }
        int code = c.getResponseCode();
        if (code == 401) {
            c.disconnect();
            throw new TokenExpired();
        }
        String txt = readAll(code >= 400 ? c.getErrorStream() : c.getInputStream());
        c.disconnect();

        JSONObject o = new JSONObject(txt);
        if (o.optInt("code", -1) != 0) {
            throw new Exception(o.optString("msg", "接口返回 " + code));
        }
        JSONObject d = o.optJSONObject("data");
        return d == null ? new JSONObject() : d;
    }

    static String readAll(InputStream in) throws Exception {
        if (in == null) return "";
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
        in.close();
        return new String(bo.toByteArray(), "UTF-8");
    }

    /* ================= 播放 ================= */

    void play(int idx) {
        if (idx < 0 || idx >= tracks.size()) return;
        curIndex = idx;
        Track t = tracks.get(idx);
        releasePlayer();

        try {
            mp = new MediaPlayer();
            mp.setAudioStreamType(AudioManager.STREAM_MUSIC);

            String pathname = FnApi.API_BASE + "/track/stream";
            Map<String, String> q = new HashMap<String, String>();
            q.put("guid", t.guid);
            String url = base + pathname + "?guid=" + FnApi.enc(t.guid);

            Map<String, String> headers = new HashMap<String, String>();
            headers.put("authx", api.makeAuthx("GET", pathname, q, null));
            if (api.token.length() > 0) {
                headers.put("Cookie", "music-token=" + FnApi.enc(api.token));
            }
            headers.put("User-Agent", "fnmusic-tv-lite/0.1");

            mp.setDataSource(this, Uri.parse(url), headers);
            mp.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
                public void onPrepared(MediaPlayer m) {
                    m.start();
                    playing = true;
                    bPlay.setText("❚❚");
                    refreshNow();
                }
            });
            mp.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
                public void onCompletion(MediaPlayer m) {
                    step(1);      // 放完自动下一首
                }
            });
            mp.setOnErrorListener(new MediaPlayer.OnErrorListener() {
                public boolean onError(MediaPlayer m, int what, int extra) {
                    playing = false;
                    bPlay.setText("▶");
                    toast("这首歌放不出来（" + what + "/" + extra + "），换一首试试");
                    return true;
                }
            });
            mp.prepareAsync();
            refreshNow();
        } catch (Throwable e) {
            toast("起播失败：" + e.getMessage());
        }
    }

    void toggle() {
        if (mp == null) {
            if (tracks.size() > 0) play(curIndex < 0 ? 0 : curIndex);
            return;
        }
        try {
            if (mp.isPlaying()) {
                mp.pause();
                playing = false;
                bPlay.setText("▶");
            } else {
                mp.start();
                playing = true;
                bPlay.setText("❚❚");
            }
        } catch (Throwable t) { /* 忽略 */ }
    }

    void step(int d) {
        if (tracks.size() == 0) return;
        int n = curIndex < 0 ? 0 : curIndex + d;
        if (n < 0) n = tracks.size() - 1;
        if (n >= tracks.size()) n = 0;
        play(n);
        list.setSelection(n);
    }

    void releasePlayer() {
        if (mp != null) {
            try { mp.stop(); } catch (Throwable t) {}
            try { mp.release(); } catch (Throwable t) {}
            mp = null;
        }
        playing = false;
        if (bPlay != null) bPlay.setText("▶");
    }

    void refreshNow() {
        if (curIndex < 0 || curIndex >= tracks.size()) return;
        Track t = tracks.get(curIndex);
        tNow.setText(t.title + (t.artist.length() > 0 ? "  ·  " + t.artist : ""));
    }

    void refreshTime() {
        if (mp == null || tTime == null) return;
        int pos = 0, dur = 0;
        try { pos = mp.getCurrentPosition(); } catch (Throwable t) {}
        try { dur = mp.getDuration(); } catch (Throwable t) {}
        if (dur <= 0 && curIndex >= 0 && curIndex < tracks.size()) dur = tracks.get(curIndex).duration;
        tTime.setText(clock(pos) + " / " + clock(dur));
        if (dur > 0) bar.setProgress((int) (1000L * pos / dur));
    }

    /* ================= 遥控器按键 ================= */

    @Override
    public boolean onKeyDown(int code, KeyEvent e) {
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_LEFT:
                step(-1); return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                step(1); return true;
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:
            case KeyEvent.KEYCODE_HEADSETHOOK:
                toggle(); return true;
            case KeyEvent.KEYCODE_MEDIA_NEXT:
                step(1); return true;
            case KeyEvent.KEYCODE_MEDIA_PREVIOUS:
                step(-1); return true;
            case KeyEvent.KEYCODE_MENU:
                // 菜单键 = 回到搜索框，遥控器不用摸半天
                if (eSearch != null) { eSearch.requestFocus(); return true; }
                return true;
            case KeyEvent.KEYCODE_BACK:
                if (eSearch != null && eSearch.hasFocus()) {
                    eSearch.clearFocus();
                    if (list != null) list.requestFocus();
                    return true;
                }
                break;
        }
        return super.onKeyDown(code, e);
    }

    /* ================= 列表适配器 ================= */

    class TrackAdapter extends BaseAdapter {
        public int getCount() { return tracks.size(); }
        public Object getItem(int i) { return tracks.get(i); }
        public long getItemId(int i) { return i; }

        public View getView(int pos, View reuse, ViewGroup parent) {
            LinearLayout row;
            TextView t1, t2;
            if (reuse == null) {
                row = new LinearLayout(MainActivity.this);
                row.setOrientation(LinearLayout.VERTICAL);
                row.setPadding(dp(28), dp(10), dp(28), dp(10));

                t1 = new TextView(MainActivity.this);
                t1.setTextSize(18);
                t1.setTextColor(C_TXT);
                t1.setSingleLine(true);
                t1.setEllipsize(TextUtils.TruncateAt.END);

                t2 = new TextView(MainActivity.this);
                t2.setTextSize(13);
                t2.setTextColor(C_DIM);
                t2.setSingleLine(true);
                t2.setEllipsize(TextUtils.TruncateAt.END);

                row.addView(t1);
                row.addView(t2);
                row.setTag(new TextView[]{t1, t2});
            } else {
                row = (LinearLayout) reuse;
                TextView[] pair = (TextView[]) row.getTag();
                t1 = pair[0];
                t2 = pair[1];
            }

            Track t = tracks.get(pos);
            t1.setText(t.title);
            t2.setText((t.artist.length() > 0 ? t.artist : "未知歌手")
                    + (t.album.length() > 0 ? "  ·  " + t.album : "")
                    + "  ·  " + clock(t.duration));

            // 正在播的那一行留个底色；当前焦点由 ListView 的 selector 画在上面
            row.setBackgroundColor(pos == curIndex ? C_SEL : Color.TRANSPARENT);
            return row;
        }
    }

    /* ================= 小工具 ================= */

    TextView text(String s, int size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        if (bold) t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        return t;
    }

    TextView label(String s) {
        TextView t = text(s, 13, C_DIM, false);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.topMargin = dp(12);
        t.setLayoutParams(lp);
        return t;
    }

    EditText input(String hint) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setSingleLine(true);
        e.setTextSize(16);
        e.setTextColor(C_TXT);
        e.setHintTextColor(C_DIM);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(44));
        lp.topMargin = dp(6);
        e.setLayoutParams(lp);
        return e;
    }

    TextView ctl(String s) {
        TextView t = text(s, 18, C_TXT, true);
        t.setPadding(dp(20), dp(8), dp(20), dp(8));
        t.setFocusable(true);
        t.setBackgroundColor(C_LINE);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.leftMargin = dp(10);
        t.setLayoutParams(lp);
        return t;
    }

    int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    static String clock(int ms) {
        if (ms <= 0) return "00:00";
        int s = ms / 1000;
        return (s / 60 < 10 ? "0" : "") + (s / 60) + ":" + (s % 60 < 10 ? "0" : "") + (s % 60);
    }

    void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_LONG).show();
    }

    /* ================= 数据模型 ================= */

    static class Track {
        String guid = "";
        String title = "";
        String artist = "";
        String album = "";
        int duration = 0;

        static Track from(JSONObject o) {
            if (o == null) return null;
            Track t = new Track();
            t.guid = o.optString("guid", "");
            if (t.guid.length() == 0) return null;

            t.title = o.optString("title", "未知曲目");
            JSONObject al = o.optJSONObject("album");
            t.album = al == null ? "" : al.optString("name", "");

            JSONArray ar = o.optJSONArray("artists");
            StringBuilder sb = new StringBuilder();
            if (ar != null) {
                for (int i = 0; i < ar.length(); i++) {
                    JSONObject a = ar.optJSONObject(i);
                    if (a == null) continue;
                    String nm = a.optString("name", "");
                    if (nm.length() == 0) continue;
                    if (sb.length() > 0) sb.append(" / ");
                    sb.append(nm);
                }
            }
            t.artist = sb.toString();

            /* 飞牛对很多本地文件不给 artists（元数据里没写），但文件名普遍是「歌手 - 歌名」。
               这种时候从标题里拆一下，比列表上一片「未知歌手」有用。 */
            if (t.artist.length() == 0) {
                int p = t.title.indexOf(" - ");
                if (p > 0 && p < t.title.length() - 3) {
                    t.artist = t.title.substring(0, p).trim();
                    t.title = t.title.substring(p + 3).trim();
                }
            }

            JSONObject spec = o.optJSONObject("audioSpec");
            t.duration = o.optInt("duration", 0);
            if (t.duration <= 0 && spec != null) t.duration = spec.optInt("duration", 0);
            return t;
        }
    }
}
