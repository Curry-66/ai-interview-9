package com.interview.common;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 证据包用的纯文本工具。
 *
 * 注意边界：这里只做「原话关键词是否出现在追问文本里」的文本命中，给人工复核用；
 * 不宣称它是 LLM 内部真实引用证据，不写库，不参与评分。
 */
public final class EvidenceText {

    private static final Pattern TOKEN = Pattern.compile("[\\u4e00-\\u9fa5A-Za-z0-9]{2,}");
    private static final Pattern PUNCT = Pattern.compile("[\\s\\p{Punct}\\u3000-\\u303F\\uFF01-\\uFF65]+");
    private static final Set<String> STOPWORDS = Set.of(
            "我们", "你们", "他们", "这个", "那个", "这些", "那些", "一个", "一种",
            "可以", "需要", "应该", "可能", "已经", "还是", "就是", "因为", "所以",
            "但是", "然后", "以及", "并且", "如果", "虽然", "其实", "这样", "那样",
            "自己", "进行", "通过", "对于", "关于", "其中", "同时", "比如", "例如"
    );

    private EvidenceText() {
    }

    /** 返回出现在 followUp 中的 answer 关键词，按长度降序，最多 8 个。 */
    public static List<String> quoteMatches(String answer, String followUp) {
        if (answer == null || followUp == null) return List.of();
        String follow = followUp.toLowerCase(Locale.ROOT);
        List<String> hits = new ArrayList<>();
        for (String token : tokens(answer)) {
            if (follow.contains(token)) hits.add(token);
        }
        hits.sort(Comparator.comparingInt((String s) -> s.length()).reversed().thenComparing(Comparator.naturalOrder()));
        return new ArrayList<>(hits.stream().distinct().limit(8).toList());
    }

    public static boolean hasQuote(String answer, String followUp) {
        return !quoteMatches(answer, followUp).isEmpty();
    }

    /** 题干归一化：去空白与标点，仅用于题目 ID 缺失时的只读分组，不回写数据库。 */
    public static String normalizeStem(String stem) {
        if (stem == null || stem.isBlank()) return "";
        return PUNCT.matcher(stem.trim().toLowerCase(Locale.ROOT)).replaceAll("");
    }

    private static List<String> tokens(String text) {
        List<String> raw = new ArrayList<>();
        Matcher m = TOKEN.matcher(text.toLowerCase(Locale.ROOT));
        while (m.find() && raw.size() < 60) {
            String seg = m.group();
            if (seg.matches("[a-z0-9]{2,}")) {
                raw.add(seg);
                continue;
            }
            if (seg.length() <= 8 && !STOPWORDS.contains(seg)) raw.add(seg);
            for (int i = 0; i + 2 <= seg.length(); i++) {
                String bi = seg.substring(i, i + 2);
                if (!STOPWORDS.contains(bi)) raw.add(bi);
            }
        }
        return new ArrayList<>(new LinkedHashSet<>(raw));
    }
}
