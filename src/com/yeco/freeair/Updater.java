package com.yeco.freeair;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.content.pm.SigningInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.URL;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.spec.X509EncodedKeySpec;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 应用内自动更新（v1.10.0 新增）。
 *
 * 流程：查 GitHub 最新 Release（api.github.com/repos/yeco2656-jpg/freeair-android/releases/latest）
 *      → 比较版本（release 正文里的 versionCode 优先，否则比 tag 的 semver）
 *      → 用户点「立即更新」后下载 APK（断点续传）→ 校验大小 + GitHub 的 sha256 digest
 *      → 校验包名/签名证书/versionCode（必须是同签名的更大版本）→ 调系统安装器。
 *
 * 网络三路回退（App 自己被 addDisallowedApplication 排除在 VPN 外）：
 *   ① VPN 运行中：走本机 mihomo 的 SOCKS5 127.0.0.1:10808（借隧道出网）
 *   ② 直连 GitHub
 *   ③ gh-proxy.org 前缀镜像
 * 纯逻辑 + 状态机，不碰 UI；MainActivity 监听 Listener 刷新角标/弹窗。
 */
final class Updater {
    static final String REPO = "yeco2656-jpg/freeair-android";
    static final String API_LATEST = "https://api.github.com/repos/" + REPO + "/releases/latest";
    static final String MIRROR = "https://gh-proxy.org/";
    static final String APK_MIME = "application/vnd.android.package-archive";
    /** 自动检查最小间隔：6 小时（只在前台触发，无常驻、无定时器） */
    static final long AUTO_GAP_MS = 6L * 3600L * 1000L;
    static final String PREFS = "updater";
    /**
     * v1.12.0：内置 Release 离线验签公钥（ECDSA P-256 / SHA256withECDSA，X.509 SubjectPublicKeyInfo base64）。
     * 私钥只在电脑 D:\Tools\FreeAir\keys\ 本地保存，绝不进仓库；每次发布用 ReleaseSigTool 对 APK 全文件签名，
     * 签名写进 Release 正文的 apkSig=...；App 下载完成后用本公钥离线验签（即使 GitHub 被篡改 digest 也换不了 APK）。
     */
    static final String RELEASE_PUB_KEY_B64 = "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEVYsZvxR5JAASSEWn9wJAdmpIw+id3DDoCiOJodbiLNlQFfs2RhHsnZuMfjUKYWWJFiT9Qe/BTtLfRGIog2mJYw==";

    static final int S_IDLE = 0;        // 还没查过 / 查失败
    static final int S_CHECKING = 1;
    static final int S_UP_TO_DATE = 2;
    static final int S_HAS_UPDATE = 3;
    static final int S_DOWNLOADING = 4;
    static final int S_DOWNLOADED = 5;

    interface Listener { void onUpdaterChanged(); }

    static volatile int state = S_IDLE;
    static volatile String latestTag = "";
    static volatile String latestName = "";
    static volatile String latestNotes = "";
    static volatile String apkUrl = "";
    static volatile String apkName = "";
    static volatile String sha256 = "";
    static volatile String apkSig = "";
    static volatile long apkSize = 0;
    static volatile int progress = 0;          // 0..100
    static volatile String apkPath = "";
    static volatile long lastCheckAt = 0;
    static volatile boolean checking = false;
    static volatile boolean downloading = false;
    private static volatile boolean cancelRequested = false;
    private static volatile String notice = "";
    private static volatile Listener listener;
    private static Context app;
    private static volatile boolean inited = false;

    private Updater() { }

