package com.interview.jd;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.interview.audit.AuditService;
import com.interview.common.BizException;
import com.interview.entity.*;
import com.interview.mapper.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * JD 匹配定制组卷（第五条业务流程，V12）：
 * 管理员录入岗位 JD → 提取关键词与权重 → 加权命中题干（JD_MATCH 模式按命中分排序抽题）。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class JdService {

    /** 技术词典：(关键词, 基础权重)，兼顾中英文与岗位常见能力词 */
    private static final Map<String, Double> DICT = dict();

    private static Map<String, Double> dict() {
        Map<String, Double> m = new LinkedHashMap<>();
        m.put("分布式", 1.8); m.put("高并发", 1.8); m.put("微服务", 1.7); m.put("架构", 1.5);
        m.put("性能优化", 1.7); m.put("索引", 1.6); m.put("事务", 1.5); m.put("缓存", 1.5);
        m.put("线程", 1.5); m.put("并发", 1.5); m.put("消息队列", 1.6); m.put("限流", 1.5);
        m.put("熔断", 1.4); m.put("降级", 1.4); m.put("网关", 1.3); m.put("容灾", 1.4);
        m.put("监控", 1.2); m.put("日志", 1.1); m.put("安全", 1.2); m.put("权限", 1.2);
        m.put("数据库", 1.4); m.put("sql", 1.4); m.put("mysql", 1.7); m.put("redis", 1.7);
        m.put("kafka", 1.6); m.put("docker", 1.5); m.put("kubernetes", 1.5); m.put("k8s", 1.4);
        m.put("spring", 1.7); m.put("java", 1.8); m.put("jvm", 1.7); m.put("vue", 1.6);
        m.put("react", 1.5); m.put("typescript", 1.4); m.put("前端", 1.5); m.put("后端", 1.4);
        m.put("算法", 1.4); m.put("数据结构", 1.4); m.put("网络", 1.2); m.put("tcp", 1.4);
        m.put("http", 1.3); m.put("linux", 1.3); m.put("操作系统", 1.3); m.put("测试", 1.2);
        m.put("项目", 1.0); m.put("复盘", 1.0); m.put("沟通", 1.0); m.put("团队协作", 1.1);
        m.put("需求", 1.0); m.put("产品", 1.0); m.put("数据分析", 1.3); m.put("大模型", 1.6);
        m.put("rag", 1.6); m.put("prompt", 1.5); m.put("agent", 1.5); m.put("人工智能", 1.5);
        m.put("机器学习", 1.5); m.put("深度学习", 1.5); m.put("部署", 1.1); m.put("ci/cd", 1.2);
        m.put("git", 1.1); m.put("响应式", 1.3); m.put("负载均衡", 1.5); m.put("设计模式", 1.4);
        return m;
    }
    private static final Pattern TOKEN = Pattern.compile("[a-zA-Z][a-zA-Z0-9+#./-]{1,24}|[\\u4e00-\\u9fa5]{2,8}");

    private final PositionJdMapper jdMapper;
    private final PositionKeywordMapper keywordMapper;
    private final PositionMapper positionMapper;
    private final QuestionMapper questionMapper;
    private final ObjectMapper objectMapper;

    @Autowired(required = false)
    private AuditService auditService;

    @Transactional
    @CacheEvict(cacheNames = "positions", allEntries = true)
    public JdDto.JdView upsert(Long adminId, Long positionId, String jdText) {
        Position pos = positionMapper.selectById(positionId);
        if (pos == null) throw BizException.notFound("岗位不存在");
        String text = jdText.trim();
        Map<String, BigDecimal> extracted = extractKeywords(text);
        if (extracted.isEmpty()) {
            throw BizException.badRequest("JD 文本中未识别到有效关键词，请补充技术栈或能力要求");
        }
        LocalDateTime now = LocalDateTime.now();
        PositionJd jd = jdMapper.selectOne(new LambdaQueryWrapper<PositionJd>()
                .eq(PositionJd::getPositionId, positionId).last("LIMIT 1"));
        String snapshot = toJson(extracted);
        if (jd == null) {
            jd = new PositionJd();
            jd.setPositionId(positionId);
            jd.setJdText(text);
            jd.setKeywordsJson(snapshot);
            jd.setCreatedAt(now);
            jd.setUpdatedAt(now);
            jdMapper.insert(jd);
        } else {
            jd.setJdText(text);
            jd.setKeywordsJson(snapshot);
            jd.setUpdatedAt(now);
            jdMapper.updateById(jd);
        }
        keywordMapper.delete(new LambdaQueryWrapper<PositionKeyword>()
                .eq(PositionKeyword::getPositionId, positionId));
        extracted.forEach((word, weight) -> {
            PositionKeyword row = new PositionKeyword();
            row.setPositionId(positionId);
            row.setKeyword(word);
            row.setWeight(weight);
            keywordMapper.insert(row);
        });
        if (auditService != null) {
            auditService.log(adminId, "ADMIN_UPSERT_JD", "POSITION", positionId, "keywords=" + extracted.size());
        }
        return view(positionId, pos.getName(), jd, keywordsOf(positionId), true);
    }

    public JdDto.JdView adminView(Long positionId) {
        Position pos = positionMapper.selectById(positionId);
        if (pos == null) throw BizException.notFound("岗位不存在");
        PositionJd jd = jdMapper.selectOne(new LambdaQueryWrapper<PositionJd>()
                .eq(PositionJd::getPositionId, positionId).last("LIMIT 1"));
        return view(positionId, pos.getName(), jd, keywordsOf(positionId), true);
    }

    /** 练习者可见：只返回摘要与关键词，不暴露 JD 全文 */
    public JdDto.JdView publicView(Long positionId) {
        Position pos = positionMapper.selectById(positionId);
        if (pos == null) throw BizException.notFound("岗位不存在");
        PositionJd jd = jdMapper.selectOne(new LambdaQueryWrapper<PositionJd>()
                .eq(PositionJd::getPositionId, positionId).last("LIMIT 1"));
        return view(positionId, pos.getName(), jd, keywordsOf(positionId), false);
    }

    /** 管理端预览：按 JD 关键词命中题干加权，返回前 limit 道题 */
    public JdDto.MatchPreviewView preview(Long positionId, Integer limit) {
        Position pos = positionMapper.selectById(positionId);
        if (pos == null) throw BizException.notFound("岗位不存在");
        List<PositionKeyword> keywords = keywordsOf(positionId);
        if (keywords.isEmpty()) throw BizException.badRequest("该岗位尚未录入 JD");
        int n = limit == null ? 5 : Math.max(1, Math.min(20, limit));
        List<Question> all = questionMapper.selectList(new LambdaQueryWrapper<Question>()
                .eq(Question::getPositionId, positionId)
                .eq(Question::getDeleted, 0L));
        List<JdDto.MatchQuestionView> ranked = all.stream().map(q -> {
            String stem = q.getStem() == null ? "" : q.getStem().toLowerCase(Locale.ROOT);
            double score = 0;
            List<String> hits = new ArrayList<>();
            for (PositionKeyword kw : keywords) {
                String word = kw.getKeyword() == null ? "" : kw.getKeyword().toLowerCase(Locale.ROOT);
                if (!word.isBlank() && stem.contains(word)) {
                    score += kw.getWeight() == null ? 1.0 : kw.getWeight().doubleValue();
                    hits.add(kw.getKeyword());
                }
            }
            JdDto.MatchQuestionView v = new JdDto.MatchQuestionView();
            v.setQuestionId(q.getId());
            v.setStem(q.getStem());
            v.setCategory(q.getCategory());
            v.setDifficulty(q.getDifficulty());
            v.setScore(BigDecimal.valueOf(score).setScale(2, RoundingMode.HALF_UP).doubleValue());
            v.setHits(hits);
            return v;
        }).filter(v -> v.getScore() > 0)
                .sorted(Comparator.comparingDouble((JdDto.MatchQuestionView v) -> -v.getScore())
                        .thenComparing(JdDto.MatchQuestionView::getQuestionId))
                .limit(n)
                .toList();
        JdDto.MatchPreviewView out = new JdDto.MatchPreviewView();
        out.setPositionId(positionId);
        out.setPositionName(pos.getName());
        out.setKeywords(keywords.stream().map(k -> {
            JdDto.KeywordView kv = new JdDto.KeywordView();
            kv.setKeyword(k.getKeyword());
            kv.setWeight(k.getWeight());
            return kv;
        }).toList());
        out.setQuestions(ranked);
        return out;
    }

    private List<PositionKeyword> keywordsOf(Long positionId) {
        return keywordMapper.selectList(new LambdaQueryWrapper<PositionKeyword>()
                .eq(PositionKeyword::getPositionId, positionId)
                .orderByDesc(PositionKeyword::getWeight)
                .orderByAsc(PositionKeyword::getId));
    }

    private JdDto.JdView view(Long positionId, String posName, PositionJd jd,
                              List<PositionKeyword> keywords, boolean fullText) {
        JdDto.JdView v = new JdDto.JdView();
        v.setPositionId(positionId);
        v.setPositionName(posName);
        v.setHasJd(jd != null);
        if (jd != null) {
            v.setSummary(jd.getJdText().length() <= 200 ? jd.getJdText() : jd.getJdText().substring(0, 200));
            if (fullText) v.setJdText(jd.getJdText());
            v.setUpdatedAt(jd.getUpdatedAt());
        }
        v.setKeywords(keywords.stream().map(k -> {
            JdDto.KeywordView kv = new JdDto.KeywordView();
            kv.setKeyword(k.getKeyword());
            kv.setWeight(k.getWeight());
            return kv;
        }).toList());
        return v;
    }

    /** 词典命中优先；若无词典命中则退化为高频中英文片段 */
    private Map<String, BigDecimal> extractKeywords(String text) {
        String lower = text.toLowerCase(Locale.ROOT);
        Map<String, Integer> freq = new LinkedHashMap<>();
        for (String word : DICT.keySet()) {
            int count = 0, from = 0;
            while ((from = lower.indexOf(word, from)) >= 0) {
                count++;
                from += word.length();
            }
            if (count > 0) freq.put(word, count);
        }
        Map<String, BigDecimal> out = new LinkedHashMap<>();
        if (freq.isEmpty()) {
            Map<String, Integer> fallback = new LinkedHashMap<>();
            Matcher m = TOKEN.matcher(lower);
            while (m.find()) {
                String w = m.group();
                if (w.length() >= 2) fallback.merge(w, 1, Integer::sum);
            }
            fallback.entrySet().stream()
                    .sorted((a, b) -> Integer.compare(b.getValue(), a.getValue()))
                    .limit(10)
                    .forEach(e -> out.put(e.getKey(), BigDecimal.valueOf(1.0 + Math.min(1.0, e.getValue() * 0.1))
                            .setScale(2, RoundingMode.HALF_UP)));
            return out;
        }
        freq.entrySet().stream()
                .sorted((a, b) -> {
                    double sa = DICT.get(a.getKey()) * (1 + 0.25 * Math.log(1 + a.getValue()));
                    double sb = DICT.get(b.getKey()) * (1 + 0.25 * Math.log(1 + b.getValue()));
                    return Double.compare(sb, sa);
                })
                .limit(12)
                .forEach(e -> {
                    double score = DICT.get(e.getKey()) * (1 + 0.25 * Math.log(1 + e.getValue()));
                    out.put(e.getKey(), BigDecimal.valueOf(score).setScale(2, RoundingMode.HALF_UP));
                });
        return out;
    }

    private String toJson(Object o) {
        try { return objectMapper.writeValueAsString(o); }
        catch (Exception ex) { return "{}"; }
    }
}
