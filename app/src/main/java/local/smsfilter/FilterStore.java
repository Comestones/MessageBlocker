package local.smsfilter;

import android.Manifest;
import android.app.NotificationManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;

/** Only preferences and per-row labels. Never write an SMS or notification body. */
final class FilterStore {
    static final String ENABLED = "enabled";
    static final String COUNT = "dismiss_requests";
    static final String SENDERS = "allowed_senders";
    static final String WORDS = "keywords";
    static final String REQUESTED = "sms_requested";
    static final String HISTORY = "show_history";
    final SharedPreferences prefs;
    private final SharedPreferences labels;
    private final Context context;

    FilterStore(Context context) {
        this.context = context.getApplicationContext();
        prefs = context.getSharedPreferences("filter", Context.MODE_PRIVATE);
        labels = context.getSharedPreferences("labels", Context.MODE_PRIVATE);
    }

    boolean smsGranted() {
        return context.checkSelfPermission(Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED;
    }

    boolean historyEnabled() {
        return smsGranted() && prefs.getBoolean(HISTORY, true);
    }

    ComponentName listener() {
        return new ComponentName(context, MessagesListener.class);
    }

    boolean notificationGranted() {
        return context.getSystemService(NotificationManager.class).isNotificationListenerAccessGranted(listener());
    }

    boolean filtering() { return prefs.getBoolean(ENABLED, false); }
    String value(String key) { return prefs.getString(key, ""); }
    FilterRules rules() { return new FilterRules(value(SENDERS), value(WORDS)); }

    void saveRules(String key, String value) {
        prefs.edit().putString(key, value).apply();
    }

    Boolean label(String key) {
        return labels.contains(key) ? labels.getBoolean(key, false) : null;
    }

    void mark(String key, Boolean ad) {
        SharedPreferences.Editor edit = labels.edit();
        if (ad == null) edit.remove(key);
        else edit.putBoolean(key, ad);
        edit.apply();
    }

    void clearMarks() {
        labels.edit().clear().apply();
    }
}
