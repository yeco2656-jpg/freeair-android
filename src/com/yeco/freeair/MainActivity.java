package com.yeco.freeair;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.net.TrafficStats;
import android.net.VpnService;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** FreeAir 手机端主界面：状态卡 + 开关 + 阶段日志（v1.1） */
public class MainActivity extends Activity {
    private static final int REQ_VPN = 100;
    private static final int REQ_IMPORT = 101;

    private TextView tvStatus, tvNode, tvSpeed, tvHint, tvLog;
    private Button btnToggle, btnRetest, btnUpdate, btnMode, btnImport, btnCountry, btnAllNodes, btnSys, btnSecondary;
    private TextView tvUpdateChip;
    private View updateDot;
    private AlertDialog dlProgress;
    private ProgressBar pbProgress;
    private TextView tvProgress;
    private int lastUpdState = -1;
    private boolean updRenderedOnce = false;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private boolean updating = false;
    private String modeNow = "rule";
    private String pinnedNow = "";
    /** 2026-12-24 v1.14.0：次等池（港澳台节点）开关状态（FreeAirOut.now == FreeAirSecondary 即开） */
    private boolean secondaryOn = false;
    private long lastRx = -1, lastTx = -1, lastT = 0;

    private String nodeNow = "";
    private int nodeDelay = -1;
    private long lastProbe = 0;
    private boolean probing = false;
    private boolean testing = false;

    private final Runnable poll = () -> {
        updateUi();
        if (AirVpnService.state == AirVpnService.STATE_RUNNING) probeAsync();
        ui.postDelayed(this.poll, 1000);
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        tvStatus = (TextView) findViewById(R.id.tvStatus);
        tvNode = (TextView) findViewById(R.id.tvNode);
        tvHint = (TextView) findViewById(R.id.tvHint);
        tvLog = (TextView) findViewById(R.id.tvLog);
        tvSpeed = (TextView) findViewById(R.id.tvSpeed);
        btnToggle = (Button) findViewById(R.id.btnToggle);
        btnRetest = (Button) findViewById(R.id.btnRetest);
        btnUpdate = (Button) findViewById(R.id.btnUpdate);
        btnMode = (Button) findViewById(R.id.btnMode);
        btnImport = (Button) findViewById(R.id.btnImport);
        btnCountry = (Button) findViewById(R.id.btnCountry);
        btnAllNodes = (Button) findViewById(R.id.btnAllNodes);
        btnSys = (Button) findViewById(R.id.btnSys);
        btnSecondary = (Button) findViewById(R.id.btnSecondary);

        btnToggle.setOnClickListener(v -> onToggle());
        btnRetest.setOnClickListener(v -> onRetest());
        btnUpdate.setOnClickListener(v -> onUpdate());
        btnMode.setOnClickListener(v -> onMode());
        btnImport.setOnClickListener(v -> onImport());
        btnCountry.setOnClickListener(v -> onCountry());
        btnAllNodes.setOnClickListener(v -> onAllNodes());
        btnSys.setOnClickListener(v -> onSysGuide());
        btnSecondary.setOnClickListener(v -> onSecondary());

        // v1.10.0：右下角「检查更新」小胶囊 + 红点（有新版才亮）
        tvUpdateChip = (TextView) findViewById(R.id.tvUpdateChip);
        updateDot = findViewById(R.id.updateDot);
        tvUpdateChip.setOnClickListener(v -> onUpdateChip());
        Updater.init(this);
        Updater.setListener(this::renderUpdater);
        renderUpdater();

        if (Build.VERSION.SDK_INT >= 33) {
            try { requestPermissions(new String[]{ "android.permission.POST_NOTIFICATIONS" }, 9); } catch (Throwable ignored) { }
        }
        tvHint.setText("第一次启动：点「启动」→ 系统弹「连接请求」→ 点「确定」。\n"
                + "界面最下面会一步一步显示当前阶段，出错也会显示原因（截图发我就行）。\n"
                + "连上后状态栏会出现「VPN」标识，通知栏也会有一条常驻通知。");
        tvLog.setText(tailLogFile());
    }

    @Override
    protected void onResume() { super.onResume(); ui.post(poll); Updater.check(this, false, false); renderUpdater(); }

    @Override
    protected void onPause() { super.onPause(); ui.removeCallbacks(poll); }

    @Override
    protected void onDestroy() {
        Updater.setListener(null);
        if (dlProgress != null && dlProgress.isShowing()) { try { dlProgress.dismiss(); } catch (Throwable ignored) { } }
        super.onDestroy();
    }

