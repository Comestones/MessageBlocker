package local.smsfilter;

import android.app.Notification;
import android.app.Person;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Parcelable;
import android.os.Process;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** A dismissal is allowed only while the same single ad is still present. */
public final class MessagesListener extends NotificationListenerService {
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Map<String, Runnable> pending = new HashMap<>();
    private FilterStore store;
    static volatile boolean connected;

    @Override public void onListenerConnected() {
        super.onListenerConnected();
        store = new FilterStore(this);
        connected = true;
    }

    @Override public void onListenerDisconnected() {
        connected = false;
        main.removeCallbacksAndMessages(null);
        pending.clear();
        super.onListenerDisconnected();
    }

    @Override public void onDestroy() {
        connected = false;
        main.removeCallbacksAndMessages(null);
        pending.clear();
        super.onDestroy();
    }

    private void unschedule(String key) {
        Runnable old = pending.remove(key);
        if (old != null) main.removeCallbacks(old);
    }

    @Override public void onNotificationRemoved(StatusBarNotification item) {
        if (item != null && FilterRules.GOOGLE_MESSAGES.equals(item.getPackageName())) unschedule(item.getKey());
    }

    @Override public void onNotificationPosted(StatusBarNotification item) {
        if (item == null || !FilterRules.GOOGLE_MESSAGES.equals(item.getPackageName())
                || !Process.myUserHandle().equals(item.getUser())) return;
        String key = item.getKey();
        unschedule(key);
        if (!connected || store == null || !store.filtering()) return;
        Candidate ad = inspect(item, store.rules());
        if (ad == null) return;
        long posted = item.getPostTime();
        Runnable check = () -> {
            pending.remove(key);
            if (!connected || !store.filtering()) return;
            try {
                StatusBarNotification[] active = getActiveNotifications(new String[]{key});
                if (active == null || active.length != 1 || !key.equals(active[0].getKey())
                        || posted != active[0].getPostTime()) return;
                Candidate now = inspect(active[0], store.rules());
                if (now == null || !ad.body.equals(now.body) || !ad.title.equals(now.title)
                        || !ad.address.equals(now.address) || !store.filtering()) return;
                cancelNotification(key);
                store.prefs.edit().putInt(FilterStore.COUNT, store.prefs.getInt(FilterStore.COUNT, 0) + 1).apply();
            } catch (RuntimeException unavailable) {
                // A revoked grant or a changed notification must leave the alert alone.
            }
        };
        pending.put(key, check);
        main.postDelayed(check, 350);
    }

    static final class Candidate {
        final String body, title, address;
        Candidate(String body, String title, String address) {
            this.body = body;
            this.title = title;
            this.address = address;
        }
    }

    private static String text(CharSequence value) { return value == null ? "" : value.toString().trim(); }

    static Candidate inspect(StatusBarNotification item, FilterRules rules) {
        if (item == null || !FilterRules.GOOGLE_MESSAGES.equals(item.getPackageName())
                || !Process.myUserHandle().equals(item.getUser()) || !item.isClearable()) return null;
        try {
            Notification n = item.getNotification();
            if (!Notification.CATEGORY_MESSAGE.equals(n.category) || n.number > 1
                    || (n.flags & (Notification.FLAG_GROUP_SUMMARY | Notification.FLAG_ONGOING_EVENT
                    | Notification.FLAG_FOREGROUND_SERVICE | Notification.FLAG_NO_CLEAR)) != 0) return null;
            Bundle extras = n.extras;
            if (extras == null || extras.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION)
                    || extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE) != null
                    || extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES) != null
                    || extras.getCharSequenceArray(Notification.EXTRA_REMOTE_INPUT_HISTORY) != null) return null;
            Parcelable[] older = extras.getParcelableArray(Notification.EXTRA_HISTORIC_MESSAGES);
            if (older != null && older.length > 0) return null;
            String title = text(extras.getCharSequence(Notification.EXTRA_TITLE));
            String shortText = text(extras.getCharSequence(Notification.EXTRA_TEXT));
            String bigText = text(extras.getCharSequence(Notification.EXTRA_BIG_TEXT));
            String address = "";
            String body = bigText.isEmpty() ? shortText : bigText;
            if (extras.containsKey(Notification.EXTRA_MESSAGES)) {
                Parcelable[] payload = extras.getParcelableArray(Notification.EXTRA_MESSAGES);
                if (payload == null || payload.length != 1) return null;
                List<Notification.MessagingStyle.Message> messages =
                        Notification.MessagingStyle.Message.getMessagesFromBundleArray(payload);
                if (messages.size() != 1) return null;
                Notification.MessagingStyle.Message message = messages.get(0);
                Person sender = message.getSenderPerson();
                if (sender == null || message.getDataUri() != null || message.getDataMimeType() != null) return null;
                if (rules.allowed(text(sender.getName()))) return null;
                if (sender.getUri() != null && sender.getUri().startsWith("tel:")) address = sender.getUri();
                if (address.isEmpty()) address = text(sender.getName());
                body = text(message.getText());
            }
            if (body.isEmpty() || body.length() > 4096) return null;
            // A second representation may be a group summary or a different unread message.
            for (String other : new String[]{shortText, bigText}) {
                if (!other.isEmpty() && (other.length() > 4096 ||
                        !SmsClassifier.normalize(other).equals(SmsClassifier.normalize(body)))) return null;
            }
            return rules.mayDismiss(item.getPackageName(), address, title, body)
                    ? new Candidate(body, title, address) : null;
        } catch (RuntimeException unreadable) {
            return null;
        }
    }
}
