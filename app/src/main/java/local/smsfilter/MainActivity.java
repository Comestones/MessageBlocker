package local.smsfilter;

import android.app.AlertDialog;
import android.content.Intent;
import android.database.ContentObserver;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.Handler;
import android.os.Looper;
import android.os.OperationCanceledException;
import android.provider.Telephony;
import android.text.TextUtils;
import android.text.format.DateUtils;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class MainActivity extends AccessScreen {
    private static final Pattern BRAND = Pattern.compile("^[【\\[]([^】\\]\\n]{1,18})[】\\]]");
    // A tap on an early row can fetch its full text while older rows are still loading.
    private final ExecutorService reader = Executors.newFixedThreadPool(2);
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Runnable refreshChanged = () -> load(false);
    private final ContentObserver observer = new ContentObserver(ui) {
        @Override public void onChange(boolean selfChange) {
            ui.removeCallbacks(refreshChanged);
            if (visible) ui.postDelayed(refreshChanged, 500);
        }
    };
    private boolean visible, observing, ads;
    private CancellationSignal scan, detail;
    private InboxReader.Page page = new InboxReader.Page();
    private AlertDialog dialog;
    private LinearLayout root, content;
    private ListView list;
    private TextView status, empty;
    private Button keptTab, adTab;
    private final InboxAdapter adapter = new InboxAdapter();

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        ads = saved != null && saved.getBoolean("ads");
        root = column();
        LinearLayout bar = row();
        bar.setPadding(dp(20), dp(12), dp(12), dp(10));
        ImageView icon = new ImageView(this);
        icon.setImageResource(R.drawable.ic_envelope);
        icon.setBackground(shape(R.color.icon_background, 14, false));
        bar.addView(icon, dp(42), dp(42));
        TextView title = text("短信分拣", 23, R.color.ink, true);
        title.setPadding(dp(10), 0, 0, 0);
        bar.addView(title, flexible());
        bar.addView(button("设置", R.color.page, R.color.primary,
                v -> startActivity(new Intent(this, SettingsActivity.class))));
        add(root, bar, 0);
        content = column();
        root.addView(content, new LinearLayout.LayoutParams(-1, 0, 1));
        screen(root);
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putBoolean("ads", ads);
    }

    @Override protected void onResume() {
        super.onResume();
        visible = true;
        refreshAccess();
    }

    @Override protected void onStop() {
        visible = false;
        release();
        super.onStop();
    }

    private void release() {
        ui.removeCallbacksAndMessages(null);
        if (scan != null) scan.cancel();
        if (detail != null) detail.cancel();
        scan = null;
        detail = null;
        if (observing) getContentResolver().unregisterContentObserver(observer);
        observing = false;
        if (dialog != null) dialog.dismiss();
        dialog = null;
        if (list != null) list.setAdapter(null);
        list = null;
        page = new InboxReader.Page();
        content.removeAllViews();
    }

    @Override protected void onDestroy() {
        reader.shutdownNow();
        super.onDestroy();
    }

    @Override void refreshAccess() {
        if (!visible) return;
        release();
        if (!store.historyEnabled()) {
            welcome();
            return;
        }
        try {
            getContentResolver().registerContentObserver(Telephony.Sms.CONTENT_URI, true, observer);
            observing = true;
        } catch (RuntimeException denied) {
            // Pull on entry and the refresh button still work if the observer is denied.
        }
        inbox();
        load(true);
    }

    private void welcome() {
        ScrollView scroll = new ScrollView(this);
        LinearLayout intro = column();
        intro.setPadding(dp(20), dp(6), dp(20), dp(28));
        scroll.addView(intro);
        content.addView(scroll, -1, -1);
        intro.addView(pill("保守模式  ·  本机处理", false), -2, -2);
        add(intro, text("保留验证码和取件提醒，单独查看广告与调研。两项功能可以分别开启。", 16, R.color.muted, false), 12);
        LinearLayout sms = card();
        add(sms, text("历史短信分类", 19, R.color.ink, true), 0);
        add(sms, text("授权后只读普通短信。分类结果仅在这里显示，Google 信息中的原文和已读状态不变。", 15, R.color.muted, false), 8);
        boolean tried = !store.smsGranted() && store.prefs.getBoolean(FilterStore.REQUESTED, false);
        add(sms, primary(tried ? "检查短信权限" : "开启历史分类", v -> enableHistory()), 16);
        add(intro, sms, 18);

        LinearLayout notifications = card();
        add(notifications, text("广告通知过滤", 19, R.color.ink, true), 0);
        TextView notice = text(filterStatus() + "。仅移除 Google 信息的明确广告通知。铃声或振动可能先发生。", 15, R.color.muted, false);
        add(notifications, notice, 8);
        add(notifications, softButton(store.notificationGranted() && store.filtering() ? "暂停过滤" : "开启通知过滤",
                v -> toggleFilter()), 16);
        add(intro, notifications, 14);
        add(intro, button("手动检查或试用示例", R.color.page, R.color.primary,
                v -> startActivity(new Intent(this, CheckActivity.class))), 10);
        ui.postDelayed(() -> notice.setText(filterStatus() + "。仅移除 Google 信息的明确广告通知。铃声或振动可能先发生。"), 900);
    }

    private void inbox() {
        LinearLayout controls = column();
        controls.setPadding(dp(18), 0, dp(18), dp(6));
        LinearLayout tools = row();
        tools.addView(text("保守模式", 14, R.color.muted, false), flexible());
        boolean enabled = store.filtering() && store.notificationGranted();
        Button mode = button(enabled ? filterStatus() : "开启通知过滤", R.color.page, R.color.primary, v -> {
            if (enabled) startActivity(new Intent(this, SettingsActivity.class));
            else toggleFilter();
        });
        tools.addView(mode);
        if (enabled) ui.postDelayed(() -> mode.setText(filterStatus()), 900);
        tools.addView(button("刷新", R.color.page, R.color.primary, v -> load(false)));
        add(controls, tools, 0);
        LinearLayout tabs = row();
        keptTab = softButton("", v -> switchTab(false));
        adTab = softButton("", v -> switchTab(true));
        tabs.addView(keptTab, flexible());
        tabs.addView(new View(this), dp(10), 1);
        tabs.addView(adTab, flexible());
        add(controls, tabs, 0);
        status = text("正在读取收件箱…", 13, R.color.muted, false);
        add(controls, status, 12);
        add(content, controls, 0);
        empty = text("", 16, R.color.muted, false);
        empty.setPadding(dp(22), dp(32), dp(22), dp(30));
        add(content, empty, 0);
        list = new ListView(this);
        list.setDivider(new ColorDrawable(Color.TRANSPARENT));
        list.setDividerHeight(dp(9));
        list.setPadding(dp(16), dp(4), dp(16), dp(22));
        list.setClipToPadding(false);
        list.setEmptyView(empty);
        list.setAdapter(adapter);
        list.setOnItemClickListener((p, v, index, id) -> open(adapter.getItem(index)));
        content.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
        updateTabs();
    }

    private void switchTab(boolean unwanted) {
        ads = unwanted;
        updateTabs();
        list.setSelection(0);
    }

    private void updateTabs() {
        keptTab.setText("保留  " + page.kept.size());
        adTab.setText("广告 / 调研  " + page.ads.size());
        for (Button tab : new Button[]{keptTab, adTab}) {
            boolean selected = (tab == adTab) == ads;
            tab.setSelected(selected);
            tab.setTextColor(getColor(selected ? R.color.on_primary : R.color.muted));
            tab.setBackground(shape(selected ? R.color.primary : R.color.surface, 18, !selected));
        }
        empty.setText(scan != null ? "" : ads ? "暂未识别出广告或调研短信。" :
                page.total() == 0 ? "系统收件箱中没有可读取的普通短信。RCS 和彩信不在此列表中。" : "这组暂无短信，请检查广告列表。");
        adapter.notifyDataSetChanged();
    }

    private void load(boolean showFirst) {
        if (!visible || list == null) return;
        if (!store.historyEnabled()) { refreshAccess(); return; }
        if (scan != null) scan.cancel();
        final CancellationSignal job = new CancellationSignal();
        scan = job;
        status.setText("正在分类普通短信…");
        reader.execute(() -> {
            try {
                InboxReader.Page result = InboxReader.scan(getContentResolver(), store, job, (first, total) -> {
                    if (showFirst) ui.post(() -> {
                        if (!current(job)) return;
                        page = first;
                        status.setText("已显示最近 60 条，正在分类全部 " + total + " 条…");
                        updateTabs();
                    });
                });
                ui.post(() -> {
                    if (!current(job)) return;
                    scan = null;
                    page = result;
                    updateTabs();
                    status.setText("共 " + page.total() + " 条普通短信  ·  点按查看原因或纠错");
                });
            } catch (OperationCanceledException ignored) {
                // Replaced with a newer read or the screen is no longer visible.
            } catch (RuntimeException denied) {
                ui.post(() -> {
                    if (job.isCanceled() || !visible || scan != job) return;
                    if (!store.historyEnabled()) { refreshAccess(); return; }
                    scan = null;
                    page = new InboxReader.Page();
                    updateTabs();
                    status.setText("暂时无法读取短信");
                    empty.setText("请在「设置 → 应用信息与权限」检查短信权限，然后刷新。通知过滤仍可单独使用。");
                });
            }
        });
    }

    private boolean current(CancellationSignal job) {
        if (!visible || scan != job || job.isCanceled()) return false;
        if (!store.historyEnabled()) { refreshAccess(); return false; }
        return true;
    }

    private void open(InboxReader.Row item) {
        if (!store.historyEnabled()) { refreshAccess(); return; }
        if (detail != null) detail.cancel();
        final CancellationSignal job = new CancellationSignal();
        detail = job;
        reader.execute(() -> {
            try {
                String body = InboxReader.body(getContentResolver(), item, job);
                ui.post(() -> {
                    if (visible && !job.isCanceled() && store.historyEnabled()) showDetail(item, body);
                });
            } catch (RuntimeException gone) {
                ui.post(() -> {
                    if (!job.isCanceled() && visible) { toast("短信不可用，请刷新"); load(false); }
                });
            }
        });
    }

    private void showDetail(InboxReader.Row item, String body) {
        ScrollView scroll = new ScrollView(this);
        LinearLayout wrap = column();
        wrap.setPadding(dp(22), dp(12), dp(22), dp(8));
        scroll.addView(wrap);
        add(wrap, text(DateUtils.formatDateTime(this, item.date, DateUtils.FORMAT_SHOW_DATE
                | DateUtils.FORMAT_SHOW_YEAR | DateUtils.FORMAT_SHOW_TIME), 13, R.color.muted, false), 0);
        TextView full = text(body, 17, R.color.ink, false);
        full.setTextIsSelectable(true);
        add(wrap, full, 12);
        add(wrap, text("分类依据 · " + item.result.reason, 14, R.color.muted, true), 16);
        if (item.result != SmsClassifier.Result.ALLOWED) {
            add(wrap, softButton(item.result.unwanted ? "移至保留" : "标为广告", v -> {
                store.mark(item.key, !item.result.unwanted);
                dialog.dismiss();
                load(false);
            }), 14);
            if (!item.sender.isEmpty() && item.sender.length() <= 48 && !item.sender.contains("\n")
                    && !item.sender.contains("\r")) {
                add(wrap, softButton("将此发件人加入白名单", v -> {
                    String existing = store.value(FilterStore.SENDERS);
                    if (existing.split("\n").length >= 100) { toast("白名单已满，请在设置中管理"); return; }
                    store.saveRules(FilterStore.SENDERS, existing.isEmpty() ? item.sender : existing + "\n" + item.sender);
                    dialog.dismiss();
                    toast("已加入白名单，可在设置中移除");
                    load(false);
                }), 8);
            }
        } else {
            add(wrap, text("此号码始终保留。可在设置中编辑白名单。", 14, R.color.muted, false), 10);
        }
        if (store.label(item.key) != null) {
            add(wrap, button("恢复自动分类", R.color.surface, R.color.primary, v -> {
                store.mark(item.key, null);
                dialog.dismiss();
                load(false);
            }), 8);
        }
        dialog = new AlertDialog.Builder(this).setTitle(item.sender.isEmpty() ? "未知发件人" : item.sender)
                .setView(scroll).setPositiveButton("关闭", null).show();
        dialog.setOnDismissListener(d -> { if (dialog == d) dialog = null; });
    }

    private final class InboxAdapter extends BaseAdapter {
        private List<InboxReader.Row> rows() { return ads ? page.ads : page.kept; }
        @Override public int getCount() { return rows().size(); }
        @Override public InboxReader.Row getItem(int position) { return rows().get(position); }
        @Override public long getItemId(int position) { return getItem(position).id; }
        @Override public boolean hasStableIds() { return true; }
        @Override public View getView(int position, View reuse, ViewGroup parent) {
            Holder holder = reuse == null ? new Holder() : (Holder) reuse.getTag();
            holder.bind(getItem(position));
            return holder.box;
        }
    }

    private final class Holder {
        final LinearLayout box = card();
        final TextView sender = text("", 16, R.color.ink, true);
        final TextView date = text("", 12, R.color.muted, false);
        final TextView summary = text("", 15, R.color.ink, false);
        final TextView reason = text("", 13, R.color.keep_text, true);
        Holder() {
            box.setTag(this);
            LinearLayout head = row();
            sender.setSingleLine();
            sender.setEllipsize(TextUtils.TruncateAt.END);
            head.addView(sender, flexible());
            head.addView(date);
            add(box, head, 0);
            summary.setMaxLines(2);
            summary.setEllipsize(TextUtils.TruncateAt.END);
            add(box, summary, 6);
            add(box, reason, 8);
        }
        void bind(InboxReader.Row item) {
            Matcher brand = BRAND.matcher(item.snippet);
            String label = item.sender.isEmpty() ? "未知发件人" : item.sender;
            sender.setText(brand.find() ? brand.group(1) + "  ·  " + label : label);
            date.setText(DateUtils.formatDateTime(MainActivity.this, item.date,
                    DateUtils.isToday(item.date) ? DateUtils.FORMAT_SHOW_TIME : DateUtils.FORMAT_SHOW_DATE | DateUtils.FORMAT_ABBREV_MONTH));
            summary.setText(item.snippet);
            reason.setText(item.result.reason);
            reason.setTextColor(getColor(item.result.unwanted ? R.color.ad_text : R.color.keep_text));
        }
    }
}