    // ---------------- v1.10.0 应用内更新 UI ----------------
    private void renderUpdater() {
        if (isFinishing() || isDestroyed() || tvUpdateChip == null) return;
        int st = Updater.state;
        boolean dot = (st == Updater.S_HAS_UPDATE || st == Updater.S_DOWNLOADED);
        updateDot.setVisibility(dot ? View.VISIBLE : View.GONE);
        String label;
        if (st == Updater.S_CHECKING) label = "检查中…";
        else if (st == Updater.S_HAS_UPDATE) label = "发现新版本 " + Updater.stripV(Updater.latestTag);
        else if (st == Updater.S_DOWNLOADING) label = "下载中 " + Updater.progress + "%";
        else if (st == Updater.S_DOWNLOADED) label = "待安装 v" + Updater.stripV(Updater.latestTag);
        else if (st == Updater.S_UP_TO_DATE) label = "已是最新";
        else label = "检查更新";
        if (!label.contentEquals(tvUpdateChip.getText())) tvUpdateChip.setText(label);
        tvUpdateChip.setTextColor(Color.parseColor(dot ? "#0F172A" : "#64748B"));

        if (dlProgress != null && dlProgress.isShowing()) {
            if (st == Updater.S_DOWNLOADING) {
                pbProgress.setProgress(Math.max(1, Updater.progress));
                tvProgress.setText(progressText());
            } else {
                try { dlProgress.dismiss(); } catch (Throwable ignored) { }
            }
        }
        String note = Updater.takeNotice();
        if (note.length() > 0) Toast.makeText(this, note, Toast.LENGTH_LONG).show();
        // 下载刚完成（本次前台渲染里 DOWNLOADING → DOWNLOADED）→ 直接调起系统安装器
        if (updRenderedOnce && lastUpdState == Updater.S_DOWNLOADING && st == Updater.S_DOWNLOADED) {
            Updater.install(this);
        }
        lastUpdState = st;
        updRenderedOnce = true;
    }

    private String progressText() {
        int p = Math.max(0, Math.min(100, Updater.progress));
        long total = Updater.apkSize;
        if (total <= 0) return p + "%";
        long done = total * p / 100;
        return String.format(Locale.ROOT, "%d%%（%.1f / %.1f MB）", p, done / 1048576.0, total / 1048576.0);
    }

    private void onUpdateChip() {
        int st = Updater.state;
        if (st == Updater.S_CHECKING) return;
        if (st == Updater.S_DOWNLOADING) { showProgressDialog(); return; }
        if (st == Updater.S_DOWNLOADED) {
            new AlertDialog.Builder(this)
                    .setTitle("安装更新 v" + Updater.stripV(Updater.latestTag))
                    .setMessage("安装包已下载并校验通过（大小、SHA-256、包名、签名、版本号、离线签名）。\n点「立即安装」会调起系统安装器，按提示点「安装」即可覆盖升级，数据不会丢。")
                    .setPositiveButton("立即安装", (d, w) -> Updater.install(this))
                    .setNegativeButton("稍后", null)
                    .show();
            return;
        }
        if (st == Updater.S_HAS_UPDATE) { showUpdateDialog(); return; }
        Updater.check(this, true, true);
    }

    private void showUpdateDialog() {
        String ver = Updater.stripV(Updater.latestTag);
        String notes = Updater.latestNotes == null ? "" : Updater.latestNotes.trim();
        if (notes.length() > 1500) notes = notes.substring(0, 1500) + "\n…";
        String size = Updater.apkSize > 0 ? String.format(Locale.ROOT, "%.1f MB", Updater.apkSize / 1048576.0) : "";
        String msg = "当前版本 v" + Updater.versionName(this) + " → 新版本 v" + ver
                + (size.length() > 0 ? "（安装包 " + size + "）" : "") + "\n\n" + notes;
        AlertDialog.Builder b = new AlertDialog.Builder(this)
                .setTitle("发现新版本 v" + ver)
                .setMessage(msg);
        if (Updater.apkUrl.length() > 0) {
            b.setPositiveButton("立即更新", (d, w) -> { Updater.download(this); showProgressDialog(); });
            b.setNegativeButton("暂不更新", null);
        } else {
            msg = msg + "\n\n（这个 Release 没有附带 APK 附件，请到 Release 页面查看）";
            b.setMessage(msg);
            b.setNegativeButton("知道了", null);
        }
        b.show();
    }

    private void showProgressDialog() {
        if (dlProgress != null && dlProgress.isShowing()) return;
        int pad = Math.max(16, (int) (20 * getResources().getDisplayMetrics().density));
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(pad, pad / 2, pad, 0);
        tvProgress = new TextView(this);
        tvProgress.setTextSize(13);
        tvProgress.setTextColor(Color.parseColor("#64748B"));
        tvProgress.setText(progressText());
        pbProgress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        pbProgress.setMax(100);
        pbProgress.setProgress(Math.max(1, Updater.progress));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = pad / 3;
        box.addView(tvProgress);
        box.addView(pbProgress, lp);
        dlProgress = new AlertDialog.Builder(this)
                .setTitle("正在下载 v" + Updater.stripV(Updater.latestTag))
                .setView(box)
                .setNegativeButton("取消下载", (d, w) -> Updater.cancelDownload())
                .setOnCancelListener(d -> Updater.cancelDownload())
                .show();
    }

