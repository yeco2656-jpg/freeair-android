package com.yeco.freeair;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * 开机自启：如果用户上次是「开着」状态（SharedPreferences fa.enabled=true），开机后自动拉起 VPN。
 * 开关写在 MainActivity.startVpn()/停止分支；这里是只读判断，坏了就什么都不做。
 */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        try {
            boolean enabled = context.getSharedPreferences("fa", 0).getBoolean("enabled", false);
            if (enabled) {
                Intent i = new Intent(context, AirVpnService.class);
                i.setAction("start");
                context.startForegroundService(i);
            }
        } catch (Throwable ignored) { }
    }
}