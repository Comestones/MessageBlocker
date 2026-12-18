package local.smsfilter;

import java.util.HashSet;
import java.util.Set;
import java.util.regex.Pattern;
import local.smsfilter.SmsClassifier.Result;

/** Immutable snapshot shared by the inbox, text checker and notification listener. */
public final class FilterRules {
    public static final String GOOGLE_MESSAGES = "com.google.android.apps.messaging";
    private static final Pattern PHONE = Pattern.compile("\\+?[0-9]{3,24}");
    private static final Pattern SIGNED = Pattern.compile("^[【\\[][^】\\]\\n]{1,24}[】\\]]");
    private static final Pattern STRONG = Pattern.compile(
            "退订|拒收|回复.{1,5}取消|活动详情|立即抢购|立即领券|[0-9]到[0-9]分|满意度调查");
    public static final FilterRules EMPTY = new FilterRules("", "");
    private final Set<String> senders = new HashSet<>();
    private final Set<String> keywords = new HashSet<>();

    public FilterRules(String allowed, String custom) {
        for (String line : allowed.split("\n")) {
            String id = senderKey(line);
            if (!id.isEmpty()) senders.add(id);
        }
        for (String line : custom.split("\n")) {
            String term = SmsClassifier.normalize(line);
            if (term.codePointCount(0, term.length()) >= 2) keywords.add(term);
        }
    }

    static String senderKey(String sender) {
        if (sender == null) return "";
        String s = SmsClassifier.normalize(sender);
        if (s.startsWith("tel:")) s = s.substring(4);
        String compact = s.replace("-", "").replace("(", "").replace(")", "");
        if (!PHONE.matcher(compact).matches()) return s;
        if (compact.startsWith("+86") && compact.length() > 5) return compact.substring(3);
        if (compact.startsWith("0086") && compact.length() > 6) return compact.substring(4);
        return compact;
    }

    public boolean allowed(String sender) {
        return !senders.isEmpty() && senders.contains(senderKey(sender));
    }

    boolean hasKeyword(String normalized) {
        for (String word : keywords) if (normalized.contains(word)) return true;
        return false;
    }

    public Result classify(String sender, String body, Boolean markedAd) {
        if (allowed(sender)) return Result.ALLOWED;
        if (markedAd != null) return markedAd ? Result.MARKED_AD : Result.MARKED_KEEP;
        return SmsClassifier.classify(body, this);
    }

    /** Dismissal is stricter than categorization. Never infer an address from a body. */
    public boolean mayDismiss(String packageName, String address, String title, String body) {
        if (!GOOGLE_MESSAGES.equals(packageName) || body == null || body.length() > 4096) return false;
        if (allowed(address) || allowed(title)) return false;
        // A display name cannot rule out a whitelisted phone number.
        if (!senders.isEmpty() && !PHONE.matcher(senderKey(address)).matches()
                && !PHONE.matcher(senderKey(title)).matches()) return false;
        String text = body.trim();
        if (text.isEmpty() || text.contains("…") || text.contains("...") || text.contains("\uFFFD")
                || text.contains("•••") || text.contains("***") || text.contains("内容已隐藏")
                || text.contains("敏感内容") || text.contains("已隐去")) return false;
        Result result = SmsClassifier.classify(text, this);
        if (!result.unwanted) return false;
        return SIGNED.matcher(text).find() || STRONG.matcher(SmsClassifier.normalize(text)).find();
    }
}
