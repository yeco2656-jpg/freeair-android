package com.yeco.freeair;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Intent;
import android.net.VpnService;
import android.os.Build;
import android.os.ParcelFileDescriptor;

import hev.htproxy.TProxyService;

import java.io.File;
import java.io.FileOutputStream;

/**
 * VPN 服务：
 *   mihomo 内核（nativeLibraryDir/libmihomo.so，socks5 127.0.0.1:10808）
 *   + hev-socks5-tunnel（libhev-socks5-tunnel.so，把 VpnService 的 TUN fd 转成 SOCKS5）
 * v1.1：每个阶段写日志 + 更新常驻通知；失败时留一条「连接失败」通知，便于定位。
 */
public class AirVpnService extends VpnService {
    public static final int STATE_STOPPED = 0;
    public static final int STATE_CONNECTING = 1;
    public static final int STATE_RUNNING = 2;
    public static final int STATE_ERROR = 3;

    public static volatile int state = STATE_STOPPED;
    public static volatile String message = "";
    public static volatile String stage = "";

    private static final String CHANNEL = "freeair";
    private static final int NOTIF_ID = 7;
    private static final int NOTIF_ERR_ID = 8;

    private Process coreProc;
    private ParcelFileDescriptor tunPfd;
    private NotificationManager nm;

    @Override
    public void onCreate() {
        super.onCreate();
        nm = getSystemService(NotificationManager.class);
        NotificationChannel ch = new NotificationChannel(CHANNEL, "FreeAir VPN", NotificationManager.IMPORTANCE_LOW);
        ch.setShowBadge(false);
        nm.createNotificationChannel(ch);
    }

