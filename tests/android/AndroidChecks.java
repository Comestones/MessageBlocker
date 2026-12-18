package local.smsfilter;

import android.Manifest;
import android.app.Activity;
import android.app.Application;
import android.app.AlertDialog;
import android.app.Notification;
import android.app.NotificationManager;
import android.app.Person;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Intent;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.net.Uri;
import android.os.CancellationSignal;
import android.os.Looper;
import android.os.Process;
import android.provider.Telephony;
import android.service.notification.StatusBarNotification;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.widget.ListView;
import java.io.FileOutputStream;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowContentResolver;
import org.robolectric.shadows.ShadowAlertDialog;
import org.robolectric.shadows.ShadowNotificationListenerService;
import static org.robolectric.Shadows.shadowOf;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 36, qualifiers = "zh-rCN-w412dp-h915dp-xxhdpi")
public class AndroidChecks {
    private static final String AD = "【商城】新机限时优惠，点击了解，退订回T";
    private static final String CODE = "【商城】您的验证码 000123，请勿泄露。";
    private static final String PKG = FilterRules.GOOGLE_MESSAGES;
    private final Application app = RuntimeEnvironment.getApplication();

    private static TextView find(View node, String keyword) {
        if (node instanceof TextView t && t.getText().toString().contains(keyword)) return t;
        if (node instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                TextView match = find(group.getChildAt(i), keyword);
                if (match != null) return match;
            }
        }
        return null;
    }

    private static TextView find(Activity activity, String keyword) {
        return find(activity.getWindow().getDecorView(), keyword);
    }

    private static void shot(Activity activity, String name) {
        View view = activity.findViewById(android.R.id.content);
        int width = 1236, height = 2550;
        view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        view.layout(0, 0, width, height);
        if (!Boolean.getBoolean("makeScreenshots")) return;
        Bitmap image = Bitmap.createBitmap(618, 1275, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(image);
        canvas.scale(0.5f, 0.5f);
        canvas.drawColor(activity.getColor(R.color.page));
        view.draw(canvas);
        try (FileOutputStream out = new FileOutputStream("build/" + name + ".png")) {
            assertTrue(image.compress(Bitmap.CompressFormat.PNG, 100, out));
        } catch (Exception e) { throw new AssertionError(e); }
    }

    @Test public void noPermissionAndSettings() {
        try (var screen = Robolectric.buildActivity(MainActivity.class).setup()) {
            assertNotNull(find(screen.get(), "开启历史分类"));
            assertNotNull(find(screen.get(), "开启通知过滤"));
            shot(screen.get(), "welcome");
            assertFalse(new FilterStore(app).filtering());
            find(screen.get(), "设置").performClick();
            assertEquals(SettingsActivity.class.getName(), shadowOf(screen.get()).getNextStartedActivity().getComponent().getClassName());
        }
        try (var settings = Robolectric.buildActivity(SettingsActivity.class).setup()) {
            assertNotNull(find(settings.get(), "白名单"));
            assertNotNull(find(settings.get(), "自定义广告词"));
            shot(settings.get(), "settings");
            find(settings.get(), "开启通知过滤").performClick();
            assertFalse(new FilterStore(app).filtering());
            ShadowAlertDialog.getLatestAlertDialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            shadowOf(Looper.getMainLooper()).idle();
            assertTrue(new FilterStore(app).filtering());
            Intent access = shadowOf(settings.get()).getNextStartedActivity();
            assertEquals(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS, access.getAction());
            shadowOf(app.getSystemService(NotificationManager.class))
                    .setNotificationListenerAccessGranted(new FilterStore(app).listener(), true);
            settings.get().refreshAccess();
            find(settings.get(), "暂停过滤").performClick();
            assertFalse(new FilterStore(app).filtering());
        }
    }

    @Test public void shareAndManualCheck() {
        Intent share = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, CODE + "\n\n" + AD);
        try (var screen = Robolectric.buildActivity(CheckActivity.class, share).setup()) {
            assertNotNull(find(screen.get(), "验证码或登录口令"));
            find(screen.get(), "广告 / 调研").performClick();
            assertNotNull(find(screen.get(), AD));
            find(screen.get(), "清空并重新检查").performClick();
            find(screen.get(), "试用 4 条示例").performClick();
            assertNotNull(find(screen.get(), "建议保留  2"));
            assertNotNull(find(screen.get(), "广告 / 调研  2"));
        }
    }

    private static StatusBarNotification posted(String pkg, Notification n) {
        return new StatusBarNotification(pkg, pkg, 45, "m", Process.myUid(), 1, 0, n, Process.myUserHandle(), 500L);
    }

    private Notification.Builder message() {
        return new Notification.Builder(app, "incoming").setSmallIcon(android.R.drawable.ic_dialog_email)
                .setCategory(Notification.CATEGORY_MESSAGE).setContentTitle("106789");
    }

    private Notification conversation(String... messages) {
        Person sender = new Person.Builder().setName("商城").setUri("tel:106789").build();
        Notification.MessagingStyle style = new Notification.MessagingStyle(new Person.Builder().setName("本人").build());
        for (String value : messages) style.addMessage(value, 1L, sender);
        return message().setStyle(style).build();
    }

    @Test public void notificationExtraction() {
        assertNotNull(MessagesListener.inspect(posted(PKG, conversation(AD)), FilterRules.EMPTY));
        assertNull(MessagesListener.inspect(posted(PKG, conversation(AD)), new FilterRules("106789", "")));
        assertNull(MessagesListener.inspect(posted(PKG, conversation(CODE, AD)), FilterRules.EMPTY));
        assertNull(MessagesListener.inspect(posted(PKG, conversation(AD, CODE)), FilterRules.EMPTY));
        assertNull(MessagesListener.inspect(posted(PKG, conversation(CODE)), FilterRules.EMPTY));
        assertNull(MessagesListener.inspect(posted("other.app", conversation(AD)), FilterRules.EMPTY));
        assertNull(MessagesListener.inspect(posted(PKG, message().setContentText(AD).setNumber(2).build()), FilterRules.EMPTY));
        assertNull(MessagesListener.inspect(posted(PKG, message().setContentText(AD).setGroup("sms").setGroupSummary(true).build()), FilterRules.EMPTY));
        assertNull(MessagesListener.inspect(posted(PKG, message().setContentText(AD + "…").build()), FilterRules.EMPTY));
        assertNull(MessagesListener.inspect(posted(PKG, message().setContentText(AD).setOngoing(true).build()), FilterRules.EMPTY));
        assertNull(MessagesListener.inspect(posted(PKG, message().setContentText(CODE)
                .setStyle(new Notification.BigTextStyle().bigText(AD)).build()), FilterRules.EMPTY));
        assertNull(MessagesListener.inspect(posted(PKG, message().setContentText("敏感通知内容已隐藏").build()), FilterRules.EMPTY));
    }

    @Test public void listenerOnlyCancelsUnchangedAdAfterOptIn() {
        FilterStore store = new FilterStore(app);
        var service = Robolectric.buildService(MessagesListener.class).create();
        try {
            MessagesListener listener = service.get();
            listener.onListenerConnected();
            ShadowNotificationListenerService shadow = shadowOf(listener);
            StatusBarNotification ad = posted(PKG, message().setContentText(AD).build());
            shadow.addActiveNotification(ad);
            listener.onNotificationPosted(ad);
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500));
            assertEquals(1, listener.getActiveNotifications().length);
            store.prefs.edit().putBoolean(FilterStore.ENABLED, true).apply();
            listener.onNotificationPosted(ad);
            listener.onNotificationPosted(posted(PKG, conversation(CODE)));
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500));
            assertEquals(1, listener.getActiveNotifications().length);
            listener.onNotificationPosted(ad);
            store.prefs.edit().putBoolean(FilterStore.ENABLED, false).apply();
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500));
            assertEquals(1, listener.getActiveNotifications().length);
            store.prefs.edit().putBoolean(FilterStore.ENABLED, true).apply();
            listener.onNotificationPosted(ad);
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500));
            assertEquals(0, listener.getActiveNotifications().length);
            assertEquals(1, store.prefs.getInt(FilterStore.COUNT, 0));
        } finally { service.destroy(); }
    }

    @Test @Config(qualifiers = "zh-rCN-w412dp-h915dp-night-xxhdpi")
    public void nightModeSettingsAndRules() {
        try (var settings = Robolectric.buildActivity(SettingsActivity.class).setup()) {
            SettingsActivity a = settings.get();
            shot(a, "night");
            assertTrue(find(a, "自定义广告词  ·").performClick());
            AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
            android.widget.EditText editor = editor(dialog.getWindow().getDecorView());
            assertNotNull(editor);
            editor.setText("超值福利\n超值福利");
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            shadowOf(Looper.getMainLooper()).idle();
            assertEquals("超值福利", new FilterStore(app).value(FilterStore.WORDS));
        }
    }

    private static android.widget.EditText editor(View node) {
        if (node instanceof android.widget.EditText e) return e;
        if (node instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                android.widget.EditText e = editor(group.getChildAt(i));
                if (e != null) return e;
            }
        }
        return null;
    }

    public static final class Inbox extends ContentProvider {
        int size = 4000;
        final AtomicInteger calls = new AtomicInteger();
        @Override public boolean onCreate() { return true; }
        @Override public String getType(Uri uri) { return "vnd.android.cursor.dir/sms"; }
        @Override public Cursor query(Uri uri, String[] fields, String where, String[] args, String sort) {
            assertEquals(Telephony.Sms.Inbox.CONTENT_URI, uri);
            calls.incrementAndGet();
            MatrixCursor c = new MatrixCursor(fields);
            if (where != null) {
                c.addRow(new Object[]{Integer.parseInt(args[0]) % 2 == 0 ? AD : CODE});
            } else {
                for (int i = size; i > 0; i--) {
                    String body = i % 2 == 0 ? AD : CODE;
                    String sender = "106789";
                    if (size <= 22) {
                        switch (i) {
                            case 18: sender = "10010"; body = "【网络服务】请用1到10分评价本次服务，回复免费。"; break;
                            case 17: sender = "106321"; body = "【外卖】您的餐品已放入外卖柜，取餐码 A001。请及时取餐。"; break;
                            case 16: sender = "106001"; body = "【金融服务】您的额度已提升！点击查看本次提额记录，拒收请回复R。"; break;
                            case 15: sender = "106001"; body = "【金融服务】您的本期账单已还款，感谢使用。"; break;
                            case 14: sender = "106230"; body = "【运动商城】积分即将到期，购买冬装可抵现金。点击查看活动详情。"; break;
                            case 13: sender = "106200"; body = "【出行】您预订的航班登机口已调整为 B11，请提前到达。"; break;
                            case 11: sender = "10010"; body = "【网络服务】您当前剩余流量 10 GB。"; break;
                        }
                    }
                    c.addRow(new Object[]{i, i * 1000L, sender, body});
                }
            }
            return c;
        }
        @Override public Uri insert(Uri u, ContentValues v) { throw new AssertionError("write"); }
        @Override public int delete(Uri u, String w, String[] s) { throw new AssertionError("delete"); }
        @Override public int update(Uri u, ContentValues v, String w, String[] s) { throw new AssertionError("update"); }
    }

    @Test public void historyScanAndCorrections() {
        Inbox inbox = Robolectric.setupContentProvider(Inbox.class, "sms");
        ShadowContentResolver.registerProviderInternal("sms", inbox);
        FilterStore store = new FilterStore(app);
        AtomicInteger first = new AtomicInteger();
        InboxReader.Page page = InboxReader.scan(app.getContentResolver(), store, new CancellationSignal(),
                (recent, total) -> { assertEquals(4000, total); first.set(recent.total()); });
        assertEquals(60, first.get());
        assertEquals(2000, page.ads.size());
        assertEquals(2000, page.kept.size());
        assertEquals(AD, InboxReader.body(app.getContentResolver(), page.ads.get(0), new CancellationSignal()));
        inbox.size = 4;
        store.mark("4:4000", false);
        assertEquals(1, InboxReader.scan(app.getContentResolver(), store, new CancellationSignal(), null).ads.size());
        store.mark("4:4000", null);
        assertEquals(2, InboxReader.scan(app.getContentResolver(), store, new CancellationSignal(), null).ads.size());
        store.saveRules(FilterStore.SENDERS, "106789");
        assertEquals(4, InboxReader.scan(app.getContentResolver(), store, new CancellationSignal(), null).kept.size());
        CancellationSignal canceled = new CancellationSignal();
        canceled.cancel();
        assertThrows(android.os.OperationCanceledException.class,
                () -> InboxReader.scan(app.getContentResolver(), store, canceled, null));
    }

    private static ListView list(View node) {
        if (node instanceof ListView v) return v;
        if (node instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                ListView match = list(group.getChildAt(i));
                if (match != null) return match;
            }
        }
        return null;
    }

    private static void waitFor(Activity a, String text) throws Exception {
        for (int i = 0; i < 200; i++) {
            shadowOf(Looper.getMainLooper()).idle();
            if (find(a, text) != null) return;
            Thread.sleep(10);
        }
        fail("Missing UI text " + text);
    }

    @Test public void inboxTabsCorrectionObservationAndRevoke() throws Exception {
        shadowOf(app).grantPermissions(Manifest.permission.READ_SMS);
        Inbox inbox = Robolectric.setupContentProvider(Inbox.class, "sms");
        inbox.size = 20;
        ShadowContentResolver.registerProviderInternal("sms", inbox);
        try (var screen = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity a = screen.get();
            waitFor(a, "保留  10");
            shot(a, "inbox");
            assertNotNull(find(a, CODE));
            assertNull(find(a, AD));
            find(a, "广告 / 调研  10").performClick();
            shadowOf(Looper.getMainLooper()).idle();
            shot(a, "ads");
            assertNotNull(find(a, AD));
            ListView list = list(a.getWindow().getDecorView());
            list.performItemClick(list.getChildAt(0), 0, 20L);
            for (int i = 0; i < 100 && ShadowAlertDialog.getLatestAlertDialog() == null; i++) {
                Thread.sleep(10);
                shadowOf(Looper.getMainLooper()).idle();
            }
            AlertDialog d = ShadowAlertDialog.getLatestAlertDialog();
            assertNotNull(d);
            find(d.getWindow().getDecorView(), "移至保留").performClick();
            waitFor(a, "保留  11");
            inbox.size = 22;
            a.getContentResolver().notifyChange(Telephony.Sms.CONTENT_URI, null);
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(610));
            waitFor(a, "保留  12");
            shadowOf(app).denyPermissions(Manifest.permission.READ_SMS);
            screen.pause().resume();
            assertNotNull(find(a, "开启历史分类"));
            assertNull(find(a, AD));
            assertNull(find(a, CODE));
        }
    }
}
