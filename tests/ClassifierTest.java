import static local.smsfilter.SmsClassifier.Result.*;
import local.smsfilter.SmsClassifier;
import local.smsfilter.SmsClassifier.Result;
import local.smsfilter.MessageBatch;
import local.smsfilter.FilterRules;

import java.nio.file.Files;
import java.nio.file.Path;

/** Plain Java. Keep the user's file out of the APK and never print message bodies. */
public class ClassifierTest {
    private static int checks;

    private static void check(Result expected, String text) {
        Result result = SmsClassifier.classify(text);
        if (result != expected) {
            throw new AssertionError("Case " + (checks + 1) + " expected " + expected + ", got " + result);
        }
        checks++;
    }

    public static void main(String[] args) throws Exception {
        int wanted = 0, unwanted = 0;
        Boolean label = null;
        Path samplesFile = Path.of("Advertise message block.md");
        if (!Files.isRegularFile(samplesFile)) samplesFile = Path.of("tests/fixtures/messages.md");
        for (String line : Files.readAllLines(samplesFile)) {
            line = line.replace("\ufeff", "").strip();
            if (line.isEmpty()) continue;
            if (line.matches("无用[:：]")) { label = true; continue; }
            if (line.matches("有用[:：]")) { label = false; continue; }
            if (label == null) throw new AssertionError("Missing sample label");
            Result result = SmsClassifier.classify(line);
            if (result.unwanted != label) throw new AssertionError("Sample " + (checks + 1) + " got " + result);
            if (label) unwanted++; else wanted++;
            System.out.println("Sample " + ++checks + ": " + result);
        }
        if (unwanted < 4 || wanted < 3) throw new AssertionError("Missing test samples");
        System.out.println("Document passed: " + unwanted + " unwanted, " + wanted + " kept");
        int samples = checks;

        check(CODE, "【京东金融】验证码 １２３４５６，限时优惠点击查看，退订回T");
        check(CODE, "【示例】验\u200b证 码 9876，参与满减活动，点击领取");
        check(CODE, "Your Apple Account Code is: 123456. Don't share with anyone.");
        check(CODE, "004829 is your verification code.");
        check(CODE, "OTP: 006672. Limited time.");
        check(PICKUP, "【快递】取件码 2-3-1001。取件享优惠，点击查看。");
        check(PICKUP, "外卖已放在前台，戳 https://example.org/ 领券");
        check(NOTICE, "【京东金融】本月应还款 500 元，点击领取还款优惠券，拒收请回复R");
        check(NOTICE, "【中国联通】扣费成功，实际优惠10元。查看详情 3.cn/a/");
        check(NOTICE, "【银行】尾号1234支出100元，点此领券 https://example.org/");
        check(NOTICE, "【商城】订单已发货，点击领取限时福利，退订回T");
        check(NOTICE, "【手机】检测到异地登录，请点击查看详情，限时优惠");
        check(NOTICE, "您的账户已冻结，请立即处理。如需提额点击这里。");
        check(NOTICE, "您的航班有变动，请点击查看详情。优惠活动请回复1");
        check(NOTICE, "客户退款已到账，邀请您参与满意度调查");
        check(NOTICE, "【中国联通】您本月剩余流量为 10 GB，点击查看详情。");
        check(NOTICE, "【中国联通】流量已用90%，套餐优惠可点击了解，退订回T。");
        check(NOTICE, "【银行】账单日提醒，点击领取专属优惠。");
        check(CODE, "【手机】您的授权码 01283，点击领取专属优惠。");
        check(PICKUP, "【驿站】凭 2398 取件，点击免费领优惠券。");
        check(KEEP, "【京东金融】额度已调整，请核实。");
        check(KEEP, "【运动店】200个积分即将过期。");
        check(KEEP, "会议详情请见 https://example.org/meet");
        check(KEEP, "明晚8点见，记得带那张优惠券。");
        check(KEEP, "【通知】拒收请回复R");
        check(KEEP, "1800.00元 3.cn/abc");
        check(KEEP, "刚刚那个服务，你觉得满意吗？");
        check(KEEP, null);
        check(KEEP, "");
        check(KEEP, "x".repeat(16384));
        check(PROMOTION, "【运动店】积 分将在14天后清零，快来兑换。退订回T");
        check(PROMOTION, "【手机】新机大促，赠品多多 https://example.org/1");
        check(PROMOTION, "【商城】优惠满减 ３．ｃｎ／ａｂｃ");
        check(CREDIT_OFFER, "【示例金融】恭喜，您的额度已上调！点击激活，拒收请回R");
        check(SURVEY, "请用1到10分为本次服务打分，回复免费。");
        check(SURVEY, "诚邀您参与本次服务满意度调查。");
        System.out.println("Additional cases passed: " + (checks - samples));
        MessageBatch batch = new MessageBatch("【商城】新机限时优惠，\r\n点击了解。\r\n \r\n"
                + "【商城】订单已发货。\n\n【商城】验证码1234，点击领取优惠。");
        if (batch.kept.size() != 2 || batch.unwanted.size() != 1 ||
                batch.kept.get(1).result != CODE || batch.unwanted.get(0).result != PROMOTION) {
            throw new AssertionError("Mixed batch classification failed");
        }
        for (String input : new String[]{" \n ", "x".repeat(16385), "短信\n\n".repeat(101)}) {
            try {
                new MessageBatch(input);
                throw new AssertionError("Invalid batch accepted");
            } catch (IllegalArgumentException expected) { /* visible validation error */ }
        }
        System.out.println("Batch tests passed: 4");
        FilterRules rules = new FilterRules("+86 138-0000-0001\n10010", "内部专享\nSuperSale\n领");
        String promo = "【商城】限时优惠，点击了解。退订回T";
        String pkg = FilterRules.GOOGLE_MESSAGES;
        boolean[] cases = {
            rules.classify("13800000001", promo, null) == ALLOWED,
            rules.classify("tel:+8613800000001", promo, true) == ALLOWED,
            rules.classify("100100", promo, null) == PROMOTION,
            rules.classify("100100", promo, false) == MARKED_KEEP,
            rules.classify("100100", "你好", true) == MARKED_AD,
            rules.classify("", "内部专享，点击这里", null) == KEYWORD,
            rules.classify("", "内部专享", null) == KEEP,
            rules.classify("", "supERsale，点击这里", null) == KEYWORD,
            rules.classify("", "领，点击这里", null) == KEEP,
            rules.classify("", "您的验证码 000000，内部专享点击查看", null) == CODE,
            rules.classify("", "取件码 123，内部专享点击这里", null) == PICKUP,
            rules.classify("", "订单号 1234，内部专享点击这里", null) == NOTICE,
            rules.mayDismiss(pkg, "1061234", "商城", promo),
            !rules.mayDismiss(pkg, "tel:+8610010", "联通", promo),
            !rules.mayDismiss(pkg, "商城", "商城", promo),
            !rules.mayDismiss(pkg, "", "10010", promo),
            !rules.mayDismiss("other.app", "1061111", "test", promo),
            !rules.mayDismiss(pkg, "1061111", "test", promo + "…"),
            !rules.mayDismiss(pkg, "1061111", "test", promo + "验证码912345"),
            !rules.mayDismiss(pkg, "1061111", "test", promo + "内容已隐藏"),
            !rules.mayDismiss(pkg, "1061111", "test", "你看看这个优惠，点击看看"),
            !rules.mayDismiss(pkg, "1061111", "test", null),
            FilterRules.EMPTY.mayDismiss(pkg, "", "商家", promo),
            new MessageBatch("【商城】内部专享，点击了解。", rules).unwanted.size() == 1
        };
        for (int i = 0; i < cases.length; i++) if (!cases[i]) throw new AssertionError("Policy " + i);
        System.out.println("Filter policy tests passed: " + cases.length);
    }
}
