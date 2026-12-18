package local.smsfilter;

import android.content.ContentResolver;
import android.database.Cursor;
import android.os.CancellationSignal;
import android.provider.Telephony.Sms;

import java.util.ArrayList;
import java.util.List;

/** Read-only provider access. A row in the UI holds a short preview, never a database copy. */
final class InboxReader {
    static final class Row {
        final long id, date;
        final String sender, snippet, key;
        final SmsClassifier.Result result;
        Row(long id, long date, String sender, String body, FilterRules rules, FilterStore store) {
            this.id = id;
            this.date = date;
            this.sender = sender == null ? "" : sender;
            this.key = id + ":" + date;
            this.result = rules.classify(this.sender, body, store.label(key));
            if (body == null || body.isEmpty()) snippet = "（无文字内容）";
            else snippet = (body.length() > 140 ? body.substring(0, 140) + "…" : body)
                    .replace('\n', ' ').replace('\r', ' ').trim();
        }
    }

    static final class Page {
        final List<Row> kept = new ArrayList<>();
        final List<Row> ads = new ArrayList<>();
        int total() { return kept.size() + ads.size(); }
        Page firstRows() {
            Page first = new Page();
            first.kept.addAll(kept);
            first.ads.addAll(ads);
            return first;
        }
    }

    interface Progress { void first(Page page, int total); }

    static Page scan(ContentResolver resolver, FilterStore store, CancellationSignal stop, Progress progress) {
        FilterRules rules = store.rules();
        Page page = new Page();
        String[] fields = {Sms._ID, Sms.DATE, Sms.ADDRESS, Sms.BODY};
        try (Cursor c = resolver.query(Sms.Inbox.CONTENT_URI, fields, null, null,
                Sms.DATE + " DESC, " + Sms._ID + " DESC", stop)) {
            if (c == null) throw new IllegalStateException("No SMS cursor");
            int count = c.getCount();
            while (c.moveToNext()) {
                stop.throwIfCanceled();
                Row row = new Row(c.getLong(0), c.getLong(1), c.getString(2), c.getString(3), rules, store);
                (row.result.unwanted ? page.ads : page.kept).add(row);
                if (page.total() == 60 && count > 60) progress.first(page.firstRows(), count);
            }
        }
        return page;
    }

    static String body(ContentResolver resolver, Row row, CancellationSignal stop) {
        try (Cursor c = resolver.query(Sms.Inbox.CONTENT_URI, new String[]{Sms.BODY},
                Sms._ID + "=? AND " + Sms.DATE + "=?",
                new String[]{Long.toString(row.id), Long.toString(row.date)}, null, stop)) {
            if (c == null || !c.moveToFirst()) throw new IllegalStateException("SMS no longer available");
            String value = c.getString(0);
            return value == null ? "" : value;
        }
    }
}
