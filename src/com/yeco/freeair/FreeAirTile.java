package com.yeco.freeair;

import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.net.VpnService;
import android.os.Build;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

/**
 * 下拉通知栏「快捷设置」磁贴（v1.8.2 新增）：在通知栏一点就开/关 FreeAir VPN，不用回 App。
 *  - 已连接 / 连接中 → 点一下 = 给 AirVpnService 发 stop
 *  - 未连接 → VpnService.prepare() 为 null（之前授权过）就直接 startForegroundService 启动；
 *              没授权过（第一次）→ 拉起系统「连接请求」弹窗（Android 14+ 用 PendingIntent 版）
 *  - 磁贴状态由 onStartListening 刷新；AirVpnService 状态一变就调 requestRefresh() 通知系统来刷新
 * 清单声明（AndroidManifest.xml）：exported=true + BIND_QUICK_SETTINGS_TILE + QS_TILE intent-filter
 *  + ACTIVE_TILE（主动模式）+ TOGGLEABLE_TILE（两态开关）。
 */
public class FreeAirTile extends TileService {

    /** 请求系统回调 onStartListening → 刷新磁贴。AirVpnService 状态变化时调用；磁贴没添加时静默失败。 */
    public static void requestRefresh(Context c) {
        try {
            TileService.requestListeningState(c, new ComponentName(c, FreeAirTile.class));
        } catch (Throwable ignored) { }
    }

    @Override
    public void onTileAdded() {
        super.onTileAdded();
        refresh();
    }

    @Override
    public void onStartListening() {
        super.onStartListening();
        refresh();
    }

    @Override
    public void onClick() {
        super.onClick();
        int st = AirVpnService.state;
        if (st == AirVpnService.STATE_RUNNING || st == AirVpnService.STATE_CONNECTING) {
            Intent i = new Intent(this, AirVpnService.class);
            i.setAction("stop");
            try {
                startForegroundService(i);
            } catch (Throwable t) {
                try { startService(i); } catch (Throwable ignored) { }
            }
            refresh();
            return;
        }
        Intent p = VpnService.prepare(this);
        if (p != null) {
            // 还没授权过 VPN：拉起系统弹窗（点「确定」后还需回 App 点一次启动，或再点一次磁贴）
            try {
                if (Build.VERSION.SDK_INT >= 34) {
                    p.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    PendingIntent pi = PendingIntent.getActivity(this, 0, p,
                            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
                    startActivityAndCollapse(pi);
                } else {
                    startActivityAndCollapse(p);
                }
            } catch (Throwable t) {
                try { p.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); startActivity(p); } catch (Throwable ignored) { }
            }
            return;
        }
        Intent i = new Intent(this, AirVpnService.class);
        i.setAction("start");
        try {
            startForegroundService(i);
        } catch (Throwable t) {
            try { startService(i); } catch (Throwable ignored) { }
        }
        refresh();
    }

    private void refresh() {
        try {
            Tile t = getQsTile();
            if (t == null) return;
            int st = AirVpnService.state;
            if (st == AirVpnService.STATE_RUNNING) {
                t.setState(Tile.STATE_ACTIVE);
                t.setLabel("FreeAir 已连接");
            } else if (st == AirVpnService.STATE_CONNECTING) {
                t.setState(Tile.STATE_ACTIVE);
                t.setLabel("FreeAir 连接中");
            } else {
                t.setState(Tile.STATE_INACTIVE);
                t.setLabel("FreeAir");
            }
            t.updateTile();
        } catch (Throwable ignored) { }
    }
}