    // ---------------- 生命周期 ----------------
    static synchronized void init(Context c) {
        if (inited) return;
        inited = true;
        app = c.getApplicationContext();
        SharedPreferences sp = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        lastCheckAt = sp.getLong("last_check", 0);
        latestTag = sp.getString("tag", "");
        latestName = sp.getString("name", "");
        latestNotes = sp.getString("notes", "");
        apkUrl = sp.getString("url", "");
        apkName = sp.getString("apk_name", "");
        sha256 = sp.getString("sha256", "");
        apkSig = sp.getString("apk_sig", "");
        apkSize = sp.getLong("apk_size", 0);

        boolean pending = latestTag.length() > 0 && newerThanLocal(app);
        if (pending) {
            File apk = new File(updateDir(app), sanitize(apkName));
            if (apk.exists() && verifyApk(app, apk) && verifyReleaseSig(apk)) {
                apkPath = apk.getAbsolutePath();
                state = S_DOWNLOADED;
            } else {
                state = S_HAS_UPDATE;
            }
        } else {
            state = lastCheckAt > 0 ? S_UP_TO_DATE : S_IDLE;
        }
        // 没有待安装的新版就把 files/update 里的旧安装包清掉（升级完成后不留 25 MB 垃圾）
        cleanupOld(pending ? apkName : "");
    }

    static void setListener(Listener l) {
        listener = l;
        notifyChanged();
    }

    static void notifyChanged() {
        final Listener l = listener;
        if (l == null) return;
        new Handler(Looper.getMainLooper()).post(() -> {
            try { l.onUpdaterChanged(); } catch (Throwable ignored) { }
        });
    }

    /** 取走一次性提示文案（Toast 用），没有则返回空串 */
    static String takeNotice() {
        String s = notice;
        notice = "";
        return s;
    }

    // ---------------- 版本工具 ----------------
    static String versionName(Context c) {
        try { return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName; }
        catch (Throwable t) { return "0"; }
    }

    static long versionCode(Context c) {
        try {
            PackageManager pm = c.getPackageManager();
            PackageInfo pi = pm.getPackageInfo(c.getPackageName(), 0);
            if (Build.VERSION.SDK_INT >= 28) return Api28.longCode(pi);
            return pi.versionCode;
        } catch (Throwable t) { return 0; }
    }

    /** release 正文里写了 versionCode N 就以它为准（最可靠）；没写返回 -1 */
    static int parseVersionCode(String notes) {
        if (notes == null) return -1;
        Matcher m = Pattern.compile("(?i)versionCode\\s*[:=：]?\\s*(\\d+)").matcher(notes);
        if (m.find()) {
            try { return Integer.parseInt(m.group(1)); } catch (Throwable ignored) { }
        }
        return -1;
    }

    static String stripV(String tag) {
        if (tag == null) return "";
        tag = tag.trim();
        if (tag.startsWith("v") || tag.startsWith("V")) return tag.substring(1);
        return tag;
    }

    /** semver 比较：a>b 返回 1，相等 0，小于 -1 */
    static int compareSemver(String a, String b) {
        String[] pa = stripV(a).split("[^0-9]+");
        String[] pb = stripV(b).split("[^0-9]+");
        int n = Math.max(pa.length, pb.length);
        for (int i = 0; i < n; i++) {
            int x = 0, y = 0;
            try { if (i < pa.length && pa[i].length() > 0) x = Integer.parseInt(pa[i]); } catch (Throwable ignored) { }
            try { if (i < pb.length && pb[i].length() > 0) y = Integer.parseInt(pb[i]); } catch (Throwable ignored) { }
            if (x != y) return x > y ? 1 : -1;
        }
        return 0;
    }

    private static boolean newerThanLocal(Context c) {
        int rc = parseVersionCode(latestNotes);
        if (rc > 0) return rc > versionCode(c);
        return compareSemver(latestTag, versionName(c)) > 0;
    }

    static int compareWithLocal(Context c, String tag) {
        // 给 UI/调试用：返回 1 表示 tag 比本机新
        return compareSemver(tag, versionName(c));
    }

