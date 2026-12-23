package com.yeco.freeair;

import android.content.Context;
import android.net.Uri;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * 守卫（2026-12-20 v1.8.0 新增；与电脑端 freeair-global.ps1 的 Invoke-Guard 同一套路）：
 *   - AirVpnService 的运行循环每 30 秒调一次 maybeTick()；
 *   - 单测当前节点：延迟 > SLOW_MS 或超时 → 从「最近一次健康检查快照」里换最快的
 *     （如果当前是固定国家，就只在同国里换；同国全挂才回自动）；
 *   - 固定节点被 url-test 踢掉（now != fixed）→ 同国重选；
 *   - 每 FULL_TEST_MS 定时触发全部 provider 的异步健康检查（= 定时测速）。
 * 注意：mihomo 的 /group/FreeAir/delay 接口是「整组串着等最慢节点」的（实测可能 60-90 秒），
 *       这里不用它；用的都是 /providers/proxies 的健康检查历史（mihomo 自己的 url-test 每 300 秒刷）。
 */
final class Guard {
    static final int SLOW_MS = 800;                        // 当前节点延迟超过它就换
    static final long FULL_TEST_MS = 10 * 60 * 1000L;      // 每 10 分钟触发一次全量测速
    static final long TICK_GAP_MS = 30 * 1000L;            // 最短 30 秒一次
    // 2026-12-23 v1.13.0：健康检查地址必须是「国内直连打不开」的（与电脑端同步）——
    // 旧值 gstatic.com/generate_204 国内可直连 → 国内落地节点也会通过检查并被 url-test 当最快选中 → 外网全挂。
    static final String TEST_URL = "https://www.google.com/generate_204";

    private static long lastFull = 0;
    private static long lastTick = 0;

    private Guard() { }

    // ---------------- 对外：守卫主循环 ----------------
    static void maybeTick(Context c) {
        long now = System.currentTimeMillis();
        if (now - lastTick < TICK_GAP_MS) return;
        lastTick = now;
        try { tick(c); } catch (Throwable t) { Core.log(c, "guard 出错: " + t); }
    }

    private static void tick(Context c) throws Exception {
        String gRaw = Core.httpGet(Core.API + "/proxies/FreeAir", 3000);
        if (gRaw == null) return;
        JSONObject g = new JSONObject(gRaw);
        String now = g.optString("now", "");
        String fixed = g.optString("fixed", "");
        if (now.length() == 0) return;
        int delay = nodeDelay(c, now);
        boolean needAct = false;
        String why = "";
        if (delay < 0) { needAct = true; why = "当前节点测速失败"; }
        else if (delay > SLOW_MS) { needAct = true; why = "当前延迟 " + delay + "ms > " + SLOW_MS; }
        if (!needAct && fixed.length() > 0 && !now.equals(fixed)) { needAct = true; why = "固定节点已失效"; }
        boolean needSched = (lastFull == 0) || (System.currentTimeMillis() - lastFull >= FULL_TEST_MS);
        if (!needAct && !needSched) return;

        if (needSched) {
            List<String> provs = new ArrayList<>(providerMap().values());
            List<String> uniq = new ArrayList<>();
            for (String p : provs) if (!uniq.contains(p)) uniq.add(p);
            for (String pn : uniq) triggerProviderHealthcheck(pn);
            lastFull = System.currentTimeMillis();
            Core.log(c, "定时测速：已触发全量健康检查（" + uniq.size() + " 个源）");
        }
        if (needAct) {
            Map<String, Integer> snap = snapshotMap();
            if (fixed.length() > 0) {
                Country.Info fc = Country.ofNode(c, fixed);
                if (fc != null) {
                    String best = null;
                    int bestD = Integer.MAX_VALUE;
                    for (Map.Entry<String, Integer> e : snap.entrySet()) {
                        int d = e.getValue() == null ? 0 : e.getValue();
                        if (d <= 0) continue;
                        Country.Info kc = Country.ofNode(c, e.getKey());
                        if (kc != null && kc.key.equals(fc.key) && d < bestD) { best = e.getKey(); bestD = d; }
                    }
                    if (best != null) {
                        if (!best.equals(fixed)) {
                            setPinned(best);
                            Core.log(c, "自动切换[" + fc.zh + "] " + fixed + " → " + best + " (" + bestD + "ms) " + why);
                        } else {
                            setPinned(fixed);
                        }
                    } else {
                        clearPinned();
                        Core.log(c, "自动切换：" + fc.zh + " 没有可用的节点 → 回自动（" + why + "）");
                    }
                } else {
                    Integer sd = snap.get(fixed);
                    if (sd != null && sd > 0) setPinned(fixed); else clearPinned();
                }
            } else {
                clearPinned();   // 清 fixed → url-test 下一次取 now 立刻按最新快照选最快
            }
        }
    }