    private Notification buildNotification(String text) {
        Intent i = new Intent(this, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(this, 0, i, PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat)
                .setContentTitle("FreeAir")
                .setContentText(text)
                .setContentIntent(pi)
                .setOngoing(true)
                .build();
    }

    private void setStage(String s) {
        stage = s;
        Core.log(this, s);
        if (state == STATE_CONNECTING || state == STATE_RUNNING) {
            try { nm.notify(NOTIF_ID, buildNotification(s)); } catch (Throwable ignored) { }
        }
        // v1.8.2：状态变了通知快捷设置磁贴刷新（连接中→已连接/失败）
        FreeAirTile.requestRefresh(this);
    }

    private void notifyError() {
        try {
            Intent i = new Intent(this, MainActivity.class);
            PendingIntent pi = PendingIntent.getActivity(this, 0, i, PendingIntent.FLAG_IMMUTABLE);
            Notification n = new Notification.Builder(this, CHANNEL)
                    .setSmallIcon(R.drawable.ic_stat)
                    .setContentTitle("FreeAir 连接失败")
                    .setContentText(message)
                    .setStyle(new Notification.BigTextStyle().bigText(message))
                    .setContentIntent(pi)
                    .setAutoCancel(true)
                    .build();
            nm.notify(NOTIF_ERR_ID, n);
        } catch (Throwable ignored) { }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent != null ? intent.getAction() : null;
        if ("stop".equals(action)) {
            // v1.8.2：磁贴可能用 startForegroundService 发 stop —— 先 startForeground 满足契约再停
            try { startForeground(NOTIF_ID, buildNotification("正在停止…")); } catch (Throwable ignored) { }
            stopVpn();
            return START_NOT_STICKY;
        }
        startForeground(NOTIF_ID, buildNotification("正在准备…"));
        if (state == STATE_RUNNING || state == STATE_CONNECTING) return START_NOT_STICKY;
        state = STATE_CONNECTING;
        message = "";
        FreeAirTile.requestRefresh(this);
        new Thread(this::doStart, "freeair-start").start();
        return START_NOT_STICKY;
    }

    private void doStart() {
        try {
            setStage("① 准备配置文件");
            Core.ensureAssets(this);

            setStage("② 启动 mihomo 内核");
            coreProc = Core.startCore(this);
            if (!Core.waitPort(Core.SOCKS_PORT, 20000, coreProc) || !Core.waitPort(Core.API_PORT, 3000, coreProc)) {
                throw new Exception("内核端口 10808/9097 没等到（看看 core.log）");
            }
            setStage("② 内核就绪（10808 / 9097 在听）");

            setStage("③ 请求系统建立 VPN 隧道");
            Builder b = new Builder();
            b.setSession("FreeAir");
            b.setMtu(1500);
            b.addAddress("198.18.0.1", 30);
            b.addAddress("fc00::1", 126);
            b.addRoute("0.0.0.0", 0);
            b.addRoute("::", 0);
            b.addDnsServer("1.1.1.1");
            b.addDnsServer("8.8.8.8");
            try { b.addDisallowedApplication(getPackageName()); } catch (Exception ignored) { }
            if (Build.VERSION.SDK_INT >= 29) b.setMetered(false);

            ParcelFileDescriptor pfd = b.establish();
            if (pfd == null) throw new Exception("系统没有批准 VPN 权限");
            tunPfd = pfd;
            setStage("③ 隧道已建好（TUN fd=" + pfd.getFd() + "）");

            File hev = new File(getFilesDir(), "hev.yaml");
            String y = "tunnel:\n"
                    + "  mtu: 1500\n"
                    + "  ipv4: 198.18.0.1\n"
                    + "  ipv6: 'fc00::1'\n"
                    + "socks5:\n"
                    + "  port: " + Core.SOCKS_PORT + "\n"
                    + "  address: 127.0.0.1\n"
                    + "  udp: 'udp'\n"
                    + "misc:\n"
                    + "  task-stack-size: 86016\n"
                    + "  connect-timeout: 10000\n"
                    + "  read-write-timeout: 120000\n"
                    + "  log-level: warn\n";
            FileOutputStream fo = new FileOutputStream(hev);
            fo.write(y.getBytes("UTF-8"));
            fo.close();

            setStage("④ 启动 hev-socks5-tunnel（SOCKS5 → 127.0.0.1:10808）");
            // 注意：TProxyStartService 是「启动后立即返回」的（隧道在 native 线程里跑），不是阻塞调用。
            // 1.2.0 误以为它阻塞，返回后就把 state 置回 STOPPED + cleanup 杀掉内核和 TUN，
            // 于是日志走到「已连接」却马上变回「未连接」（用户截图 22:39）。
            boolean ok = TProxyService.TProxyStartService(hev.getAbsolutePath(), pfd.getFd());
            if (!ok) throw new Exception("hev-socks5-tunnel 启动失败（TProxyStartService=false）");
            state = STATE_RUNNING;
            setStage("已连接");

            // 守到 stopVpn()/onRevoke() 把 state 改成 STOPPED 为止（清理由它们负责）；
            // 顺带看门狗：native 隧道线程自己退出了（TProxyIsRunning=false）就报错，别假装已连接。
            while (state == STATE_RUNNING) {
                try { Thread.sleep(400); } catch (InterruptedException ignored) { }
                boolean alive = true;
                try { alive = TProxyService.TProxyIsRunning(); } catch (Throwable ignored) { }
                if (!alive && state == STATE_RUNNING) {
                    state = STATE_ERROR;
                    message = "hev 隧道线程已退出";
                    stage = "失败";
                    Core.log(this, "✗ " + message);
                    notifyError();
                    cleanup();
                    stopSelf();
                    break;
                }
                // 2026-12-20 v1.8.0：守卫（每 30 秒一次）——当前节点慢/超时就换，定时测速；见 Guard.java
                try { Guard.maybeTick(this); } catch (Throwable ignored) { }
            }
            return;
        } catch (Throwable t) {
            state = STATE_ERROR;
            message = (t.getMessage() != null) ? t.getMessage() : t.toString();
            stage = "失败";
            Core.log(this, "✗ 失败：" + t.getClass().getSimpleName() + " " + message);
            notifyError();
            cleanup();
            stopSelf();
        }
    }

    private void stopVpn() {
        try { TProxyService.TProxyStopService(); } catch (Throwable ignored) { }
        cleanup();
        if (state == STATE_RUNNING || state == STATE_CONNECTING) {
            state = STATE_STOPPED;
            setStage("已停止");
        }
        try { stopForeground(true); } catch (Throwable ignored) { }
        stopSelf();
    }

    private void cleanup() {
        try { if (tunPfd != null) { tunPfd.close(); tunPfd = null; } } catch (Throwable ignored) { }
        // v1.10.0：先 destroy 等 1.5 秒，还没退就 destroyForcibly，避免内核进程残留占端口
        try {
            Process p = coreProc;
            coreProc = null;
            if (p != null) {
                p.destroy();
                try {
                    if (!p.waitFor(1500, java.util.concurrent.TimeUnit.MILLISECONDS)) p.destroyForcibly();
                } catch (Throwable ignored) { }
            }
        } catch (Throwable ignored) { }
    }

    @Override
    public void onRevoke() {
        stopVpn();
        super.onRevoke();
    }

    @Override
    public void onDestroy() {
        try { TProxyService.TProxyStopService(); } catch (Throwable ignored) { }
        cleanup();
        if (state == STATE_RUNNING || state == STATE_CONNECTING) state = STATE_STOPPED;
        FreeAirTile.requestRefresh(this);
        super.onDestroy();
    }
}