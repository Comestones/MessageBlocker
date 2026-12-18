package local.smsfilter;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/** One paragraph is one item. Line wraps inside a paragraph stay together. */
public final class MessageBatch {
    public static final int MAX_CHARS = 16384;
    private static final int MAX_ITEMS = 100;
    private static final Pattern BREAK = Pattern.compile("\\n(?:[\\t\\p{Z}]*\\n)+");

    public static final class Item {
        public final String body;
        public final SmsClassifier.Result result;

        private Item(String body, FilterRules rules) {
            this.body = body;
            this.result = rules.classify("", body, null);
        }
    }

    public final List<Item> kept = new ArrayList<>();
    public final List<Item> unwanted = new ArrayList<>();

    public MessageBatch(String input) {
        this(input, FilterRules.EMPTY);
    }

    public MessageBatch(String input, FilterRules rules) {
        if (input.length() > MAX_CHARS) throw new IllegalArgumentException("内容过长，请分批检查。");
        String normalized = input.replace("\r\n", "\n").replace('\r', '\n');
        for (String part : BREAK.split(normalized)) {
            String text = part.trim();
            if (text.isEmpty()) continue;
            if (kept.size() + unwanted.size() >= MAX_ITEMS) {
                throw new IllegalArgumentException("一次最多检查 100 条，请分批粘贴。");
            }
            Item item = new Item(text, rules);
            (item.result.unwanted ? unwanted : kept).add(item);
        }
        if (kept.isEmpty() && unwanted.isEmpty()) throw new IllegalArgumentException("请先输入短信内容。");
    }
}