    private void onToggle() {
        int st = AirVpnService.state;
        if (st == AirVpnService.STATE_RUNNING || st == AirVpnService.STATE_CONNECTING) {
                Intent i = new Intent(this, AirVpnService.class);
            i.setAction("stop");
            startService(i);
            return;
        }
        Intent p = VpnService.prepare(this);
        if (p != null) {
            startActivityForResult(p, REQ_VPN);
        } else {
            startVpn();
        }
    }

    private void startVpn() {
        Intent i = new Intent(this, AirVpnService.class);
        i.setAction("start");
        startForegroundService(i);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_VPN) {
            if (resultCode == RESULT_OK) startVpn();
            else tvHint.setText("没有拿到 VPN 授权（系统弹窗里要点「确定」）。再点一次「启动」重试。");
        } else if (requestCode == REQ_IMPORT) {
            if (resultCode == RESULT_OK && data != null && data.getData() != null) importConfig(data.getData());
        }
    }

    private void onImport() {
        try {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("*/*");
            startActivityForResult(i, REQ_IMPORT);
        } catch (Throwable t) {
            Toast.makeText(this, "打不开文件选择器：" + t, Toast.LENGTH_SHORT).show();
        }
    }

    /** 导入一份 mihomo config.yaml（电脑端 FreeAir 的 core\\config.yaml 就行），端口自动改成 10808 */
    private void importConfig(Uri uri) {
        try {
            InputStream in = getContentResolver().openInputStream(uri);
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            in.close();
            String text = new String(bo.toByteArray(), "UTF-8");
            if (!text.contains("proxies:") || text.contains("mixed-port") == false) {
                Toast.makeText(this, "这不是 mihomo 的 config.yaml（缺 proxies:/mixed-port）", Toast.LENGTH_LONG).show();
                return;
            }
            text = text.replaceAll("(?m)^mixed-port:.*$", "mixed-port: 10808");
            File dir = Core.mihomoDir(this);
            if (!dir.exists()) dir.mkdirs();
            FileOutputStream fo = new FileOutputStream(new File(dir, "config.yaml"));
            fo.write(text.getBytes("UTF-8"));
            fo.close();
            Toast.makeText(this, "已导入新配置，重启 VPN 后生效", Toast.LENGTH_LONG).show();
            tvHint.setText("已导入新配置。如果 VPN 正在运行，先点「停止」再点「启动」就生效。");
        } catch (Throwable t) {
            Toast.makeText(this, "导入失败：" + t, Toast.LENGTH_LONG).show();
        }
    }

    /** 从 v2rayfree.cc 拉当天最新的 clash 订阅，抽出 proxies 列表写进 files/mihomo/providers/v2rayfree.yaml */
    private static final String[] PROVIDER_NAMES = {
            "official", "alvinwiki", "clashsuburl", "ermaozi", "nodetoolbox", "nomorewalls",
            "pawdroid", "proxypool", "xyfqzy", "barryfar", "mfuuv2", "multiproxy",
            "openproxylist", "ruk1ng", "solispirit_ss", "solispirit_vmess", "subcrawler", "tgparse"
    };
    /** 2026-12-24 v1.14.0：次等池（港澳台 + v1.15.0 起含 Google 判港/中的误判节点）源名 —— 与电脑端 providers_secondary 同步；GitHub assets 里叫 sec_<名>.yaml */
    private static final String[] SECONDARY_NAMES = {
            "alvinwiki", "barryfar", "clashsuburl", "ermaozi", "mfuuv2", "multiproxy",
            "nodetoolbox", "nomorewalls", "official", "openproxylist", "pawdroid", "proxypool",
            "ripaojiedian", "ruk1ng", "solispirit_ss", "solispirit_vmess", "subcrawler", "tgparse",
            "xyfqzy", "zhuhai"
    };

    private void onUpdate() {
        if (updating) return;
        updating = true;
        tvHint.setText("正在同步最新节点（GitHub 最新 assets，最多 30 秒）…");
        new Thread(() -> {
            String note;
            try {
                int okProv = 0, totalNodes = 0;
                File pvDir = new File(Core.mihomoDir(this), "providers");
                if (pvDir.exists() || pvDir.mkdirs()) {
                    for (String pn : PROVIDER_NAMES) {
                        String raw = "https://raw.githubusercontent.com/yeco2656-jpg/freeair-android/main/assets/" + pn + ".yaml";
                        String body = Core.httpGet("https://gh-proxy.org/" + raw, 12000);
                        if (body == null || !body.contains("proxies:")) body = Core.httpGet(raw, 12000);
                        if (body == null || !body.contains("proxies:")) continue;
                        int cnt = 0;
                        for (String ln : body.split("\r?\n")) {
                            String tr = ln.trim();
                            if (tr.startsWith("name:") || tr.startsWith("- name:") || tr.startsWith("- {name:") || tr.startsWith("- { name:")) cnt++;
                        }
                        if (cnt <= 0) continue;
                        File dst = new File(pvDir, pn + ".yaml");
                        FileOutputStream fo = new FileOutputStream(dst);
                        fo.write(body.getBytes("UTF-8"));
                        fo.close();
                        okProv++;
                        totalNodes += cnt;
                    }
                }
                // 2026-12-24 v1.14.0：次等池（港澳台）也一起同步 —— 远端 assets/sec_<pn>.yaml → providers_secondary/<pn>.yaml
                int okSec = 0, secNodes = 0;
                File secDir = new File(Core.mihomoDir(this), "providers_secondary");
                if (secDir.exists() || secDir.mkdirs()) {
                    for (String pn : SECONDARY_NAMES) {
                        String raw = "https://raw.githubusercontent.com/yeco2656-jpg/freeair-android/main/assets/sec_" + pn + ".yaml";
                        String body = Core.httpGet("https://gh-proxy.org/" + raw, 12000);
                        if (body == null || !body.contains("proxies:")) body = Core.httpGet(raw, 12000);
                        if (body == null || !body.contains("proxies:")) continue;
                        int cnt = 0;
                        for (String ln : body.split("\r?\n")) {
                            String tr = ln.trim();
                            if (tr.startsWith("name:") || tr.startsWith("- name:") || tr.startsWith("- {name:") || tr.startsWith("- { name:")) cnt++;
                        }
                        if (cnt <= 0) continue;
                        File dst = new File(secDir, pn + ".yaml");
                        FileOutputStream fo = new FileOutputStream(dst);
                        fo.write(body.getBytes("UTF-8"));
                        fo.close();
                        okSec++;
                        secNodes += cnt;
                    }
                }
                if (okProv > 0) {
                    Core.log(this, "节点已从 GitHub 同步 " + okProv + " 源 / " + totalNodes + " 条（次等池 " + okSec + " 源 / " + secNodes + " 条）");
                    note = "节点已同步：正常池 " + okProv + " 源 / " + totalNodes + " 条，次等池（港澳台+Google误判）" + okSec + " 源 / " + secNodes + " 条。VPN 正开着的话：点「停止」再点「启动」生效。";
                } else {
                    note = "更新失败：拉不到最新节点（先点「启动」连上 VPN 再试一次，或等下次 APK 更新）";
                }
            } catch (Throwable t) {
                note = "更新失败：" + t;
            }
            updating = false;
            final String fn = note;
            ui.post(() -> tvHint.setText(fn));
        }).start();
    }

    private void onRetest() {
        if (testing || AirVpnService.state != AirVpnService.STATE_RUNNING) return;
        testing = true;
        tvHint.setText("正在给全部节点重新测速…");
        new Thread(() -> {
            String note = "测速失败：代理没响应";
            try {
                String grp = secondaryOn ? "FreeAirSecondary" : "FreeAir";   // v1.14.0：测当前正在用的那一组
                String u = Core.API + "/group/" + grp + "/delay?timeout=8000&url=" + Uri.encode("https://www.google.com/generate_204");
                String r = Core.httpGet(u, 25000);
                if (r != null) {
                    JSONObject j = new JSONObject(r);
                    int alive = j.length();
                    String now = "";
                    String t = Core.httpGet(Core.API + "/proxies/" + grp, 1500);
                    if (t != null) now = new JSONObject(t).optString("now", "");
                    note = "重新测速完成（" + (secondaryOn ? "次等池" : "正常池") + "）：" + alive + " 个节点有响应" + (now.length() > 0 ? "，当前用 " + displayName(now) : "");
                }
            } catch (Throwable t) {
                note = "测速失败：" + t;
            }
            final String fnote = note;
            testing = false;
            ui.post(() -> tvHint.setText(fnote));
        }).start();
    }

    /** 后台向 mihomo API 询问当前节点与延迟 */
    private void probeAsync() {
        if (probing) return;
        long now = System.currentTimeMillis();
        if (now - lastProbe < 1500) return;
        lastProbe = now;
        probing = true;
        new Thread(() -> {
            String nm = nodeNow;
            int dl = -1;
            try {
                // 2026-12-24 v1.14.0：先看外层 FreeAirOut 指的哪一组（FreeAir=正常池 / FreeAirSecondary=次等池）
                String grp = "FreeAir";
                String ot = Core.httpGet(Core.API + "/proxies/FreeAirOut", 1500);
                if (ot != null) {
                    String cur = new JSONObject(ot).optString("now", "");
                    if ("FreeAirSecondary".equals(cur)) grp = "FreeAirSecondary";
                }
                secondaryOn = "FreeAirSecondary".equals(grp);
                String t = Core.httpGet(Core.API + "/proxies/" + grp, 1500);
                if (t != null) {
                    JSONObject pj = new JSONObject(t);
                    nm = pj.optString("now", nm);
                    pinnedNow = pj.optString("fixed", "");
                }
                if (nm != null && nm.length() > 0) {
                    String u = Core.API + "/proxies/" + Uri.encode(nm) + "/delay?timeout=3000&url="
                            + Uri.encode("https://www.google.com/generate_204");
                    String d = Core.httpGet(u, 4000);
                    if (d != null) dl = new JSONObject(d).optInt("delay", -1);
                }
                String cf = Core.httpGet(Core.API + "/configs", 1200);
                if (cf != null) modeNow = new JSONObject(cf).optString("mode", modeNow);
            } catch (Throwable ignored) { }
            nodeNow = nm == null ? "" : nm;
            nodeDelay = dl;
            probing = false;
        }).start();
    }

    /** 进程被杀后重开时，从文件里读上次日志尾巴 */
    private String tailLogFile() {
        try {
            File f = new File(getFilesDir(), "freeair.log");
            if (!f.exists()) return "";
            long len = f.length();
            FileInputStream in = new FileInputStream(f);
            long skip = Math.max(0, len - 1600);
            long skipped = 0;
            while (skipped < skip) {
                long s = in.skip(skip - skipped);
                if (s <= 0) break;
                skipped += s;
            }
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            in.close();
            String s = new String(bo.toByteArray(), "UTF-8");
            String[] lines = s.split("\n");
            StringBuilder sb = new StringBuilder();
            int from = Math.max(0, lines.length - 8);
            for (int i = from; i < lines.length; i++) {
                if (sb.length() > 0) sb.append('\n');
                sb.append(lines[i]);
            }
            return sb.toString();
        } catch (Throwable t) {
            return "";
        }
    }

    /**
     * 2026-12-24 v1.14.0：次等池（港澳台节点）开关 —— 应急才开（轻量刷视频、能进就行），平时关走正常池。
     * 实现：mihomo API PUT /proxies/FreeAirOut {"name":"FreeAirSecondary"} 切到次等池；{"name":"FreeAir"} 切回正常池；
     * 切完给目标组测一轮速（/group/<组>/delay），url-test 立刻挑最快的活节点。
     */
    private void onSecondary() {
        if (AirVpnService.state != AirVpnService.STATE_RUNNING) { tvHint.setText("先启动 VPN 再切次等池。"); return; }
        final boolean toSec = !secondaryOn;
        tvHint.setText(toSec ? "正在切到次等池（港澳台节点）并测速…" : "正在切回正常池并测速…");
        new Thread(() -> {
            String note;
            try {
                String tgt = toSec ? "FreeAirSecondary" : "FreeAir";
                Core.httpPutJson(Core.API + "/proxies/FreeAirOut", "{\"name\":\"" + tgt + "\"}", 3000);
                Core.httpGet(Core.API + "/group/" + tgt + "/delay?timeout=8000&url="
                        + Uri.encode("https://www.google.com/generate_204"), 25000);
                String now = "";
                String g = Core.httpGet(Core.API + "/proxies/" + tgt, 1500);
                if (g != null) now = new JSONObject(g).optString("now", "");
                secondaryOn = toSec;
                note = toSec
                        ? ("次等池已开：走次等节点（港澳台/Google误判） · " + (now.length() > 0 ? displayName(now) : "选节点中") + "（用完记得再点一下关回正常池）")
                        : ("次等池已关：回正常池 · " + (now.length() > 0 ? displayName(now) : "选节点中"));
                Core.log(this, note);
            } catch (Throwable t) { note = "切次等池失败：" + t; }
            final String fn = note;
            ui.post(() -> tvHint.setText(fn));
        }).start();
    }

    /** 切分流模式：rule（国内直连/国外走节点） ↔ global（全部流量走节点） */
    private void onMode() {
        if (AirVpnService.state != AirVpnService.STATE_RUNNING) { tvHint.setText("先启动 VPN 再切换模式。"); return; }
        new Thread(() -> {
            String note;
            try {
                String cf = Core.httpGet(Core.API + "/configs", 2000);
                String cur = "rule";
                if (cf != null) cur = new JSONObject(cf).optString("mode", "rule");
                String tgt = "rule".equals(cur) ? "global" : "rule";
                Core.httpPatch(Core.API + "/configs", "{\"mode\":\"" + tgt + "\"}", 2500);
                modeNow = tgt;
                note = "global".equals(tgt) ? "已切到【全局代理】：所有流量都走节点（国内网站也绕路）" : "已切到【规则模式】：国内直连、国外走节点";
            } catch (Throwable t) { note = "切换模式失败：" + t; }
            final String fn = note;
            ui.post(() -> tvHint.setText(fn));
        }).start();
    }

    /** 选国家/地区（2026-12-20 v1.8.0）：输入国家名 → 只列该国节点（按最近测速延迟）→ 点一条固定切换 */
    private void onCountry() {
        if (AirVpnService.state != AirVpnService.STATE_RUNNING) {
            tvHint.setText("先启动 VPN，再按国家选节点。");
            return;
        }
        final android.widget.EditText et = new android.widget.EditText(this);
        et.setHint("如 日本 / JP / 美国 / US / 英国 / GB");
        new android.app.AlertDialog.Builder(this)
                .setTitle("输入国家/地区")
                .setView(et)
                .setPositiveButton("查最快节点", (d, w) -> showCountry(et.getText().toString()))
                .setNegativeButton("取消", null)
                .show();
    }

    private void showCountry(String q) {
        final Country.Info ci = Country.normalize(this, q);
        if (ci == null) {
            tvHint.setText("没认出「" + q + "」。试试：日本 / JP / 美国 / US / 英国 / GB");
            return;
        }
        tvHint.setText("正在查 " + ci.zh + " 的节点并测速（最多约 15 秒）…");
        new Thread(() -> {
            final java.util.List<String> labels = new java.util.ArrayList<>();
            final java.util.List<String> names = new java.util.ArrayList<>();
            String note = "";
            try {
                String gRaw = Core.httpGet(Core.API + "/proxies/FreeAir", 3000);
                if (gRaw == null) {
                    note = "读不到内核（VPN 没在跑？）";
                } else {
                    org.json.JSONArray all = new JSONObject(gRaw).optJSONArray("all");
                    final java.util.List<String> mine = new java.util.ArrayList<>();
                    if (all != null) {
                        for (int i = 0; i < all.length(); i++) {
                            String nm = all.optString(i, "");
                            Country.Info x = Country.ofNode(this, nm);
                            if (x != null && x.key.equals(ci.key)) mine.add(nm);
                        }
                    }
                    if (mine.isEmpty()) {
                        note = "当前节点池里没有 " + ci.zh + " 的节点";
                    } else {
                        // 触发这些节点所属 provider 的后台健康检查，再读最近测速快照
                        java.util.Map<String, String> pm = Guard.providerMap();
                        java.util.List<String> fired = new java.util.ArrayList<>();
                        for (String nm : mine) {
                            String pv = pm.get(nm);
                            if (pv != null && !fired.contains(pv)) { fired.add(pv); Guard.triggerProviderHealthcheck(pv); }
                        }
                        java.util.Map<String, Integer> snap = Guard.snapshotMap();
                        int aliveN = 0;
                        for (String nm : mine) if (snap.get(nm) != null) aliveN++;
                        for (int round = 0; round < 3 && aliveN == 0; round++) {
                            try { Thread.sleep(3000); } catch (InterruptedException ignored) { break; }
                            snap = Guard.snapshotMap();
                            aliveN = 0;
                            for (String nm : mine) if (snap.get(nm) != null) aliveN++;
                        }
                        java.util.List<String> alive = new java.util.ArrayList<>();
                        java.util.List<String> dead = new java.util.ArrayList<>();
                        for (String nm : mine) {
                            Integer d = snap.get(nm);
                            if (d != null && d > 0) alive.add(String.format(java.util.Locale.ROOT, "%06d", d) + "\t" + nm);
                            else dead.add(nm);
                        }
                        java.util.Collections.sort(alive);
                        labels.add("★ 自动（全局最快）");
                        names.add("");
                        for (String s : alive) {
                            labels.add(Integer.parseInt(s.substring(0, 6)) + " ms · " + displayName(s.substring(7)));
                            names.add(s.substring(7));
                        }
                        for (String nm : dead) {
                            labels.add("超时 · " + displayName(nm));
                            names.add(nm);
                        }
                        note = ci.flag + " " + ci.zh + "：" + alive.size() + " 个有响应 / 共 " + mine.size() + " 个 —— 点一条切换（★=恢复自动）";
                    }
                }
            } catch (Throwable t) {
                note = "查询失败：" + t;
            }
            final String fnote = note;
            final String[] items = labels.toArray(new String[0]);
            final String[] nmArr = names.toArray(new String[0]);
            ui.post(() -> {
                tvHint.setText(fnote);
                if (items.length == 0) return;
                new android.app.AlertDialog.Builder(MainActivity.this)
                        .setTitle(ci.flag + " " + ci.zh + " · 选节点")
                        .setItems(items, (d, which) -> {
                            final String pick = nmArr[which];
                            new Thread(() -> {
                                final String msg;
                                if (pick.length() == 0) {
                                    Guard.clearPinned();
                                    msg = "已恢复自动（全局最快）。";
                                } else {
                                    Guard.setPinned(pick);
                                    msg = "已固定：" + pick + " —— 慢了会自动换 " + ci.zh + " 里最快的";
                                }
                                ui.post(() -> tvHint.setText(msg));
                            }).start();
                        })
                        .show();
            });
        }).start();
    }

    /** 2026-12-22 v1.11.0：把节点名里的 "|" 换成 " · "，让来源/地区/名称一眼认得 */
    private static String displayName(String nm) {
        if (nm == null) return "";
        return nm.replace("|", " · ");
    }

    /** 全部节点：列当前节点池所有节点（有响应按延迟排前，超时排后），带搜索框；点一条固定，★ 恢复自动 */
    private void onAllNodes() {
        if (AirVpnService.state != AirVpnService.STATE_RUNNING) {
            tvHint.setText("先启动 VPN，再看全部节点。");
            return;
        }
        tvHint.setText("正在读取全部节点…");
        new Thread(() -> {
            final List<String> labels = new ArrayList<>();
            final List<String> names = new ArrayList<>();
            String note = "";
            try {
                String gRaw = Core.httpGet(Core.API + "/proxies/FreeAir", 4000);
                if (gRaw == null) {
                    note = "读不到内核（VPN 没在跑？）";
                } else {
                    JSONArray all = new JSONObject(gRaw).optJSONArray("all");
                    Map<String, Integer> snap = Guard.snapshotMap();
                    List<String[]> ok = new ArrayList<>();
                    List<String[]> dead = new ArrayList<>();
                    if (all != null) {
                        for (int i = 0; i < all.length(); i++) {
                            String nm = all.optString(i, "");
                            if (nm.length() == 0) continue;
                            Integer d = snap.get(nm);
                            String lab = displayName(nm);
                            if (d != null && d > 0) {
                                ok.add(new String[]{ String.format(Locale.ROOT, "%06d", d), String.valueOf(d), lab, nm });
                            } else {
                                dead.add(new String[]{ "999999", "", lab, nm });
                            }
                        }
                    }
                    Collections.sort(ok, (a, b) -> a[0].compareTo(b[0]));
                    Collections.sort(dead, (a, b) -> a[2].compareTo(b[2]));
                    int total = ok.size() + dead.size();
                    if (total == 0) {
                        // v1.12.0 空态文案：节点池为空时明确告诉用户下一步，不弹空列表
                        note = "节点池是空的：先点「更新节点」从电脑端同步，或点「导入新节点」；都没有就等电脑端下次刷新后再同步。";
                    } else {
                        labels.add("★ 自动（全局最快）");
                        names.add("");
                        for (String[] x : ok) { labels.add(x[1] + " ms · " + x[2]); names.add(x[3]); }
                        for (String[] x : dead) { labels.add("超时 · " + x[2]); names.add(x[3]); }
                        note = "共 " + total + " 个节点，有响应 " + ok.size() + " 个 —— 点一条固定（★ = 恢复自动）";
                    }
                }
            } catch (Throwable t) {
                note = "读取失败：" + t;
            }
            final String fnote = note;
            final String[] labelsArr = labels.toArray(new String[0]);
            final String[] namesArr = names.toArray(new String[0]);
            ui.post(() -> {
                tvHint.setText(fnote);
                if (labelsArr.length == 0) {
                    Toast.makeText(this, fnote, Toast.LENGTH_LONG).show();
                    return;
                }
                showAllNodesDialog(labelsArr, namesArr);
            });
        }).start();
    }

    /** v1.12.0：系统设置引导 —— 始终开启 VPN / 锁定（屏蔽非 VPN 连接）+ 电池优化白名单 */
    private void onSysGuide() {
        String msg = "想长期挂着不断线，建议开这三项：\n\n"
                + "① 始终开启的 VPN：设置 → 网络和互联网 → VPN → FreeAir 右边的齿轮 → 打开「始终开启的 VPN」\n"
                + "   （Android 12+ 可能叫「常驻 VPN」）\n"
                + "② 锁定：同一页打开「屏蔽未使用 VPN 的连接」（部分机型叫「锁定」）——VPN 掉线时自动断网，防流量裸奔\n"
                + "③ 电池：电池优化里把 FreeAir 设为「不受限制 / 允许后台运行」，并在最近任务里点锁定\n\n"
                + "点下面按钮会直接打开对应系统页面（各品牌 ROM 文案略有差异）。";
        AlertDialog.Builder b = new AlertDialog.Builder(this)
                .setTitle("保持连接 · 系统设置")
                .setMessage(msg)
                .setPositiveButton("打开 VPN 设置", (d, w) -> openSystemPage(new Intent(Settings.ACTION_VPN_SETTINGS), new Intent(Settings.ACTION_WIRELESS_SETTINGS)))
                .setNeutralButton("电池优化设置", (d, w) -> {
                    try {
                        Intent i = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + getPackageName()));
                        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        startActivity(i);
                    } catch (Throwable t) {
                        openSystemPage(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS), new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName())));
                    }
                })
                .setNegativeButton("关闭", null);
        b.show();
    }

    private void openSystemPage(Intent first, Intent fallback) {
        try {
            first.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(first);
        } catch (Throwable t) {
            try {
                fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(fallback);
            } catch (Throwable t2) {
                Toast.makeText(this, "打不开系统设置，请手动到系统「设置 → VPN」里找 FreeAir。", Toast.LENGTH_LONG).show();
            }
        }
    }

    private void showAllNodesDialog(final String[] labels, final String[] names) {
        final LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = Math.max(12, (int) (14 * getResources().getDisplayMetrics().density));
        box.setPadding(pad, pad / 2, pad, 0);
        final EditText et = new EditText(this);
        et.setHint("筛选：日本 / 香港 / 官方 / ClashSubURL");
        box.addView(et);
        final ListView lv = new ListView(this);
        final ArrayAdapter<String> ad = new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, new ArrayList<String>());
        lv.setAdapter(ad);
        box.addView(lv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                (int) (420 * getResources().getDisplayMetrics().density)));
        final List<String> fl = new ArrayList<>();
        final List<String> fn = new ArrayList<>();
        final NodeFilterWatcher fw = new NodeFilterWatcher(et, ad, fl, fn, labels, names);
        et.addTextChangedListener(fw);
        fw.refill();
        final AlertDialog dlg = new AlertDialog.Builder(this)
                .setTitle("全部节点 · 点一条固定")
                .setView(box)
                .setNegativeButton("关闭", null)
                .create();
        lv.setOnItemClickListener((parent, view, pos, id) -> {
            final String pick = fn.get(pos);
            new Thread(() -> {
                final String msg;
                if (pick.length() == 0) {
                    Guard.clearPinned();
                    msg = "已恢复自动（全局最快）。";
                } else {
                    Guard.setPinned(pick);
                    msg = "已固定：" + displayName(pick) + " —— 慢了会自动换同国最快的";
                }
                ui.post(() -> tvHint.setText(msg));
            }).start();
            dlg.dismiss();
        });
        dlg.show();
    }

    /** 全部节点弹窗的搜索框监听（命名内部类，避免 d8 对匿名内部类的 internal error） */
    private static final class NodeFilterWatcher implements TextWatcher {
        private final EditText et;
        private final ArrayAdapter<String> ad;
        private final List<String> fl;
        private final List<String> fn;
        private final String[] labels;
        private final String[] names;

        NodeFilterWatcher(EditText et, ArrayAdapter<String> ad, List<String> fl, List<String> fn,
                          String[] labels, String[] names) {
            this.et = et;
            this.ad = ad;
            this.fl = fl;
            this.fn = fn;
            this.labels = labels;
            this.names = names;
        }

        void refill() {
            String q = et.getText().toString().trim().toLowerCase(Locale.ROOT);
            fl.clear();
            fn.clear();
            ad.clear();
            for (int i = 0; i < labels.length; i++) {
                if (q.length() == 0 || labels[i].toLowerCase(Locale.ROOT).contains(q)) {
                    fl.add(labels[i]);
                    fn.add(names[i]);
                }
            }
            ad.addAll(fl);
            ad.notifyDataSetChanged();
        }

        @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
        @Override public void onTextChanged(CharSequence s, int start, int before, int count) { refill(); }
        @Override public void afterTextChanged(Editable s) { }
    }

    private static String fmtRate(double bps) {
        if (bps < 1024) return String.format("%.0f B/s", bps);
        if (bps < 1048576) return String.format("%.1f KB/s", bps / 1024.0);
        return String.format("%.2f MB/s", bps / 1048576.0);
    }

    private void updateUi() {
        int st = AirVpnService.state;
        if (st == AirVpnService.STATE_RUNNING) {
            tvStatus.setText("已连接");
            tvStatus.setTextColor(Color.parseColor("#16A34A"));
            btnToggle.setText("停止");
            btnRetest.setEnabled(true);
            String s = "节点 " + (nodeNow.length() > 0 ? displayName(nodeNow) : "…");
            if (nodeDelay > 0) s += " · " + nodeDelay + " ms";
            if (pinnedNow.length() > 0) s += " · 已固定";
            if (secondaryOn) s += " · 次等池(港澳台/误判)";
            s += "\n国内直连 · 国外走节点 · 全部流量已接管";
            tvNode.setText(s);
        } else if (st == AirVpnService.STATE_CONNECTING) {
            tvStatus.setText("正在连接…");
            tvStatus.setTextColor(Color.parseColor("#0F172A"));
            btnToggle.setText("取消");
            btnRetest.setEnabled(false);
            tvNode.setText(AirVpnService.stage.length() > 0 ? AirVpnService.stage : "准备中…");
        } else if (st == AirVpnService.STATE_ERROR) {
            tvStatus.setText("连接失败");
            tvStatus.setTextColor(Color.parseColor("#DC2626"));
            btnToggle.setText("重试");
            btnRetest.setEnabled(false);
            tvNode.setText("失败原因：" + AirVpnService.message + "\n把下面几行日志截图发我");
        } else {
            tvStatus.setText("未连接");
            tvStatus.setTextColor(Color.parseColor("#0F172A"));
            btnToggle.setText("启动");
            btnRetest.setEnabled(false);
            tvNode.setText("点下面的按钮开始");
        }
        String lt = Core.logText();
        if (lt.length() == 0) lt = tailLogFile();
        if (!lt.equals(tvLog.getText().toString())) tvLog.setText(lt);
        btnMode.setText("global".equals(modeNow) ? "模式:全局" : "模式:规则");
        btnSecondary.setText(secondaryOn ? "次等池:开" : "次等池:关");
        if (st == AirVpnService.STATE_RUNNING) {
            long rx = TrafficStats.getTotalRxBytes();
            long tx = TrafficStats.getTotalTxBytes();
            long nowT = System.currentTimeMillis();
            if (lastT > 0 && nowT > lastT && rx >= lastRx && tx >= lastTx) {
                double dt = (nowT - lastT) / 1000.0;
                tvSpeed.setText("↑ " + fmtRate((tx - lastTx) / dt) + "   ↓ " + fmtRate((rx - lastRx) / dt));
            }
            lastRx = rx; lastTx = tx; lastT = nowT;
        } else { lastT = 0; tvSpeed.setText(""); }
    }
}