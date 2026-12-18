package local.smsfilter;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

abstract class BaseScreen extends Activity {
    void screen(View root) {
        getWindow().setDecorFitsSystemWindows(false);
        root.setOnApplyWindowInsetsListener((v, wi) -> {
            android.graphics.Insets i = wi.getInsets(WindowInsets.Type.systemBars()
                    | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
            v.setPadding(i.left, i.top, i.right, i.bottom);
            return wi;
        });
        setContentView(root);
    }

    void appSettings() {
        try {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", getPackageName(), null)));
        } catch (RuntimeException e) {
            toast("请在系统设置中打开「应用 → 短信分拣」");
        }
    }

    LinearLayout card() {
        LinearLayout result = column();
        result.setPadding(dp(18), dp(16), dp(18), dp(16));
        result.setBackground(shape(R.color.surface, 20, true));
        return result;
    }

    TextView pill(String label, boolean ad) {
        TextView v = text(label, 12, ad ? R.color.ad_text : R.color.keep_text, true);
        v.setPadding(dp(10), dp(5), dp(10), dp(5));
        v.setBackground(shape(ad ? R.color.ad_bg : R.color.keep_bg, 18, false));
        return v;
    }

    Button softButton(String label, View.OnClickListener click) {
        return button(label, R.color.keep_bg, R.color.keep_text, click);
    }

    Button primary(String label, View.OnClickListener click) {
        return button(label, R.color.primary, R.color.on_primary, click);
    }

    protected int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
    protected void toast(String value) { Toast.makeText(this, value, Toast.LENGTH_SHORT).show(); }
    protected LinearLayout.LayoutParams flexible() { return new LinearLayout.LayoutParams(0, -2, 1); }
    protected LinearLayout column() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }
    protected LinearLayout row() {
        LinearLayout layout = new LinearLayout(this);
        layout.setGravity(Gravity.CENTER_VERTICAL);
        return layout;
    }
    protected void add(LinearLayout parent, View view, int gap) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = dp(gap);
        parent.addView(view, p);
    }
    protected GradientDrawable shape(int color, int radius, boolean border) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(getColor(color));
        d.setCornerRadius(dp(radius));
        if (border) d.setStroke(dp(1), getColor(R.color.stroke));
        return d;
    }
    protected TextView text(String value, int size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(value);
        t.setTextSize(size);
        t.setTextColor(getColor(color));
        t.setLineSpacing(dp(2), 1.08f);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }
    protected Button button(String label, int bg, int fg, View.OnClickListener action) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextColor(getColor(fg));
        b.setTextSize(15);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setStateListAnimator(null);
        b.setMinHeight(dp(50));
        b.setMinWidth(dp(60));
        b.setPadding(dp(12), dp(10), dp(12), dp(10));
        b.setBackground(new RippleDrawable(android.content.res.ColorStateList.valueOf(0x24000000),
                shape(bg, 20, false), null));
        b.setOnClickListener(action);
        return b;
    }
}