    // ---------------- 节点 / provider 小工具 ----------------
    private static int parseDelay(String r) {
        if (r == null) return -1;
        try {
            if (r.indexOf("\"delay\"") >= 0) {
                int d = new JSONObject(r).optInt("delay", -1);
                if (d > 0) return d;
            }
        } catch (Throwable ignored) { }
        return -1;
    }

    /** 单节点当前延迟（ms）；-1 = 超时/失败。先走 /proxies/<name>/delay，查不到（provider 节点）再走 provider healthcheck */
    static int nodeDelay(Context c, String name) {
        if (name == null || name.length() == 0) return -1;
        String q = "?timeout=3000&url=" + Uri.encode(TEST_URL);
        int d = parseDelay(Core.httpGet(Core.API + "/proxies/" + Uri.encode(name) + "/delay" + q, 6000));
        if (d > 0) return d;
        String prov = providerMap().get(name);
        if (prov != null && prov.length() > 0) {
            String u = Core.API + "/providers/proxies/" + Uri.encode(prov) + "/" + Uri.encode(name) + "/healthcheck" + q;
            return parseDelay(Core.httpGet(u, 6000));
        }
        return -1;
    }

    /** 节点名 → provider 名（来自 /providers/proxies；default 跳过） */
    static Map<String, String> providerMap() {
        Map<String, String> m = new HashMap<>();
        String pv = Core.httpGet(Core.API + "/providers/proxies", 5000);
        if (pv == null) return m;
        try {
            JSONObject ps = new JSONObject(pv).optJSONObject("providers");
            if (ps == null) return m;
            Iterator<String> it = ps.keys();
            while (it.hasNext()) {
                String pn = it.next();
                if ("default".equals(pn)) continue;
                JSONObject p = ps.optJSONObject(pn);
                if (p == null) continue;
                JSONArray arr = p.optJSONArray("proxies");
                if (arr == null) continue;
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject x = arr.optJSONObject(i);
                    if (x == null) continue;
                    String nm = x.optString("name", "");
                    if (nm.length() > 0 && !m.containsKey(nm)) m.put(nm, pn);
                }
            }
        } catch (Throwable ignored) { }
        return m;
    }

    /** 最近一次健康检查快照：节点名 → 延迟ms（只放有响应的：alive 且 delay>0） */
    static Map<String, Integer> snapshotMap() {
        Map<String, Integer> out = new HashMap<>();
        String pv = Core.httpGet(Core.API + "/providers/proxies", 6000);
        if (pv == null) return out;
        try {
            JSONObject ps = new JSONObject(pv).optJSONObject("providers");
            if (ps == null) return out;
            Iterator<String> it = ps.keys();
            while (it.hasNext()) {
                String pn = it.next();
                if ("default".equals(pn)) continue;
                JSONObject p = ps.optJSONObject(pn);
                if (p == null) continue;
                JSONArray arr = p.optJSONArray("proxies");
                if (arr == null) continue;
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject x = arr.optJSONObject(i);
                    if (x == null) continue;
                    String nm = x.optString("name", "");
                    if (nm.length() == 0 || out.containsKey(nm)) continue;
                    int d = 0;
                    JSONArray h = x.optJSONArray("history");
                    if (h != null && h.length() > 0) {
                        JSONObject last = h.optJSONObject(h.length() - 1);
                        if (last != null) d = last.optInt("delay", 0);
                    }
                    boolean alive = x.optBoolean("alive", false) && d > 0;
                    if (alive) out.put(nm, d);
                }
            }
        } catch (Throwable ignored) { }
        return out;
    }

    /** 后台线程触发某个 provider 的健康检查（接口本身阻塞到测完才回，所以必须丢线程） */
    static void triggerProviderHealthcheck(final String provider) {
        if (provider == null || provider.length() == 0 || "default".equals(provider)) return;
        new Thread(() -> {
            try { Core.httpGet(Core.API + "/providers/proxies/" + Uri.encode(provider) + "/healthcheck", 90000); }
            catch (Throwable ignored) { }
        }).start();
    }

    // ---------------- 切节点 ----------------
    static void setPinned(String name) {
        String body = "{\"name\":" + JSONObject.quote(name) + "}";
        Core.httpPutJson(Core.API + "/proxies/FreeAir", body, 4000);
    }

    static void clearPinned() {
        Core.httpDelete(Core.API + "/proxies/FreeAir", 4000);
    }
}