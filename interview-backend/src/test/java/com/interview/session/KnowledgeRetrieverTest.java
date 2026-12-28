package com.interview.session;

import com.interview.entity.KnowledgeItem;
import com.interview.mapper.KnowledgeItemMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/** P4 检索器纯函数证据：IDF 稀疏词加权、同义短语规范 token、分类硬过滤、top-K 上限。 */
@ExtendWith(MockitoExtension.class)
class KnowledgeRetrieverTest {

    @Mock KnowledgeItemMapper mapper;
    private KnowledgeRetriever retriever;

    @BeforeEach
    void setUp() {
        retriever = new KnowledgeRetriever(mapper);
    }

    @Test
    @DisplayName("IDF：只在 1 条文档出现的“索引”权重高于 3 条文档都出现的“缓存”")
    void rareTermOutranksCommonTermByWeight() {
        List<KnowledgeItem> corpus = List.of(
                doc(1, "缓存", "缓存", "TECH", null),
                doc(2, "缓存", "缓存", "TECH", null),
                doc(3, "索引与缓存", "索引 缓存", "TECH", null));
        when(mapper.selectList(any())).thenReturn(corpus);
        Map<String, Double> idf = retriever.idf(corpus);
        assertTrue(idf.get("索引") > idf.get("缓存"), "df 越小 IDF 越大");
        assertEquals(1.0, idf.get("缓存"), 1e-9, "3/3 文档出现的高频词权重降为 1");
        assertEquals(Math.log(2.0) + 1.0, idf.get("索引"), 1e-9);

        List<KnowledgeRetriever.Hit> hits = retriever.search(1L, "索引 缓存", "TECH", 3);
        assertEquals("索引与缓存", hits.get(0).item().getTopic(), "同时命中稀疏词+高频词的条目应排第一");
        List<String> matched = new ArrayList<>();
        retriever.score(KnowledgeRetriever.terms("索引 缓存"), corpus.get(0), idf, matched);
        assertTrue(matched.contains("缓存") && !matched.contains("索引"));
    }

    @Test
    @DisplayName("同义召回：查询“查询卡顿”与条目别名“慢SQL”通过同一 syn:* token 命中")
    void synonymPhrasesShareCanonicalToken() {
        KnowledgeItem item = doc(10, "数据库无响应", "数据库连接正常但查询迟迟不返回", "TECH", "慢SQL");
        when(mapper.selectList(any())).thenReturn(List.of(item));
        List<KnowledgeRetriever.Hit> hits = retriever.search(7L, "查询卡顿怎么办", "TECH", 5);
        assertEquals(1, hits.size());
        assertTrue(KnowledgeRetriever.terms("查询卡顿").contains("syn:slow_query"));
        assertTrue(KnowledgeRetriever.terms("慢SQL").contains("syn:slow_query"), "别名与查询必须归一到同一语义 token");
        assertTrue(hits.get(0).matchedTerms().contains("syn:slow_query"));
        assertEquals("数据库无响应", hits.get(0).item().getTopic());
    }

    @Test
    @DisplayName("分类硬过滤：相同正文的 TECH/SCENARIO 条目只在所请求分类内排序，不回退跨类")
    void categoryNeverFallsBackToOtherCategories() {
        List<KnowledgeItem> corpus = List.of(
                doc(1, "技术慢查询", "接口突然变慢 慢查询排查 索引失效", "TECH", null),
                doc(2, "场景排查", "接口突然变慢 慢查询排查 索引失效", "SCENARIO", null),
                doc(3, "行为复盘", "接口突然变慢 慢查询排查 索引失效", "BEHAVIOR", null));
        when(mapper.selectList(any())).thenReturn(corpus);
        List<KnowledgeRetriever.Hit> tech = retriever.search(1L, "接口突然变慢 慢查询排查", "TECH", 10);
        assertEquals(List.of("TECH"), tech.stream().map(h -> h.item().getCategory()).distinct().toList());
        assertEquals(1, tech.size());
        List<KnowledgeRetriever.Hit> scenario = retriever.search(1L, "接口突然变慢 慢查询排查", "SCENARIO", 10);
        assertEquals(List.of("SCENARIO"), scenario.stream().map(h -> h.item().getCategory()).distinct().toList());
        assertTrue(retriever.search(1L, "接口突然变慢", "PROJECT", 10).isEmpty(), "分类无命中必须返回空，不能拿别类凑数");
        assertTrue(retriever.search(1L, "接口突然变慢", null, 10).size() == 3, "不指定分类才允许跨分类排序");
    }

    @Test
    @DisplayName("top-K 与稳定排序：limit=1 只返回最高分，平分时按 id 升序")
    void topKLimitAndStableTieBreak() {
        List<KnowledgeItem> corpus = List.of(
                doc(9, "相同的缓存原理", "缓存 原理 一致", "TECH", null),
                doc(4, "相同的缓存原理", "缓存 原理 一致", "TECH", null),
                doc(5, "另一条", "完全无关", "TECH", null));
        when(mapper.selectList(any())).thenReturn(corpus);
        List<KnowledgeRetriever.Hit> top1 = retriever.search(1L, "缓存原理", "TECH", 1);
        assertEquals(1, top1.size());
        assertEquals(4L, top1.get(0).item().getId());
        assertEquals(2, retriever.search(1L, "缓存原理", "TECH", 2).size());
        assertTrue(retriever.search(1L, "  ", "TECH", 2).isEmpty());
        assertTrue(retriever.search(null, "缓存", "TECH", 2).isEmpty());
    }

