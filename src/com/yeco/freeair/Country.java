package com.yeco.freeair;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 国家/地区识别（2026-12-20 v1.8.0 新增）。
 * 读 assets/countries.json（与电脑端 D:\Tools\FreeAir\countries.json 同一份）；
 * 识别规则与电脑端 freeair-global.ps1 的 Get-NodeCountry / Resolve-FaCountry 一一对应：
 *   1) node_fixed 表（node-01..11 按服务器 IP 归属）
 *   2) 国旗 emoji → 3) 中文国名（长的先匹配）→ 4) 大写国家代码(ISO2/ISO3) → 5) 英文国名/别名
 */
final class Country {
    static final class Info {
        String key = "";
        String zh = "";
        String en = "";
        String iso3 = "";
        String flag = "";
        final List<String> alt = new ArrayList<>();
    }

    private static boolean loaded = false;
    private static final List<Info> ALL = new ArrayList<>();
    private static final List<Info> ZH_SORTED = new ArrayList<>();
    private static final Map<String, Info> BY_KEY = new HashMap<>();
    private static final Map<String, String> NODE_FIXED = new HashMap<>();
    private static final Pattern TOK = Pattern.compile("(?<![A-Za-z])([A-Z]{2,3})(?![A-Za-z])");

    private Country() { }

    static synchronized void load(Context c) {
        if (loaded) return;
        loaded = true; // 不管成功失败只读一次，避免失败后每次递归重试
        try {
            byte[] buf;
            File f = new File(Core.mihomoDir(c), "countries.json");
            if (f.exists() && f.length() > 0) {
                FileInputStream in = new FileInputStream(f);
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                byte[] b = new byte[8192];
                int n;
                while ((n = in.read(b)) > 0) bo.write(b, 0, n);
                in.close();
                buf = bo.toByteArray();
            } else {
                InputStream in = c.getAssets().open("countries.json");
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                byte[] b = new byte[8192];
                int n;
                while ((n = in.read(b)) > 0) bo.write(b, 0, n);
                in.close();
                buf = bo.toByteArray();
            }
            JSONObject root = new JSONObject(new String(buf, "UTF-8"));
            JSONObject nf = root.optJSONObject("node_fixed");
            if (nf != null) {
                Iterator<String> it = nf.keys();
                while (it.hasNext()) {
                    String k = it.next();
                    NODE_FIXED.put(k, nf.optString(k, ""));
                }
            }
            JSONArray arr = root.optJSONArray("countries");
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.optJSONObject(i);
                    if (o == null) continue;
                    Info x = new Info();
                    x.key = o.optString("key", "");
                    x.zh = o.optString("zh", "");
                    x.en = o.optString("en", "");
                    x.iso3 = o.optString("iso3", "");
                    x.flag = o.optString("flag", "");
                    JSONArray al = o.optJSONArray("alt");
                    if (al != null) {
                        for (int j = 0; j < al.length(); j++) x.alt.add(al.optString(j, ""));
                    }
                    ALL.add(x);
                    BY_KEY.put(x.key, x);
                }
            }
            ZH_SORTED.addAll(ALL);
            Collections.sort(ZH_SORTED, (a, b) -> b.zh.length() - a.zh.length());
        } catch (Throwable t) {
            Core.log(c, "countries.json 读取失败: " + t);
        }
    }

    static Info byKey(String key) {
        if (key == null) return null;
        return BY_KEY.get(key);
    }

    /** 从节点名识别国家/地区；认不出返回 null */
    static Info ofNode(Context c, String name) {
        load(c);
        if (name == null || name.length() == 0) return null;
        String fx = NODE_FIXED.get(name);
        if (fx != null) return BY_KEY.get(fx);
        String body = name;
        if (body.matches("^[A-Z]{2}\\|.+")) body = body.substring(3);
        // 1) 国旗 emoji
        for (Info x : ALL) {
            if (x.flag.length() > 0 && body.contains(x.flag)) return x;
        }
        // 2) 中文国名（长的先匹配：印度尼西亚 先于 印度）
        for (Info x : ZH_SORTED) {
            if (x.zh.length() > 0 && body.contains(x.zh)) return x;
        }
        // 3) 大写国家代码（前后不能是字母）
        Matcher m = TOK.matcher(body);
        while (m.find()) {
            String tok = m.group(1);
            for (Info x : ALL) {
                if (x.key.equals(tok) || (x.iso3.length() > 0 && x.iso3.equals(tok))) return x;
            }
        }
        // 4) 英文国名 / 英文别名（>=4 个字符的纯英文）
        String low = body.toLowerCase(Locale.ROOT);
        for (Info x : ALL) {
            if (x.en.length() > 0 && low.contains(x.en)) return x;
            for (String a : x.alt) {
                String al = a.toLowerCase(Locale.ROOT);
                if (al.length() >= 4 && al.matches("^[a-z][a-z .]+$") && low.contains(al)) return x;
            }
        }
        return null;
    }

    /** 把用户输入（中文 / ISO 代码 / 英文 / 国旗）归一成国家条目；认不出返回 null */
    static Info normalize(Context c, String q) {
        load(c);
        if (q == null) return null;
        q = q.trim();
        if (q.length() == 0) return null;
        String qu = q.toUpperCase(Locale.ROOT);
        String ql = q.toLowerCase(Locale.ROOT);
        for (Info x : ALL) {
            if (x.key.equals(qu)) return x;
            if (x.iso3.length() > 0 && x.iso3.toUpperCase(Locale.ROOT).equals(qu)) return x;
            if (x.zh.equals(q)) return x;
            if (x.en.length() > 0 && x.en.equals(ql)) return x;
            if (x.flag.length() > 0 && x.flag.equals(q)) return x;
            for (String a : x.alt) {
                if (a.toLowerCase(Locale.ROOT).equals(ql)) return x;
            }
        }
        for (Info x : ALL) {
            if (x.zh.length() > 0 && (x.zh.contains(q) || q.contains(x.zh))) return x;
        }
        return null;
    }
}