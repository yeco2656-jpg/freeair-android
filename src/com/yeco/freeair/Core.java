package com.yeco.freeair;

import android.content.Context;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** 内核与资源配置（mihomo + hev-socks5-tunnel）+ 运行日志 */
final class Core {
    static final int SOCKS_PORT = 10808;
    static final int API_PORT = 9097;
    static final String API = "http://127.0.0.1:" + API_PORT;

    /** 进程内最近 40 条阶段日志（服务与界面同进程，共享） */
    static final List<String> LOG = new ArrayList<String>();
    private static final int LOG_MAX = 40;

    private Core() { }

    static File mihomoDir(Context c) { return new File(c.getFilesDir(), "mihomo"); }

    static synchronized void log(Context c, String s) {
        String line = new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date()) + "  " + s;
        LOG.add(line);
        while (LOG.size() > LOG_MAX) LOG.remove(0);
        try {
            FileOutputStream fo = new FileOutputStream(new File(c.getFilesDir(), "freeair.log"), true);
            fo.write((line + "\n").getBytes("UTF-8"));
            fo.close();
        } catch (Throwable ignored) { }
    }

    static synchronized String logText() {
        StringBuilder sb = new StringBuilder();
        int from = Math.max(0, LOG.size() - 10);
        for (int i = from; i < LOG.size(); i++) {
            if (sb.length() > 0) sb.append('\n');
            sb.append(LOG.get(i));
        }
        return sb.toString();
    }

    static void copyAsset(Context c, String name, File dst) throws Exception {
        File parent = dst.getParentFile();
        if (parent != null && !parent.exists()) parent.mkdirs();
        InputStream in = c.getAssets().open(name);
        FileOutputStream out = new FileOutputStream(dst);
        byte[] buf = new byte[65536];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        out.flush();
        out.close();
        in.close();
    }

    /**
     * 首次运行把 assets 里的配置/节点池/规则库释放到 files/mihomo。
     * 注意：资源全部平铺在 assets 根目录 —— aapt2 在 Windows 上会把子目录资源写成
     * "assets\providers\xx"（反斜杠），AssetManager.open("providers/xx") 会 FileNotFoundException。
     * v1.1.0 就是栽在这（手机日志：✗ 失败: FileNotFoundException providers/v2rayfree.yaml）。
     * 所以源名 v2rayfree.yaml 仍写到 files/mihomo/providers/v2rayfree.yaml，对得上 config.yaml 的 path。
     */
    static void ensureAssets(Context c) throws Exception {
        File dir = mihomoDir(c);
        if (!dir.exists()) dir.mkdirs();
        // 版本标记：升级安装（如 1.4.0→1.5.0 多了 3 个 provider）时强制重刷一遍 assets，
        // 否则旧的 files/mihomo/config.yaml 已存在会被跳过，新节点池永远不生效。
        int vc = 0;
        try { vc = c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionCode; } catch (Throwable ignored) { }
        File mark = new File(dir, ".assets_v");
        String old = "";
        if (mark.exists()) {
            try {
                java.io.FileInputStream in = new java.io.FileInputStream(mark);
                byte[] b = new byte[(int) mark.length()];
                int n = in.read(b);
                in.close();
                if (n > 0) old = new String(b, 0, n, "UTF-8").trim();
            } catch (Throwable ignored) { }
        }
        boolean upgraded = !String.valueOf(vc).equals(old);

        String[][] files = {
                { "config.yaml", "config.yaml" },
                { "v2rayfree.yaml", "providers/v2rayfree.yaml" },
                { "nodetoolbox.yaml", "providers/nodetoolbox.yaml" },
                { "leidahub.yaml", "providers/leidahub.yaml" },
                { "clashnodefree.yaml", "providers/clashnodefree.yaml" },
                // 2026-12-20 v1.8.0 修：1.7.1 的 assets 里加了这 3 个源，但这里的释放清单漏了，
                // 全新安装/升级后 providers 目录只有 4 个文件，config 里 use 的其余 3 个源找不到 → 1.7.1 的隐患，这里补上。
                { "proxypool.yaml", "providers/proxypool.yaml" },
                { "xfxssr.yaml", "providers/xfxssr.yaml" },
                { "zhuhai.yaml", "providers/zhuhai.yaml" },
                // 2026-12-20 v1.8.1：节点源扩容到 16 家（+9 源），这 9 个也要释放，否则 config 里 use 的 provider 找不到文件
                { "awesomevpn.yaml", "providers/awesomevpn.yaml" },
                { "free18.yaml", "providers/free18.yaml" },
                { "haiwanai.yaml", "providers/haiwanai.yaml" },
                { "nomorewalls.yaml", "providers/nomorewalls.yaml" },
                { "mahdibland.yaml", "providers/mahdibland.yaml" },
                { "ermaozi.yaml", "providers/ermaozi.yaml" },
                { "ripaojiedian.yaml", "providers/ripaojiedian.yaml" },
                { "anaer.yaml", "providers/anaer.yaml" },
                { "chengaopan.yaml", "providers/chengaopan.yaml" },
                { "countries.json", "countries.json" },
                { "geosite.dat", "geosite.dat" },
                { "country.mmdb", "country.mmdb" }
        };
        for (String[] f : files) {
            File dst = new File(dir, f[1]);
            if (upgraded || !dst.exists() || dst.length() == 0) copyAsset(c, f[0], dst);
        }
        if (upgraded) {
            try {
                FileOutputStream fo = new FileOutputStream(mark);
                fo.write(String.valueOf(vc).getBytes("UTF-8"));
                fo.close();
            } catch (Throwable ignored) { }
        }
    }

    static Process startCore(Context c) throws Exception {
        File dir = mihomoDir(c);
        String exe = c.getApplicationInfo().nativeLibraryDir + "/libmihomo.so";
        ProcessBuilder pb = new ProcessBuilder(exe, "-d", dir.getAbsolutePath());
        pb.directory(dir);
        pb.redirectErrorStream(true);
        pb.redirectOutput(ProcessBuilder.Redirect.appendTo(new File(dir, "core.log")));
        return pb.start();
    }

    static boolean waitPort(int port, int timeoutMs) {
        long end = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < end) {
            Socket s = new Socket();
            try {
                s.connect(new InetSocketAddress("127.0.0.1", port), 300);
                s.close();
                return true;
            } catch (Exception e) {
                try { s.close(); } catch (Exception ignored) { }
                try { Thread.sleep(200); } catch (InterruptedException ie) { return false; }
            }
        }
        return false;
    }

    static String httpGet(String url, int timeoutMs) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setConnectTimeout(timeoutMs);
            conn.setReadTimeout(timeoutMs);
            InputStream in = conn.getInputStream();
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            in.close();
            return new String(bo.toByteArray(), "UTF-8");
        } catch (Exception e) {
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    /** PATCH JSON（用于 mihomo API 切 mode：rule / global） */
    static String httpPatch(String url, String json, int timeoutMs) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setRequestMethod("PATCH");
            conn.setDoOutput(true);
            conn.setConnectTimeout(timeoutMs);
            conn.setReadTimeout(timeoutMs);
            conn.setRequestProperty("Content-Type", "application/json");
            byte[] b = json.getBytes("UTF-8");
            conn.setFixedLengthStreamingMode(b.length);
            java.io.OutputStream os = conn.getOutputStream();
            os.write(b);
            os.flush();
            os.close();
            return "HTTP " + conn.getResponseCode();
        } catch (Exception e) {
            return null;
        }
    }

    /** 通用 JSON 请求（PUT / DELETE） */
    private static String httpSendJson(String method, String url, String json, int timeoutMs) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setRequestMethod(method);
            conn.setConnectTimeout(timeoutMs);
            conn.setReadTimeout(timeoutMs);
            if (json != null) {
                conn.setDoOutput(true);
                conn.setRequestProperty("Content-Type", "application/json");
                byte[] b = json.getBytes("UTF-8");
                conn.setFixedLengthStreamingMode(b.length);
                java.io.OutputStream os = conn.getOutputStream();
                os.write(b);
                os.flush();
                os.close();
            }
            return "HTTP " + conn.getResponseCode();
        } catch (Exception e) {
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    /** PUT JSON：固定节点 /proxies/FreeAir {"name":"..."}（2026-12-20 v1.8.0） */
    static String httpPutJson(String url, String json, int timeoutMs) {
        return httpSendJson("PUT", url, json, timeoutMs);
    }

    /** DELETE：清掉固定选择 /proxies/FreeAir（2026-12-20 v1.8.0） */
    static String httpDelete(String url, int timeoutMs) {
        return httpSendJson("DELETE", url, null, timeoutMs);
    }
}