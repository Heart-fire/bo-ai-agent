package io.github.heartfire.policytong.app;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 纯寒暄短路径：整条消息仅由问候、致谢、道别、应答词（含标点、表情、空白）组成时，
 * 直接返回固定回复，不执行安全检查、检索或模型调用。
 * 只要消息里带有任何其他内容（例如“你好，社保补贴需要什么材料”），就返回 null 走正常问答流程。
 */
public final class SmallTalkShortPath {
    private enum Kind { GREETING, THANKS, BYE, ACK }

    private record Token(String word, Kind kind) { }

    private static final List<Token> TOKENS = buildTokens();
    private static final int MAX_LENGTH = 30;

    private static final String GREETING_REPLY = "你好！我是北京政策助手，可以帮你核对就业补贴、社保、企业开办等北京政策，以及办理所需的材料和渠道。\n\n"
            + "请直接告诉我你想了解的具体事项，比如“灵活就业社保补贴需要什么材料”或“企业开办怎么办理”。\n\n"
            + "如果你要咨询区级政策，也请说明所在或拟申请的区。";
    private static final String THANKS_REPLY = "不客气！如果还有其他政策问题，随时问我。";
    private static final String BYE_REPLY = "再见，祝你办事顺利！有政策问题随时回来问我。";
    private static final String ACK_REPLY = "好的，如果还有其他政策问题，随时问我。";

    private SmallTalkShortPath() { }

    /** 命中纯寒暄时返回固定回复，否则返回 null。 */
    public static String reply(String message) {
        if (message == null) return null;
        String text = normalize(message);
        if (text.isEmpty() || text.length() > MAX_LENGTH) return null;
        Set<Kind> kinds = EnumSet.noneOf(Kind.class);
        int index = 0;
        while (index < text.length()) {
            Token matched = null;
            for (Token token : TOKENS) {
                if (text.startsWith(token.word(), index)) {
                    matched = token;
                    break;
                }
            }
            if (matched == null) return null;
            kinds.add(matched.kind());
            index += matched.word().length();
        }
        if (kinds.isEmpty()) return null;
        if (kinds.contains(Kind.GREETING)) return GREETING_REPLY;
        if (kinds.contains(Kind.BYE)) return BYE_REPLY;
        if (kinds.contains(Kind.THANKS)) return THANKS_REPLY;
        return ACK_REPLY;
    }

    /** 去掉空白、标点、表情后转小写，只保留文字和数字。 */
    private static String normalize(String message) {
        String lower = message.trim().toLowerCase(Locale.ROOT);
        StringBuilder result = new StringBuilder(lower.length());
        for (int i = 0; i < lower.length(); ) {
            int codePoint = lower.codePointAt(i);
            i += Character.charCount(codePoint);
            if (Character.isLetterOrDigit(codePoint)) result.appendCodePoint(codePoint);
        }
        return result.toString();
    }

    private static List<Token> buildTokens() {
        List<Token> tokens = new ArrayList<>();
        // 问候
        add(tokens, Kind.GREETING, "你好", "您好", "你们好", "大家好", "你好呀", "您好呀", "你好啊", "您好啊", "你好吗", "您好吗",
                "嗨", "哈喽", "哈啰", "在吗", "在么", "在不在", "有人吗", "早上好", "上午好", "中午好", "下午好", "晚上好",
                "早安", "晚安", "早", "hello", "hi", "hey", "hithere", "goodmorning", "goodafternoon", "goodevening", "goodnight");
        // 致谢
        add(tokens, Kind.THANKS, "谢谢", "谢谢你", "谢谢您", "感谢", "感谢你", "感谢您", "多谢", "辛苦了", "辛苦", "谢啦",
                "thanks", "thankyou", "thankyouverymuch", "thx", "3q");
        // 道别
        add(tokens, Kind.BYE, "再见", "再见了", "拜拜", "拜拜啦", "回头见", "下次见", "bye", "byebye", "goodbye");
        // 应答与语气词
        add(tokens, Kind.ACK, "好的", "好吧", "好滴", "好嘞", "好", "嗯嗯", "嗯", "哦哦", "哦", "知道了", "明白了", "收到",
                "ok", "okay", "okey", "呀", "啊", "呢", "吧", "啦", "哈", "嘛", "哇");
        tokens.sort(Comparator.comparingInt((Token token) -> token.word().length()).reversed()
                .thenComparing(Token::word));
        return List.copyOf(tokens);
    }

    private static void add(List<Token> tokens, Kind kind, String... words) {
        for (String word : words) tokens.add(new Token(word, kind));
    }
}
