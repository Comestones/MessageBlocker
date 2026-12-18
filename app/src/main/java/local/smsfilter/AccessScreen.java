package local.smsfilter;

import android.Manifest;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.provider.Settings;

abstract class AccessScreen extends BaseScreen {
    private static final int READ_INBOX = 101;
    FilterStore store;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        store = new FilterStore(this);
    }

    abstract void refreshAccess();

    void enableHistory() {
        if (store.smsGranted()) {
            store.prefs.edit().putBoolean(FilterStore.HISTORY, true).apply();
            refreshAccess();
            return;
        }
        if (store.prefs.getBoolean(FilterStore.REQUESTED, false)
                && !shouldShowRequestPermissionRationale(Manifest.permission.READ_SMS)) {
            new AlertDialog.Builder(this).setTitle("尚未获得短信权限")
                    .setMessage("可在应用信息的权限页查看「短信」。如果系统未提供此权限，安装来源可能不允许授予。通知过滤和手动检查仍可独立使用。")
                    .setPositiveButton("应用信息", (d, w) -> appSettings()).setNegativeButton("返回", null).show();
            return;
        }
        store.prefs.edit().putBoolean(FilterStore.REQUESTED, true).putBoolean(FilterStore.HISTORY, true).apply();
        requestPermissions(new String[]{Manifest.permission.READ_SMS}, READ_INBOX);
    }

    @Override public void onRequestPermissionsResult(int code, String[] names, int[] results) {
        super.onRequestPermissionsResult(code, names, results);
        if (code == READ_INBOX) {
            if (results.length == 0 || results[0] != PackageManager.PERMISSION_GRANTED) {
                toast("未获短信权限。仍可使用通知过滤和手动检查。");
            }
            refreshAccess();
        }
    }

    String filterStatus() {
        if (!store.filtering()) return "通知过滤已关闭";
        if (!store.notificationGranted()) return "等待通知授权";
        return MessagesListener.connected ? "通知过滤中" : "等待系统连接";
    }

    void toggleFilter() {
        if (store.filtering() && store.notificationGranted()) {
            store.prefs.edit().putBoolean(FilterStore.ENABLED, false).apply();
            refreshAccess();
            return;
        }
        new AlertDialog.Builder(this).setTitle("开启广告通知过滤")
                .setMessage("系统的通知使用权涵盖所有应用。本应用先核对来源，仅分析 Google 信息的单条消息通知。明确的广告会从通知栏移除，铃声或振动可能已发生。\n\n不会删除短信、举报或屏蔽号码。随时可以在设置中暂停，并在系统中撤销授权。")
                .setPositiveButton(store.notificationGranted() ? "启用" : "前往授权", (d, w) -> {
                    store.prefs.edit().putBoolean(FilterStore.ENABLED, true).apply();
                    if (!store.notificationGranted()) notificationSettings();
                    refreshAccess();
                }).setNegativeButton("取消", null).show();
    }

    void notificationSettings() {
        try {
            startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                    .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, store.listener().flattenToString()));
        } catch (RuntimeException e) {
            try {
                startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
            } catch (RuntimeException unavailable) {
                toast("请在系统设置中搜索「通知使用权」");
            }
        }
    }
}
