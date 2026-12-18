package local.smsfilter;

import android.app.AlertDialog;
import android.content.Intent;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import java.util.LinkedHashSet;

public final class SettingsActivity extends AccessScreen {
    private LinearLayout page;
    private final Runnable update = () -> refreshAccess();

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        ScrollView root = new ScrollView(this);
        page = column();
        page.setPadding(dp(20), dp(12), dp(20), dp(32));
        root.addView(page);
        screen(root);
    }

    @Override protected void onResume() {
        super.onResume();
        refreshAccess();
        page.postDelayed(update, 800);
    }

    @Override protected void onPause() {
        page.removeCallbacks(update);
        super.onPause();
    }

    @Override void refreshAccess() {
        page.removeAllViews();
        LinearLayout header = row();
        header.addView(text("分拣设置", 24, R.color.ink, true), flexible());
        header.addView(button("完成", R.color.page, R.color.primary, v -> finish()));
        add(page, header, 0);

        boolean history = store.historyEnabled();
        LinearLayout inbox = section(history ? "已开启历史分类" : "历史短信分类",
                "仅在查看时读取普通 SMS 收件箱，不另存正文。关闭后将停止读取，系统权限可在应用信息中撤销。");
        add(inbox, softButton(history ? "停止读取历史短信" : "开启历史分类", v -> {
            if (history) {
                store.prefs.edit().putBoolean(FilterStore.HISTORY, false).apply();
                refreshAccess();
            } else enableHistory();
        }), 12);
        add(inbox, button("应用信息与权限", R.color.surface, R.color.primary, v -> appSettings()), 2);

        boolean granted = store.notificationGranted();
        LinearLayout notices = section(filterStatus(), "只尝试移除 Google 信息的明确广告通知。合并、隐藏或内容不明的通知会保留。累计请求移除 "
                + store.prefs.getInt(FilterStore.COUNT, 0) + " 次。");
        if (store.filtering() && !granted) {
            add(notices, softButton("前往通知授权", v -> notificationSettings()), 12);
            add(notices, button("取消启用", R.color.surface, R.color.primary, v -> {
                store.prefs.edit().putBoolean(FilterStore.ENABLED, false).apply();
                refreshAccess();
            }), 2);
        } else {
            add(notices, softButton(store.filtering() ? "暂停过滤" : "开启通知过滤", v -> toggleFilter()), 12);
            if (granted) add(notices, button("管理通知使用权", R.color.surface, R.color.primary,
                    v -> notificationSettings()), 2);
        }
        LinearLayout rules = section("保守模式", "验证码、取件码与交易提醒优先保留。自定义广告词还需和链接、退订提示等推广引导同时出现。");
        ruleButton(rules, FilterStore.SENDERS, "发件人白名单");
        ruleButton(rules, FilterStore.WORDS, "自定义广告词");
        add(rules, button("清除手动分类", R.color.surface, R.color.primary, v ->
                new AlertDialog.Builder(this).setTitle("恢复所有自动分类？")
                        .setMessage("只清除本应用对单条短信的手动标记。白名单、广告词和原短信都会保留。")
                        .setNegativeButton("取消", null).setPositiveButton("恢复", (d, w) -> {
                            store.clearMarks();
                            toast("已恢复自动分类");
                        }).show()), 2);
        add(page, primary("手动检查短信", v -> startActivity(new Intent(this, CheckActivity.class))), 18);
        add(page, text("短信分拣 1.0  ·  离线运行\n保留 Google 信息为默认应用。不会发送短信、修改原收件箱或举报号码。", 13, R.color.muted, false), 18);
    }

    private LinearLayout section(String title, String summary) {
        LinearLayout box = card();
        add(box, text(title, 18, R.color.ink, true), 0);
        add(box, text(summary, 14, R.color.muted, false), 6);
        add(page, box, 14);
        return box;
    }

    private void ruleButton(LinearLayout box, String key, String name) {
        String raw = store.value(key);
        int count = raw.isEmpty() ? 0 : raw.split("\n").length;
        add(box, softButton(name + "  ·  " + count, v -> editRules(key, name, raw)), 10);
    }

    private void editRules(String key, String name, String raw) {
        boolean whitelist = FilterStore.SENDERS.equals(key);
        LinearLayout content = column();
        content.setPadding(dp(22), dp(12), dp(22), 0);
        EditText entries = new EditText(this);
        entries.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        entries.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        entries.setGravity(Gravity.TOP | Gravity.START);
        entries.setMinLines(4);
        entries.setMaxLines(8);
        entries.setTextColor(getColor(R.color.ink));
        entries.setHintTextColor(getColor(R.color.muted));
        entries.setHint(whitelist ? "每行一个号码或发件人 ID" : "每行一个词，例如「专享权益」");
        entries.setText(raw);
        add(content, entries, 0);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle(name)
                .setMessage(whitelist ? "按完整号码或发件人 ID 匹配，优先级最高。无法核对号码的通知也会保留。"
                        : "每行 2 至 48 个字符，最多 100 个词。只按字面匹配。")
                .setView(content).setNegativeButton("取消", null).setPositiveButton("保存", null).show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            LinkedHashSet<String> lines = new LinkedHashSet<>();
            for (String part : entries.getText().toString().split("\n")) {
                String word = part.trim();
                String normalized = SmsClassifier.normalize(word);
                if (normalized.isEmpty()) continue;
                if (word.length() > 48 || (!whitelist && normalized.codePointCount(0, normalized.length()) < 2)) {
                    entries.setError("每项最多 48 个字符，广告词至少 2 个字符");
                    return;
                }
                lines.add(word);
            }
            if (lines.size() > 100) { entries.setError("最多可设置 100 项"); return; }
            store.saveRules(key, String.join("\n", lines));
            dialog.dismiss();
            refreshAccess();
        });
    }
}