    @Test
    @DisplayName("批量召回基准：6 条只靠同义表达匹配的查询，旧纯二元组 Recall@3=0、MRR=0；新检索 Recall@3=6/6、MRR=1")
    void synonymExpansionImprovesRecallAndMrrOnControlledBenchmark() {
        List<KnowledgeItem> corpus = List.of(
                doc(101, "慢查询定位", "数据库执行计划与索引结构分析", "TECH", "慢SQL,执行计划"),
                doc(102, "Spring 事务边界", "同类自调用会绕过代理", "TECH", "事务不生效,Transactional"),
                doc(103, "JVM 内存治理", "对象晋升与停顿目标", "TECH", "Full GC,垃圾回收"),
                doc(104, "接口防重方案", "唯一索引与状态机约束", "TECH", "重复提交,幂等"),
                doc(105, "缓存异常治理", "布隆过滤器与空值缓存", "TECH", "热点key,缓存击穿"),
                doc(106, "事故复盘方法", "时间线 根因分析 改进项负责人", "TECH", "故障复盘,postmortem"),
                doc(107, "操作系统进程调度", "时间片轮转 上下文切换", "TECH", null),
                doc(108, "前端构建缓存", "打包体积与首屏速度", "TECH", null),
                doc(109, "项目排期管理", "里程碑 风险同步", "TECH", null),
                doc(110, "沟通与协作", "先对齐目标再讨论方案", "TECH", null));
        when(mapper.selectList(any())).thenReturn(corpus);
        String[][] benchmark = {
                {"响应变慢", "KB-101"},
                {"回滚失效怎么办", "KB-102"},
                {"GC 抖动", "KB-103"},
                {"重复领取怎么防", "KB-104"},
                {"热点 key 回源", "KB-105"},
                {"postmortem 怎么写", "KB-106"},
        };
        int oldRecall = 0, newRecall = 0;
        double oldRr = 0, newRr = 0;
        for (String[] row : benchmark) {
            String query = row[0];
            String expected = row[1];
            List<KnowledgeRetriever.Hit> neo = retriever.search(1L, query, "TECH", 3);
            int ne = indexOf(neo.stream().map(h -> h.item().getKbCode()).toList(), expected);
            if (ne >= 0) {
                newRecall++;
                newRr += 1.0 / (ne + 1);
            }
            // 旧实现的等价基线：仅字符二元组命中 topic+content 的条数，不读 aliases、不做同义归一和 IDF。
            Set<String> qBigrams = legacyBigrams(query);
            List<KnowledgeItem> oldRanked = corpus.stream()
                    .map(k -> new Object[]{k, legacyOverlap(qBigrams, legacyBigrams(k.getTopic() + "" + k.getContent()))})
                    .filter(o -> (int) o[1] > 0)
                    .sorted((a, b) -> {
                        int c = Integer.compare((int) b[1], (int) a[1]);
                        return c != 0 ? c : Long.compare(((KnowledgeItem) a[0]).getId(), ((KnowledgeItem) b[0]).getId());
                    })
                    .map(o -> (KnowledgeItem) o[0]).toList();
            int oe = indexOf(oldRanked.stream().limit(3).map(KnowledgeItem::getKbCode).toList(), expected);
            if (oe >= 0) {
                oldRecall++;
                oldRr += 1.0 / (oe + 1);
            }
        }
        assertEquals(0, oldRecall, "受控集里的查询刻意不含旧算法的字面二元组");
        assertEquals(6, newRecall, "同义归一后 6/6 全部进入 top3");
        assertEquals(0.0, oldRr, 1e-9);
        assertEquals(6.0, newRr, 1e-9, "每条期望条目都排第 1，MRR=1.0");
    }

    private static Set<String> legacyBigrams(String s) {
        if (s == null) return Set.of();
        String t = s.replaceAll("[\\s\\p{Punct}，。！？；：、（）：]", "");
        Set<String> out = new LinkedHashSet<>();
        for (int i = 0; i + 1 < t.length(); i++) out.add(t.substring(i, i + 2));
        return out;
    }

    private static int legacyOverlap(Set<String> a, Set<String> b) {
        int n = 0;
        for (String x : a) if (b.contains(x)) n++;
        return n;
    }

    private static int indexOf(List<String> list, String target) {
        for (int i = 0; i < list.size(); i++) if (target.equals(list.get(i))) return i;
        return -1;
    }

    private static KnowledgeItem doc(long id, String topic, String content, String category, String aliases) {
        KnowledgeItem k = new KnowledgeItem();
        k.setId(id);
        k.setKbCode("KB-" + id);
        k.setPositionId(1L);
        k.setTopic(topic);
        k.setContent(content);
        k.setCategory(category);
        k.setAliases(aliases);
        k.setDeleted(0L);
        return k;
    }
}
