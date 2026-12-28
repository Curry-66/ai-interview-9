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
import java.util.List;
import java.util.Map;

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
