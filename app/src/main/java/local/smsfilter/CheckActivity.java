package local.smsfilter;

import android.content.Intent;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;

/** Voluntary share / paste flow, independent of both permissions. */
public final class CheckActivity extends BaseScreen {
    private static final String EXAMPLES =
            "【商城】新机限时优惠，赠品加码。点击查看活动详情，退订回T。\n\n"
            + "【配送】您的外卖已放入餐柜，取餐码 A012，请及时取餐。\n\n"
            + "【网络服务】请用1到10分评价今天的服务，回复免费。\n\n"
            + "Your verification code is 000000. Do not share it.";

    private ScrollView scroll;
    private LinearLayout page;
    private EditText editor;
    private MessageBatch batch;
    private boolean showUnwanted;
    private String original;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        page = column();
        page.setPadding(dp(22), dp(24), dp(22), dp(28));
        scroll.addView(page, new ScrollView.LayoutParams(-1, -2));
        screen(scroll);

        String text = "";
        boolean checkImmediately = false;
        Object previous = getLastNonConfigurationInstance();
        if (previous instanceof String[]) {
            String[] saved = (String[]) previous;
            text = saved[0];
            checkImmediately = !saved[1].equals("edit");
            showUnwanted = saved[1].equals("unwanted");
        } else if (state == null && Intent.ACTION_SEND.equals(getIntent().getAction())) {
            CharSequence shared = getIntent().getCharSequenceExtra(Intent.EXTRA_TEXT);
            if (shared != null && shared.length() <= MessageBatch.MAX_CHARS) {
                text = shared.toString();
                checkImmediately = true;
            } else {
                toast("未收到可处理的短信，请粘贴纯文本或分批分享。");
            }
            setIntent(new Intent());
        }
        renderEditor(text);
        if (checkImmediately) classify();
    }

    @Override public Object onRetainNonConfigurationInstance() {
        return batch == null
                ? new String[]{editor.getText().toString(), "edit"}
                : new String[]{original, showUnwanted ? "unwanted" : "kept"};
    }

    private void top() {
        page.removeAllViews();
        scroll.scrollTo(0, 0);
        LinearLayout header = row();
        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.ic_envelope);
        logo.setBackground(shape(R.color.icon_background, 14, false));
        header.addView(logo, dp(44), dp(44));
        TextView heading = text("手动检查", 22, R.color.ink, true);
        heading.setPadding(dp(12), 0, dp(4), 0);
        header.addView(heading, flexible());
        TextView badge = text("本机", 12, R.color.keep_text, true);
        badge.setPadding(dp(12), dp(6), dp(12), dp(6));
        badge.setBackground(shape(R.color.keep_bg, 22, false));
        header.addView(badge);
        add(page, header, 0);
    }

    private void renderEditor(String value) {
        batch = null;
        original = null;
        top();
        LinearLayout box = column();
        box.setBackground(shape(R.color.surface, 22, true));
        box.setPadding(dp(18), dp(6), dp(12), dp(16));
        LinearLayout head = row();
        head.addView(text("短信内容", 15, R.color.ink, true), flexible());
        head.addView(button("清空", R.color.surface, R.color.primary, v -> editor.setText("")));
        add(box, head, 0);
        editor = new EditText(this);
        editor.setSaveEnabled(false);
        editor.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        editor.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        editor.setTextSize(17);
        editor.setTextColor(getColor(R.color.ink));
        editor.setHintTextColor(getColor(R.color.muted));
        editor.setMinLines(5);
        editor.setMaxLines(9);
        editor.setGravity(Gravity.TOP | Gravity.START);
        editor.setBackground(null);
        editor.setPadding(0, dp(8), dp(4), dp(8));
        editor.setHint("粘贴短信，或从 Google 信息分享文字到这里");
        editor.setText(value);
        add(box, editor, 0);
        add(box, text("多条短信请用空行隔开", 13, R.color.muted, false), 12);
        add(page, box, 26);
        add(page, button("查看分类", R.color.primary, R.color.on_primary, v -> classify()), 16);
        Button sample = button("试用 4 条示例", R.color.keep_bg, R.color.keep_text, v -> {
            if (editor.length() == 0) {
                editor.setText(EXAMPLES);
                classify();
            } else {
                toast("试用示例前，请先清空现有内容。");
            }
        });
        add(page, sample, 10);
        add(page, text("判断依据", 17, R.color.ink, true), 30);
        add(page, text("优先保留验证码、取件码和交易提醒。促销或提额内容还需要有链接、退订提示等推广特征。邀请评分的短信也会归入广告。", 15, R.color.muted, false), 8);
        footer();
    }

    private void classify() {
        original = editor.getText().toString();
        try {
            batch = new MessageBatch(original, new FilterStore(this).rules());
        } catch (IllegalArgumentException e) {
            toast(e.getMessage());
            return;
        }
        getSystemService(InputMethodManager.class).hideSoftInputFromWindow(editor.getWindowToken(), 0);
        if (batch.kept.isEmpty()) showUnwanted = true;
        if (batch.unwanted.isEmpty()) showUnwanted = false;
        editor = null;
        renderResults();
    }

    private void renderResults() {
        top();
        LinearLayout header = row();
        header.addView(text("分类结果", 19, R.color.ink, true), flexible());
        header.addView(button("返回编辑", R.color.page, R.color.primary, v -> renderEditor(original)));
        add(page, header, 20);
        LinearLayout switcher = row();
        switcher.addView(tab(false), flexible());
        switcher.addView(new View(this), dp(10), 1);
        switcher.addView(tab(true), flexible());
        add(page, switcher, 6);
        List<MessageBatch.Item> items = showUnwanted ? batch.unwanted : batch.kept;
        if (items.isEmpty()) {
            add(page, text(showUnwanted ? "这批短信里没有识别出广告。" : "这批短信均被判为广告或调研。",
                    15, R.color.muted, false), 24);
        }
        for (MessageBatch.Item item : items) {
            LinearLayout card = column();
            card.setPadding(dp(18), dp(16), dp(18), dp(18));
            card.setBackground(shape(R.color.surface, 18, true));
            TextView reason = text(item.result.reason, 14,
                    showUnwanted ? R.color.ad_text : R.color.keep_text, true);
            reason.setPadding(dp(10), dp(5), dp(10), dp(5));
            reason.setBackground(shape(showUnwanted ? R.color.ad_bg : R.color.keep_bg, 10, false));
            card.addView(reason, -2, -2);
            add(card, text(item.body, 16, R.color.ink, false), 12);
            add(page, card, 14);
        }
        add(page, button("清空并重新检查", R.color.primary, R.color.on_primary, v -> {
            showUnwanted = false;
            renderEditor("");
        }), 22);
        add(page, text("分类只表示内容类型，无法验证发件人或链接的真伪。", 14, R.color.muted, false), 16);
        footer();
    }

    private Button tab(boolean unwanted) {
        boolean active = showUnwanted == unwanted;
        String label = unwanted ? "广告 / 调研  " + batch.unwanted.size() : "建议保留  " + batch.kept.size();
        Button b = button(label, active ? R.color.primary : R.color.surface,
                active ? R.color.on_primary : R.color.muted, v -> {
                    showUnwanted = unwanted;
                    renderResults();
                });
        b.setSelected(active);
        return b;
    }

    private void footer() {
        add(page, text("本页只处理你提供的文字，不保存检查记录。", 13, R.color.muted, false), 22);
    }
}