    static String sanitize(String name) {
        if (name == null) return "FreeAir-update.apk";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < name.length(); i++) {
            char ch = name.charAt(i);
            if ((ch >= 'a' && ch <= 'z') || (ch >= 'A' && ch <= 'Z') || (ch >= '0' && ch <= '9')
                    || ch == '.' || ch == '_' || ch == '-') sb.append(ch);
        }
        String s = sb.toString();
        if (s.length() == 0 || !s.endsWith(".apk")) s = "FreeAir-update.apk";
        return s;
    }

    static File updateDir(Context c) {
        File d = new File(c.getFilesDir(), "update");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    private static void cleanupOld(String keepName) {
        try {
            File[] fs = updateDir(app).listFiles();
            if (fs == null) return;
            String keep = sanitize(keepName);
            for (File f : fs) {
                if (f.getName().equals(keep) || f.getName().equals(keep + ".part")) continue;
                if (f.isFile()) f.delete();
            }
        } catch (Throwable ignored) { }
    }

    // ---------------- 检查更新 ----------------
    /** manual=true 时结束后会留一条 notice；force=true 忽略 6 小时节流 */
    static void check(Context c, boolean manual, boolean force) {
        if (app == null) init(c);
        if (checking || downloading) return;
        long now = System.currentTimeMillis();
        if (!force && lastCheckAt > 0 && now - lastCheckAt < AUTO_GAP_MS) return;
        checking = true;
        state = S_CHECKING;
        notifyChanged();
        new Thread(() -> doCheck(manual), "freeair-update-check").start();
    }

    private static void doCheck(boolean manual) {
        String err = "";
        String lastUrl = "";
        try {
            boolean vpn = AirVpnService.state == AirVpnService.STATE_RUNNING;
            List<String> urls = new ArrayList<>();
            List<Boolean> viaSocks = new ArrayList<>();
            if (vpn) { urls.add(API_LATEST); viaSocks.add(true); }
            urls.add(API_LATEST); viaSocks.add(false);
            urls.add(MIRROR + API_LATEST); viaSocks.add(false);

            JSONObject rel = null;
            for (int i = 0; i < urls.size() && rel == null; i++) {
                String body = httpGetText(urls.get(i), viaSocks.get(i), 5000, 9000);
                if (body == null) { err = "连不上更新服务器"; continue; }
                try {
                    JSONObject j = new JSONObject(body);
                    if (j.optString("tag_name", "").length() > 0) rel = j;
                    else err = "更新接口返回异常";
                } catch (Throwable t) { err = "更新信息解析失败"; }
            }
            if (rel == null) {
                if (manual) notice = "检查更新失败：" + err + "（可稍后再试）";
                state = latestTag.length() > 0 && newerThanLocal(app) ? S_HAS_UPDATE : S_IDLE;
                return;
            }
            String tag = rel.optString("tag_name", "");
            String name = rel.optString("name", "");
            String notes = rel.optString("body", "");
            JSONObject pick = null;
            JSONArray assets = rel.optJSONArray("assets");
            if (assets != null) {
                for (int i = 0; i < assets.length(); i++) {
                    JSONObject a = assets.optJSONObject(i);
                    if (a == null) continue;
                    String an = a.optString("name", "");
                    if (an.endsWith(".apk")) { pick = a; break; }
                }
            }
            latestTag = tag;
            latestName = name;
            latestNotes = notes;
            if (pick != null) {
                apkName = pick.optString("name", "");
                apkUrl = pick.optString("browser_download_url", "");
                apkSize = pick.optLong("size", 0);
                String dg = pick.optString("digest", "");
                sha256 = dg.startsWith("sha256:") ? dg.substring(7) : "";
            } else {
                apkName = ""; apkUrl = ""; apkSize = 0; sha256 = ""; apkSig = "";
            }
            Matcher sm = Pattern.compile("(?i)apkSig\\s*[:=]\\s*([A-Za-z0-9+/=]+)").matcher(notes == null ? "" : notes);
            apkSig = sm.find() ? sm.group(1) : "";
            lastCheckAt = System.currentTimeMillis();
            SharedPreferences.Editor ed = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit();
            ed.putLong("last_check", lastCheckAt)
              .putString("tag", latestTag).putString("name", latestName).putString("notes", latestNotes)
              .putString("url", apkUrl).putString("apk_name", apkName).putString("sha256", sha256)
              .putString("apk_sig", apkSig)
              .putLong("apk_size", apkSize).apply();
            cleanupOld(apkName);

            boolean newer = newerThanLocal(app);
            if (newer) {
                File apk = new File(updateDir(app), sanitize(apkName));
                if (apk.exists() && verifyApk(app, apk) && verifyReleaseSig(apk)) {
                    apkPath = apk.getAbsolutePath();
                    state = S_DOWNLOADED;
                    if (manual) notice = "新版本 " + tag + " 已下载，点「安装」";
                } else {
                    state = S_HAS_UPDATE;
                    if (manual) notice = "发现新版本 " + tag;
                }
            } else {
                state = S_UP_TO_DATE;
                if (manual) notice = "已是最新版本 v" + versionName(app);
            }
        } catch (Throwable t) {
            if (manual) notice = "检查更新失败：" + t;
            state = latestTag.length() > 0 && newerThanLocal(app) ? S_HAS_UPDATE : S_IDLE;
        } finally {
            checking = false;
            notifyChanged();
        }
    }

    // ---------------- 下载 ----------------
    static void download(Context c) {
        if (app == null) init(c);
        if (downloading || apkUrl.length() == 0) return;
        downloading = true;
        cancelRequested = false;
        progress = 0;
        state = S_DOWNLOADING;
        notifyChanged();
        new Thread(() -> doDownload(), "freeair-update-dl").start();
    }

    static void cancelDownload() {
        if (!downloading) return;
        cancelRequested = true;
        if (state == S_DOWNLOADING) { state = S_HAS_UPDATE; notice = "已取消下载"; }
        notifyChanged();
    }

    private static void doDownload() {
        String err = "";
        try {
            File dir = updateDir(app);
            String fname = sanitize(apkName);
            File dst = new File(dir, fname);
            File part = new File(dir, fname + ".part");
            long total = apkSize;

            boolean vpn = AirVpnService.state == AirVpnService.STATE_RUNNING;
            List<String> urls = new ArrayList<>();
            List<Boolean> socks = new ArrayList<>();
            if (vpn) { urls.add(apkUrl); socks.add(true); }
            urls.add(apkUrl); socks.add(false);
            urls.add(MIRROR + apkUrl); socks.add(false);

            boolean ok = false;
            for (int i = 0; i < urls.size() && !ok; i++) {
                if (cancelRequested) break;
                if (part.exists() && total > 0 && part.length() == total) {
                    if (verifyPart(part)) { ok = true; break; }
                    part.delete();
                }
                int r = downloadOne(urls.get(i), socks.get(i), part, total);
                if (r == -1) break;                 // 用户取消
                if (r == 1) ok = true; else err = "下载失败（网络不通或校验不通过）";
            }
            if (cancelRequested) {
                downloading = false;
                return;
            }
            if (!ok) {
                downloading = false;
                state = S_HAS_UPDATE;
                notice = "下载更新失败：" + err;
                return;
            }
            if (part.exists() && !verifyPart(part)) {
                part.delete();
                downloading = false;
                state = S_HAS_UPDATE;
                notice = "下载更新失败：安装包校验不通过（sha256 不符）";
                return;
            }
            if (dst.exists()) dst.delete();
            if (!part.renameTo(dst)) {
                downloading = false;
                state = S_HAS_UPDATE;
                notice = "下载更新失败：无法保存安装包";
                return;
            }
            if (!verifyApk(app, dst)) {
                dst.delete();
                downloading = false;
                state = S_HAS_UPDATE;
                String why = verifyFail;
                notice = "下载更新失败：安装包校验不通过（" + (why != null && why.length() > 0 ? why : "包名/签名/版本") + "）";
                return;
            }
            if (!verifyReleaseSig(dst)) {
                dst.delete();
                downloading = false;
                state = S_HAS_UPDATE;
                String why2 = sigFail;
                notice = "下载更新失败：离线签名校验不通过（" + (why2 != null && why2.length() > 0 ? why2 : "apkSig") + "）";
                return;
            }
            apkPath = dst.getAbsolutePath();
            progress = 100;
            downloading = false;
            state = S_DOWNLOADED;
            notice = "下载完成，正在调起安装…";
        } catch (Throwable t) {
            downloading = false;
            state = S_HAS_UPDATE;
            notice = "下载更新失败：" + t;
        } finally {
            notifyChanged();
        }
    }

    private static boolean verifyPart(File part) {
        if (!part.exists() || part.length() == 0) return false;
        if (apkSize > 0 && part.length() != apkSize) return false;
        if (sha256 != null && sha256.length() == 64) {
            try {
                MessageDigest md = MessageDigest.getInstance("SHA-256");
                FileInputStream in = new FileInputStream(part);
                byte[] buf = new byte[65536];
                int n;
                while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
                in.close();
                StringBuilder sb = new StringBuilder();
                for (byte b : md.digest()) sb.append(String.format(Locale.ROOT, "%02x", b));
                return sb.toString().equalsIgnoreCase(sha256);
            } catch (Throwable t) { return false; }
        }
        return apkSize > 0;
    }

    /** @return 1 成功；0 失败；-1 用户取消 */
    private static int downloadOne(String urlStr, boolean useSocks, File part, long total) {
        HttpURLConnection conn = null;
        FileOutputStream fo = null;
        try {
            URL u = new URL(urlStr);
            conn = useSocks ? (HttpURLConnection) u.openConnection(socksProxy()) : (HttpURLConnection) u.openConnection();
            conn.setInstanceFollowRedirects(true);
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(30000);
            conn.setRequestProperty("User-Agent", "FreeAir-Android/" + versionName(app));
            conn.setRequestProperty("Accept", "*/*");
            long have = part.exists() ? part.length() : 0;
            if (have > 0) conn.setRequestProperty("Range", "bytes=" + have + "-");
            int code = conn.getResponseCode();
            if (code == 416) { part.delete(); return 0; }
            if (code != 200 && code != 206) return 0;
            boolean append = (code == 206 && have > 0);
            if (!append) have = 0;
            long len = conn.getContentLengthLong();
            if (total <= 0) total = append ? (have + len) : len;
            if (total <= 0) total = apkSize;
            InputStream in = conn.getInputStream();
            fo = new FileOutputStream(part, append);
            byte[] buf = new byte[65536];
            int n;
            long written = have;
            long lastNotify = 0;
            while ((n = in.read(buf)) > 0) {
                if (cancelRequested) { fo.flush(); fo.close(); fo = null; return -1; }
                fo.write(buf, 0, n);
                written += n;
                if (total > 0) {
                    int p = (int) Math.min(99, written * 100 / total);
                    if (p != progress) progress = p;
                }
                long now = System.currentTimeMillis();
                if (now - lastNotify > 400) { lastNotify = now; notifyChanged(); }
            }
            fo.flush();
            fo.close();
            fo = null;
            if (total > 0 && part.length() < total) return 0;   // 没下完，留给下一路续传
            if (total > 0 && part.length() > total) { part.delete(); return 0; }
            if (!verifyPart(part)) { part.delete(); return 0; }
            return 1;
        } catch (Throwable t) {
            return 0;
        } finally {
            try { if (fo != null) fo.close(); } catch (Throwable ignored) { }
            if (conn != null) conn.disconnect();
        }
    }

    private static Proxy socksProxy() {
        return new Proxy(Proxy.Type.SOCKS, new InetSocketAddress("127.0.0.1", Core.SOCKS_PORT));
    }

    // ---------------- HTTP（支持 SOCKS / 直连） ----------------
    private static String httpGetText(String urlStr, boolean useSocks, int connectMs, int readMs) {
        HttpURLConnection conn = null;
        try {
            URL u = new URL(urlStr);
            conn = useSocks ? (HttpURLConnection) u.openConnection(socksProxy()) : (HttpURLConnection) u.openConnection();
            conn.setInstanceFollowRedirects(true);
            conn.setConnectTimeout(connectMs);
            conn.setReadTimeout(readMs);
            conn.setRequestProperty("User-Agent", "FreeAir-Android/" + versionName(app));
            conn.setRequestProperty("Accept", "application/vnd.github+json");
            conn.setRequestProperty("X-GitHub-Api-Version", "2022-11-28");
            if (conn.getResponseCode() != 200) return null;
            InputStream in = conn.getInputStream();
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            in.close();
            return new String(bo.toByteArray(), "UTF-8");
        } catch (Throwable t) {
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    // ---------------- 安装 ----------------
    static void install(Context c) {
        if (apkPath == null || apkPath.length() == 0) return;
        File f = new File(apkPath);
        if (!f.exists()) {
            state = S_HAS_UPDATE;
            notice = "安装包不见了，请重新下载";
            notifyChanged();
            return;
        }
        PackageManager pm = c.getPackageManager();
        if (Build.VERSION.SDK_INT >= 26 && !pm.canRequestPackageInstalls()) {
            notice = "请先允许 FreeAir「安装未知应用」，返回后再点更新按钮";
            notifyChanged();
            try {
                Intent s = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + c.getPackageName()));
                s.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                c.startActivity(s);
            } catch (Throwable t) { }
            return;
        }
        try {
            Uri uri = UpdateProvider.uriFor(f);
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(uri, APK_MIME);
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            c.startActivity(i);
        } catch (Throwable t) {
            notice = "调起系统安装器失败：" + t;
            notifyChanged();
        }
    }

    // ---------------- 离线签名校验（v1.12.0：内置 EC 公钥验 Release 正文的 apkSig） ----------------
    static volatile String sigFail = "";

    static boolean verifyReleaseSig(File apk) {
        sigFail = "";
        try {
            if (apk == null || !apk.exists()) { sigFail = "安装包不在"; return false; }
            String sigTxt = apkSig == null ? "" : apkSig.trim();
            if (sigTxt.length() == 0) { sigFail = "Release 正文缺少 apkSig 离线签名"; return false; }
            byte[] sigBytes = Base64.decode(sigTxt, Base64.DEFAULT);
            byte[] pubBytes = Base64.decode(RELEASE_PUB_KEY_B64, Base64.DEFAULT);
            PublicKey pk = KeyFactory.getInstance("EC").generatePublic(new X509EncodedKeySpec(pubBytes));
            java.security.Signature s = java.security.Signature.getInstance("SHA256withECDSA");
            s.initVerify(pk);
            FileInputStream in = new FileInputStream(apk);
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) s.update(buf, 0, n);
            in.close();
            if (!s.verify(sigBytes)) { sigFail = "离线签名不符（APK 未通过内置公钥验签，可能被篡改）"; return false; }
            return true;
        } catch (Throwable t) {
            sigFail = "离线签名校验异常 " + t.getClass().getSimpleName();
            return false;
        }
    }

    // ---------------- APK 校验（包名 + 签名 + versionCode） ----------------
    /** 上一次 verifyApk 失败的具体原因（给用户提示/日志排查用；成功时清空） */
    static volatile String verifyFail = "";

    static boolean verifyApk(Context c, File apk) {
        verifyFail = "";
        try {
            PackageManager pm = c.getPackageManager();
            // 2026-12-22：读"已安装包"和"APK 文件"都必须同时带 GET_SIGNATURES！
            // 系统 getPackageArchiveInfo 只在 flags 含 GET_SIGNATURES 时才去 collectCertificates；
            // 只传 GET_SIGNING_CERTIFICATES 会拿到空签名 → 永远"校验不通过（包名/签名/版本）"。
            PackageInfo self = pm.getPackageInfo(c.getPackageName(),
                    PackageManager.GET_SIGNING_CERTIFICATES | PackageManager.GET_SIGNATURES);
            byte[] own = signerDigest(self);
            if (own == null) { verifyFail = "本机应用签名读不到"; return false; }
            PackageInfo arc = archiveInfoCompat(pm, apk);
            if (arc == null) { verifyFail = "安装包解析失败"; return false; }
            if (!c.getPackageName().equals(arc.packageName)) { verifyFail = "包名不符"; return false; }
            long arcCode = Build.VERSION.SDK_INT >= 28 ? Api28.longCode(arc) : arc.versionCode;
            if (arcCode <= versionCode(c)) { verifyFail = "版本号未升（安装包 " + arcCode + " ≤ 本机）"; return false; }
            byte[] other = signerDigest(arc);
            if (other == null) { verifyFail = "安装包签名读不到"; return false; }
            if (!MessageDigest.isEqual(own, other)) { verifyFail = "签名证书不一致"; return false; }
            return true;
        } catch (Throwable t) {
            verifyFail = "校验异常 " + t.getClass().getSimpleName();
            return false;
        }
    }

    /** 解析 APK 文件：先试 新+旧 双 flag；拿不到签名再用纯 GET_SIGNATURES 兜底（覆盖各版本 ROM 的差异） */
    private static PackageInfo archiveInfoCompat(PackageManager pm, File apk) {
        PackageInfo best = null;
        if (Build.VERSION.SDK_INT >= 28) {
            try {
                PackageInfo p = Api28.archiveInfo(pm, apk);
                if (p != null) { best = p; if (signerDigest(p) != null) return p; }
            } catch (Throwable t) { /* fallthrough */ }
        }
        try {
            @SuppressWarnings("deprecation")
            PackageInfo q = pm.getPackageArchiveInfo(apk.getAbsolutePath(), PackageManager.GET_SIGNATURES);
            if (q != null && (best == null || signerDigest(q) != null)) return q;
        } catch (Throwable t) { /* ignore */ }
        return best;
    }

    private static byte[] signerDigest(PackageInfo pi) {
        try {
            if (pi == null) return null;
            Signature[] sigs = null;
            if (Build.VERSION.SDK_INT >= 28) sigs = Api28.signers(pi);
            if (sigs == null || sigs.length == 0) sigs = pi.signatures;   // 旧字段兜底（需请求 GET_SIGNATURES）
            if (sigs == null || sigs.length == 0) return null;
            return MessageDigest.getInstance("SHA-256").digest(sigs[0].toByteArray());
        } catch (Throwable t) { return null; }
    }

    /** API 28+ 才有的接口单独放一个类，避免老系统类校验报错 */
    private static final class Api28 {
        static long longCode(PackageInfo pi) { return pi.getLongVersionCode(); }

        static Signature[] signers(PackageInfo pi) {
            SigningInfo si = pi.signingInfo;
            if (si == null) return pi.signatures;
            Signature[] s = null;
            try { s = si.getApkContentsSigners(); } catch (Throwable t) { /* ignore */ }
            if (s == null || s.length == 0) {
                try { s = si.getSigningCertificateHistory(); } catch (Throwable t) { /* ignore */ }
            }
            return (s != null && s.length > 0) ? s : pi.signatures;
        }

        static PackageInfo archiveInfo(PackageManager pm, File apk) {
            // 关键：GET_SIGNATURES 触发系统真正去校验/收集证书；只传 GET_SIGNING_CERTIFICATES 会拿到空签名
            return pm.getPackageArchiveInfo(apk.getAbsolutePath(),
                    PackageManager.GET_SIGNING_CERTIFICATES | PackageManager.GET_SIGNATURES);
        }
    }
}