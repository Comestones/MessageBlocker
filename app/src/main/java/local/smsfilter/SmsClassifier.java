package local.smsfilter;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

/** Offline, per-message triage. A KEEP result says nothing about sender authenticity. */
public final class SmsClassifier {
    private SmsClassifier() {}

    public enum Result {
        CODE(false, "验证码或登录口令"),
        PICKUP(false, "取件或取餐通知"),
        NOTICE(false, "交易、履约或安全提醒"),
        SURVEY(true, "邀请评分或填写问卷"),
        CREDIT_OFFER(true, "推广提额或借款"),
        PROMOTION(true, "促销内容和推广引导"),
        KEEP(false, "未发现明确广告特征"),
        ALLOWED(false, "白名单"),
        KEYWORD(true, "自定义广告词和推广引导"),
        MARKED_KEEP(false, "手动保留"),
        MARKED_AD(true, "手动标为广告");

        public final boolean unwanted;
        public final String reason;

        Result(boolean unwanted, String reason) {
            this.unwanted = unwanted;
            this.reason = reason;
        }
    }

    private static final Pattern SPACES = Pattern.compile("[\\s\\p{Z}\\p{Cf}]+");
    private static final Pattern CODE = Pattern.compile(
            "验证码|验证代码|动态(?:口令|密码|码)|校验码|登录码|登入码|安全码|确认码|短信口令|一次性密码|授权码|认证码|激活码|短信密码"
            + "|verificationcode|accountcode|securitycode|logincode|sign-?incode"
            + "|one-?time(?:pass(?:word|code)|code)|auth(?:entication)?code|passcode"
            + "|(?:otp|yourcode|usecode)\\D{0,12}[0-9]{4,8}|[0-9]{4,8}(?:isyour|is)(?:otp|code)");
    private static final Pattern PICKUP = Pattern.compile(
            "取(?:件|货|餐|物|票|快递|药|包裹)(?:码|号|密码|凭证)|提货码|收货码|开柜码|提取码"
            + "|(?:包裹|快递|外卖|餐品|订单).{0,20}(?:已存|已放|已到|已送达|已入柜|待取)"
            + "|pickupcode|collectioncode|柜机密码|取件通知|取件凭证|取货通知|凭.{0,12}取件");
    private static final Pattern NOTICE = Pattern.compile(
            "扣款|扣费|转账|入账|到账|支出|存入|提现|退款|还款|应还|待还|逾期|欠费|停机|缴费"
            + "|(?:支付|付款|消费|充值|交易|转入|转出|汇款|代扣|还贷)(?:成功|失败|人民币|[0-9¥￥])"
            + "|(?:账单|账户|尾号).{0,24}(?:余额|消费|收入|变动|生成|出账|应付|支付|交易|还清|到期)"
            + "|已发货|已签收|派送中|正在派送|配送中|订单.{0,16}(?:已取消|已完成|已确认|已支付|配送|待支付)"
            + "|异常登录|异地登录|登录提醒|登录异常|安全提醒|风险提示|非本人操作|账号被盗"
            + "|(?:密码|手机号|绑定).{0,10}(?:修改|更改|变更|重置)|冻结|挂失"
            + "|预约(?:成功|提醒|已确认)|挂号成功|就诊提醒|车次|航班|登机口|检票口|预警|应急通知"
            + "|paymentreceived|paymentconfirmed|newlogin|securityalert|outfordelivery"
            + "|出账|话费余额|流量(?:剩余|不足|已用|已达)|剩余流量|欠款|账单日|已支付|交易提醒|交易通知"
            + "|已为您办理|办理成功|订单号|预约号|预约码|订票成功|预订成功|行程提醒|改签|退票|停电通知|停水通知");
    private static final Pattern SURVEY = Pattern.compile(
            "满意度(?:调查|调研|问卷)|(?:请|邀请|邀您|诚邀).{0,32}(?:填写问卷|参与调研|为.{0,10}打分)"
            + "|(?:评价|评分|打分|评个分|服务评价).{0,36}(?:非常满意|不满意|回复[0-9]|[0-9]分)"
            + "|(?:[0-9]分|[0-9]到[0-9]|满意度).{0,32}(?:评价|打分|评分)");
    private static final Pattern CREDIT = Pattern.compile(
            "提额|额度.{0,6}(?:提升|提高|上调|升级|增加)|(?:提升|提高|领取|激活|领取专属).{0,6}额度"
            + "|贷款优惠|借款利率|免息借款|借钱免息|借款优惠");
    private static final Pattern PROMO = Pattern.compile(
            "优惠|折扣|限时|特惠|促销|满减|赠品|送好礼|立减|直降|低至|返现|换新|新品发布"
            + "|领券|领红包|抢购|秒杀|大促|买一送一|抵(?:扣)?现金|抵现|[0-9]折|免费领"
            + "|(?:积分|燃值|权益|礼券).{0,16}(?:过期|到期|兑换|抵扣|清零)");
    private static final Pattern INVITATION = Pattern.compile(
            "拒收(?:请)?回|退订(?:请)?回|回(?:复)?[a-z0-9]{1,5}(?:退订|拒收)|点击|戳|速领|立即领"
            + "|立即抢|快来|去领取|查看详情|活动详情|https?://|[a-z0-9-]{1,63}\\.(?:cn|com|net|cc|vip|top)/");

    static String normalize(CharSequence body) {
        String text = Normalizer.normalize(body, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
        return SPACES.matcher(text).replaceAll("");
    }

    public static Result classify(CharSequence body) {
        return classify(body, FilterRules.EMPTY);
    }

    static Result classify(CharSequence body, FilterRules rules) {
        if (body == null || body.length() == 0 || body.length() > 16384) return Result.KEEP;
        String text = normalize(body);
        if (CODE.matcher(text).find()) return Result.CODE;
        if (PICKUP.matcher(text).find()) return Result.PICKUP;
        if (NOTICE.matcher(text).find()) return Result.NOTICE;
        if (SURVEY.matcher(text).find()) return Result.SURVEY;
        if (INVITATION.matcher(text).find()) {
            if (CREDIT.matcher(text).find()) return Result.CREDIT_OFFER;
            if (PROMO.matcher(text).find()) return Result.PROMOTION;
            if (rules.hasKeyword(text)) return Result.KEYWORD;
        }
        return Result.KEEP;
    }
}
