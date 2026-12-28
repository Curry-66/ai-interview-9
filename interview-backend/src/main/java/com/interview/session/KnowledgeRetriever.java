package com.interview.session;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.interview.entity.KnowledgeItem;
import com.interview.mapper.KnowledgeItemMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * P4 知识检索：岗位硬隔离 → 分类硬过滤 → IDF 加权词项重合 → top-K。
 *
 * <p>词项 = 中文二元组 + 英文技术词 + 领域同义短语归一化 + 条目可维护别名。
 * IDF = ln((N+1)/(df+1)) + 1：在越少条目中出现的词权重越高，避免「接口/如何/问题」等高频词刷分。
 * 本类只读知识表，不调用 LLM；返回顺序稳定（分数降序、id 升序），便于证据复核。</p>
 */
@Component
@RequiredArgsConstructor
public class KnowledgeRetriever {

    private static final Pattern ASCII_TERM = Pattern.compile("[a-z][a-z0-9+#.-]{1,24}");
    public static final List<String> CATEGORIES = List.of("TECH", "PROJECT", "SCENARIO", "BEHAVIOR");

    /** 中文同义表达 → 稳定语义 token；命中任一说法就给查询/文档追加同一个 syn:* 词项 */
    private static final Map<String, List<String>> SYNONYMS = new LinkedHashMap<>();
    static {
        SYNONYMS.put("slow_query", List.of("慢查询", "慢sql", "执行计划", "explain", "查询卡顿", "响应变慢", "接口变慢"));
        SYNONYMS.put("isolation", List.of("幻读", "不可重复读", "读不一致", "mvcc", "多版本并发控制", "事务隔离"));
        SYNONYMS.put("txn_boundary", List.of("事务失效", "事务不生效", "transactional", "事务不提交", "回滚失效"));
        SYNONYMS.put("gc", List.of("垃圾回收", "full gc", "gc 抖动", "gc抖动", "内存回收", "停顿时间"));
        SYNONYMS.put("idempotency", List.of("幂等", "重复提交", "防重", "重复领取", "重复消费", "重复请求"));
        SYNONYMS.put("reliability", List.of("消息丢失", "消息不丢", "可靠投递", "至少一次", "死信队列"));
        SYNONYMS.put("cache_breakdown", List.of("缓存击穿", "热点key", "热 key", "热点 key", "回源"));
        SYNONYMS.put("postmortem", List.of("事故复盘", "故障复盘", "根因分析", "复盘"));
        SYNONYMS.put("disagreement", List.of("技术分歧", "方案分歧", "意见不一致", "意见冲突"));
        SYNONYMS.put("index", List.of("索引结构", "b+树", "b+ 树", "联合索引", "最左前缀", "最左匹配"));
    }

    private final KnowledgeItemMapper knowledgeItemMapper;

    public record Hit(KnowledgeItem item, double score, List<String> matchedTerms) {}

    /** 检索入口：category 非空时只在同分类条目内排序，绝不回退到其他分类或岗位 */
    public List<Hit> search(Long positionId, String query, String category, int limit) {
        if (positionId == null || query == null || query.isBlank() || limit <= 0) return List.of();
        List<KnowledgeItem> all = active(positionId);
        if (all.isEmpty()) return List.of();
        String cat = normalizeCategory(category);
        Set<String> qTerms = terms(query);
        if (qTerms.isEmpty()) return List.of();
        Map<String, Double> idf = idf(all);
        return all.stream()
                .filter(k -> cat == null || cat.equals(k.getCategory()))
                .map(k -> {
                    List<String> matched = new ArrayList<>();
                    double score = score(qTerms, k, idf, matched);
                    return new Hit(k, score, matched);
                })
                .filter(h -> h.score() > 0)
                .sorted(Comparator.comparingDouble((Hit h) -> -h.score())
                        .thenComparing(h -> h.item().getId()))
                .limit(limit)
                .toList();
    }

    public List<KnowledgeItem> active(Long positionId) {
        return knowledgeItemMapper.selectList(new LambdaQueryWrapper<KnowledgeItem>()
                .eq(KnowledgeItem::getPositionId, positionId)
                .eq(KnowledgeItem::getDeleted, 0L)
                .orderByAsc(KnowledgeItem::getId));
    }

    /** 文档频率与 IDF 只来自当前岗位语料，天然不混入其他岗位词表 */
    public Map<String, Double> idf(List<KnowledgeItem> corpus) {
        Map<String, Integer> df = new HashMap<>();
        for (KnowledgeItem k : corpus) {
            for (String t : terms(docText(k))) df.merge(t, 1, Integer::sum);
        }
        double n = Math.max(1, corpus.size());
        Map<String, Double> out = new HashMap<>();
        df.forEach((t, c) -> out.put(t, Math.log((n + 1.0) / (c + 1.0)) + 1.0));
        return out;
    }

    /**
     * 计算单个条目的相关度：查询与文档共享每个词项累加其 IDF，再累加同义规范 token。
     * aliases 是管理员可维护的额外召回词，不进入报告正文。
     */
    public double score(Set<String> queryTerms, KnowledgeItem item, Map<String, Double> idf, List<String> matchedOut) {
        Set<String> doc = terms(docText(item));
        double score = 0;
        for (String t : queryTerms) {
            if (doc.contains(t)) {
                score += idf.getOrDefault(t, 1.0);
                if (matchedOut != null) matchedOut.add(t);
            }
        }
        return score;
    }

    public static Set<String> terms(String s) {
        if (s == null || s.isBlank()) return Set.of();
        String lower = s.toLowerCase(Locale.ROOT);
        LinkedHashSet<String> out = new LinkedHashSet<>(bigrams(lower));
        Matcher m = ASCII_TERM.matcher(lower);
        while (m.find()) out.add(m.group());
        for (Map.Entry<String, List<String>> e : SYNONYMS.entrySet()) {
            if (e.getValue().stream().anyMatch(lower::contains)) out.add("syn:" + e.getKey());
        }
        return out;
    }

    private static Set<String> bigrams(String s) {
        String t = s.replaceAll("[\\s\\p{Punct}，。！？；：、（）：]", "");
        Set<String> out = new LinkedHashSet<>();
        for (int i = 0; i + 1 < t.length(); i++) out.add(t.substring(i, i + 2));
        return out;
    }

    private static String docText(KnowledgeItem k) {
        return nullToEmpty(k.getTopic()) + " " + nullToEmpty(k.getContent()) + " " + nullToEmpty(k.getAliases());
    }

    private static String nullToEmpty(String s) {
        return s == null ? "" : s;
    }

    public static String normalizeCategory(String category) {
        if (category == null || category.isBlank()) return null;
        String c = category.trim().toUpperCase(Locale.ROOT);
        return CATEGORIES.contains(c) ? c : null;
    }
}
