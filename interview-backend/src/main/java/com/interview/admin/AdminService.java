package com.interview.admin;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.interview.audit.AuditService;
import com.interview.common.BizException;
import com.interview.entity.KnowledgeItem;
import com.interview.entity.Position;
import com.interview.entity.Question;
import com.interview.mapper.KnowledgeItemMapper;
import com.interview.mapper.PositionMapper;
import com.interview.mapper.QuestionMapper;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 管理端最小范围（基线 9.2）：岗位 + 题库 + 知识库三项 CRUD。
 * 边界纪律：软删除（deleted=自身id）；停用岗位只挡新会话；编辑/删除不影响历史快照与报告。
 */
@Service
@RequiredArgsConstructor
public class AdminService {

    private final PositionMapper positionMapper;
    private final QuestionMapper questionMapper;
    private final KnowledgeItemMapper knowledgeItemMapper;

    @Autowired(required = false)
    private AuditService auditService;

    // ---------- 岗位 ----------

    public List<Position> listPositions() {
        return positionMapper.selectList(new LambdaQueryWrapper<Position>()
                .orderByAsc(Position::getId));
    }

    public Object listPositions(Integer page, Integer size) {
        if (page == null && size == null) return listPositions();
        return paged(page, size, () -> positionMapper.selectPage(
                new Page<>(normalizedPage(page), normalizedSize(size)),
                new LambdaQueryWrapper<Position>().orderByAsc(Position::getId)));
    }

    @Transactional
    @CacheEvict(cacheNames = "positions", allEntries = true)
    public Position createPosition(String name, String description) {
        requireName(name);
        Long dup = positionMapper.selectCount(new LambdaQueryWrapper<Position>()
                .eq(Position::getName, name));
        if (dup > 0) throw BizException.conflict("POSITION_NAME_TAKEN", "岗位名已存在");
        Position p = new Position();
        p.setName(name);
        p.setDescription(description == null ? "" : description);
        p.setEnabled(true);
        p.setCreatedAt(LocalDateTime.now());
        positionMapper.insert(p);
        audit(null, "ADMIN_CREATE_POSITION", "POSITION", p.getId(), p.getName());
        return p;
    }

    @Transactional
    @CacheEvict(cacheNames = "positions", allEntries = true)
    public Position updatePosition(Long id, String name, String description, Boolean enabled) {
        Position p = positionMapper.selectById(id);
        if (p == null) throw BizException.notFound("岗位不存在");
        if (name != null) {
            requireName(name);
            Long dup = positionMapper.selectCount(new LambdaQueryWrapper<Position>()
                    .eq(Position::getName, name).ne(Position::getId, id));
            if (dup > 0) throw BizException.conflict("POSITION_NAME_TAKEN", "岗位名已存在");
            p.setName(name);
        }
        if (description != null) p.setDescription(description);
        if (enabled != null) p.setEnabled(enabled);
        positionMapper.updateById(p);
        audit(null, "ADMIN_UPDATE_POSITION", "POSITION", p.getId(), p.getName());
        return p;
    }

    // ---------- 题库 ----------

    public List<Question> listQuestions(Long positionId, String category, String difficulty) {
        return questionMapper.selectList(new LambdaQueryWrapper<Question>()
                .eq(Question::getDeleted, 0L)
                .eq(positionId != null, Question::getPositionId, positionId)
                .eq(category != null, Question::getCategory, category)
                .eq(difficulty != null, Question::getDifficulty, difficulty)
                .orderByAsc(Question::getPositionId).orderByAsc(Question::getId));
    }

    /** 可选分页：不传 page/size 仍返回 List（兼容既有客户端），传了返回分页对象 */
    public Object listQuestions(Long positionId, String category, String difficulty,
                                Integer page, Integer size) {
        if (page == null && size == null) return listQuestions(positionId, category, difficulty);
        return paged(page, size, () -> questionMapper.selectPage(
                new Page<>(normalizedPage(page), normalizedSize(size)),
                new LambdaQueryWrapper<Question>()
                        .eq(Question::getDeleted, 0L)
                        .eq(positionId != null, Question::getPositionId, positionId)
                        .eq(category != null, Question::getCategory, category)
                        .eq(difficulty != null, Question::getDifficulty, difficulty)
                        .orderByAsc(Question::getPositionId).orderByAsc(Question::getId)));
    }

    @Transactional
    @CacheEvict(cacheNames = "positions", allEntries = true)
    public Question createQuestion(Long positionId, String category, String difficulty,
                                   String stem, List<String> followUpHints) {
        validateQuestion(positionId, category, difficulty, stem);
        Question q = new Question();
        q.setPositionId(positionId);
        q.setCategory(category);
        q.setDifficulty(difficulty);
        q.setStem(stem);
        q.setFollowUpHints(toJson(followUpHints));
        q.setDeleted(0L);
        q.setCreatedAt(LocalDateTime.now());
        questionMapper.insert(q);
        audit(null, "ADMIN_CREATE_QUESTION", "QUESTION", q.getId(), q.getStem());
        return q;
    }

    @Transactional
    @CacheEvict(cacheNames = "positions", allEntries = true)
    public Question updateQuestion(Long id, Long positionId, String category, String difficulty,
                                   String stem, List<String> followUpHints) {
        Question q = questionMapper.selectOne(new LambdaQueryWrapper<Question>()
                .eq(Question::getId, id).eq(Question::getDeleted, 0L));
        if (q == null) throw BizException.notFound("题目不存在");
        if (positionId != null || category != null || difficulty != null || stem != null) {
            validateQuestion(
                    positionId != null ? positionId : q.getPositionId(),
                    category != null ? category : q.getCategory(),
                    difficulty != null ? difficulty : q.getDifficulty(),
                    stem != null ? stem : q.getStem());
        }
        if (positionId != null) q.setPositionId(positionId);
        if (category != null) q.setCategory(category);
        if (difficulty != null) q.setDifficulty(difficulty);
        if (stem != null) q.setStem(stem);
        if (followUpHints != null) q.setFollowUpHints(toJson(followUpHints));
        questionMapper.updateById(q);
        audit(null, "ADMIN_UPDATE_QUESTION", "QUESTION", q.getId(), q.getStem());
        return q;
    }

    @Transactional
    @CacheEvict(cacheNames = "positions", allEntries = true)
    public void deleteQuestion(Long id) {
        Question q = questionMapper.selectOne(new LambdaQueryWrapper<Question>()
                .eq(Question::getId, id).eq(Question::getDeleted, 0L));
        if (q == null) throw BizException.notFound("题目不存在");
        // 软删除（设计 1.5）：deleted=自身 id，释放唯一键；历史会话按快照不受影响
        questionMapper.update(null, new LambdaUpdateWrapper<Question>()
                .eq(Question::getId, id)
                .set(Question::getDeleted, id));
        audit(null, "ADMIN_DELETE_QUESTION", "QUESTION", id, null);
    }

    // ---------- 知识库 ----------

    @org.springframework.cache.annotation.Cacheable(cacheNames = "knowledgeItems",
            key = "#positionId == null ? 'all' : #positionId.toString()")
    public List<KnowledgeItem> listKnowledgeItems(Long positionId) {
        return knowledgeItemMapper.selectList(new LambdaQueryWrapper<KnowledgeItem>()
                .eq(KnowledgeItem::getDeleted, 0L)
                .eq(positionId != null, KnowledgeItem::getPositionId, positionId)
                .orderByAsc(KnowledgeItem::getKbCode));
    }

    public Object listKnowledgeItems(Long positionId, Integer page, Integer size) {
        if (page == null && size == null) return listKnowledgeItems(positionId);
        return paged(page, size, () -> knowledgeItemMapper.selectPage(
                new Page<>(normalizedPage(page), normalizedSize(size)),
                new LambdaQueryWrapper<KnowledgeItem>()
                        .eq(KnowledgeItem::getDeleted, 0L)
                        .eq(positionId != null, KnowledgeItem::getPositionId, positionId)
                        .orderByAsc(KnowledgeItem::getKbCode)));
    }

    @Transactional
    @CacheEvict(cacheNames = {"knowledgeItems", "positions"}, allEntries = true)
    public KnowledgeItem createKnowledgeItem(Long positionId, String topic, String content) {
        return createKnowledgeItem(positionId, topic, content, null, null);
    }

    @Transactional
    @CacheEvict(cacheNames = {"knowledgeItems", "positions"}, allEntries = true)
    public KnowledgeItem createKnowledgeItem(Long positionId, String topic, String content,
                                             String category, String aliases) {
        validateKnowledge(positionId, topic, content);
        String cat = normalizeKnowledgeCategory(category, true);
        String alias = normalizeKnowledgeAliases(aliases);
        KnowledgeItem k = new KnowledgeItem();
        k.setKbCode(nextKbCode());
        k.setPositionId(positionId);
        k.setCategory(cat);
        k.setTopic(topic);
        k.setContent(content);
        k.setAliases(alias);
        k.setDeleted(0L);
        k.setCreatedAt(LocalDateTime.now());
        knowledgeItemMapper.insert(k);
        audit(null, "ADMIN_CREATE_KB", "KNOWLEDGE_ITEM", k.getId(), k.getKbCode());
        return k;
    }

    @Transactional
    @CacheEvict(cacheNames = {"knowledgeItems", "positions"}, allEntries = true)
    public KnowledgeItem updateKnowledgeItem(Long id, Long positionId, String topic, String content) {
        return updateKnowledgeItem(id, positionId, topic, content, null, null);
    }

    @Transactional
    @CacheEvict(cacheNames = {"knowledgeItems", "positions"}, allEntries = true)
    public KnowledgeItem updateKnowledgeItem(Long id, Long positionId, String topic, String content,
                                             String category, String aliases) {
        KnowledgeItem k = knowledgeItemMapper.selectOne(new LambdaQueryWrapper<KnowledgeItem>()
                .eq(KnowledgeItem::getId, id).eq(KnowledgeItem::getDeleted, 0L));
        if (k == null) throw BizException.notFound("知识条目不存在");
        if (positionId != null) k.setPositionId(positionId);
        if (topic != null) {
            if (topic.isBlank() || topic.length() > 100) throw BizException.badRequest("topic 长度须在 1–100 字符");
            k.setTopic(topic);
        }
        if (content != null) {
            if (content.isBlank() || content.length() > 5000) throw BizException.badRequest("content 长度须在 1–5000 字符");
            k.setContent(content);
        }
        if (category != null) k.setCategory(normalizeKnowledgeCategory(category, false));
        if (aliases != null) k.setAliases(normalizeKnowledgeAliases(aliases));
        knowledgeItemMapper.updateById(k);
        audit(null, "ADMIN_UPDATE_KB", "KNOWLEDGE_ITEM", k.getId(), k.getKbCode());
        // 历史报告引用的是 payload 快照（设计 1.7），此处修改不影响已出报告
        return k;
    }

    @Transactional
    @CacheEvict(cacheNames = {"knowledgeItems", "positions"}, allEntries = true)
    public void deleteKnowledgeItem(Long id) {
        KnowledgeItem k = knowledgeItemMapper.selectOne(new LambdaQueryWrapper<KnowledgeItem>()
                .eq(KnowledgeItem::getId, id).eq(KnowledgeItem::getDeleted, 0L));
        if (k == null) throw BizException.notFound("知识条目不存在");
        knowledgeItemMapper.update(null, new LambdaUpdateWrapper<KnowledgeItem>()
                .eq(KnowledgeItem::getId, id)
                .set(KnowledgeItem::getDeleted, id));
        audit(null, "ADMIN_DELETE_KB", "KNOWLEDGE_ITEM", id, null);
    }

    // ---------- 私有 ----------

    private <T> Map<String, Object> paged(Integer page, Integer size, java.util.function.Supplier<Page<T>> supplier) {
        Page<T> result = supplier.get();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("records", result.getRecords());
        out.put("total", result.getTotal());
        out.put("page", normalizedPage(page));
        out.put("size", normalizedSize(size));
        return out;
    }

    private static int normalizedPage(Integer page) {
        int p = page == null ? 1 : page;
        if (p < 1) throw BizException.badRequest("page 从 1 起");
        return p;
    }

    private static int normalizedSize(Integer size) {
        int s = size == null ? 20 : size;
        if (s < 1 || s > 100) throw BizException.badRequest("size 范围 1–100");
        return s;
    }

    private void audit(Long userId, String action, String targetType, Long targetId, String detail) {
        if (auditService != null) auditService.log(userId, action, targetType, targetId, detail);
    }

    private void requireName(String name) {
        if (name == null || name.isBlank() || name.length() > 50) {
            throw BizException.badRequest("岗位名长度须在 1–50 字符");
        }
    }

    private void validateQuestion(Long positionId, String category, String difficulty, String stem) {
        if (positionMapper.selectById(positionId) == null) throw BizException.badRequest("岗位不存在");
        if (!List.of("TECH", "PROJECT", "SCENARIO", "BEHAVIOR").contains(category)) {
            throw BizException.badRequest("category 必须是 TECH/PROJECT/SCENARIO/BEHAVIOR");
        }
        if (!List.of("EASY", "MEDIUM", "HARD").contains(difficulty)) {
            throw BizException.badRequest("difficulty 必须是 EASY/MEDIUM/HARD");
        }
        if (stem == null || stem.isBlank() || stem.length() > 500) {
            throw BizException.badRequest("stem 长度须在 1–500 字符");
        }
    }

    private void validateKnowledge(Long positionId, String topic, String content) {
        if (positionMapper.selectById(positionId) == null) throw BizException.badRequest("岗位不存在");
        if (topic == null || topic.isBlank() || topic.length() > 100) throw BizException.badRequest("topic 长度须在 1–100 字符");
        if (content == null || content.isBlank() || content.length() > 5000) throw BizException.badRequest("content 长度须在 1–5000 字符");
    }

    /** P4：知识条目的分类参与检索硬过滤；兼容旧客户端，未传时创建默认 TECH、更新保持原值 */
    private String normalizeKnowledgeCategory(String category, boolean defaultTech) {
        if (category == null || category.isBlank()) {
            if (defaultTech) return "TECH";
            return null;
        }
        String c = category.trim().toUpperCase(java.util.Locale.ROOT);
        if (!List.of("TECH", "PROJECT", "SCENARIO", "BEHAVIOR").contains(c)) {
            throw BizException.badRequest("category 必须是 TECH/PROJECT/SCENARIO/BEHAVIOR");
        }
        return c;
    }

    private String normalizeKnowledgeAliases(String aliases) {
        if (aliases == null) return null;
        String a = aliases.trim();
        if (a.isEmpty()) return null;
        if (a.length() > 500) throw BizException.badRequest("aliases（同义表达）最多 500 字");
        return a;
    }

    private String toJson(List<String> hints) {
        if (hints == null || hints.isEmpty()) return null;
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < hints.size(); i++) {
            if (i > 0) sb.append(',');
            sb.append('"').append(hints.get(i).replace("\"", "\\\"")).append('"');
        }
        return sb.append(']').toString();
    }

    private String nextKbCode() {
        Long max = knowledgeItemMapper.selectList(new LambdaQueryWrapper<KnowledgeItem>()
                        .orderByDesc(KnowledgeItem::getId).last("LIMIT 1")).stream()
                .findFirst()
                .map(KnowledgeItem::getKbCode)
                .map(c -> c.replace("KB-", ""))
                .map(Integer::valueOf)
                .map(i -> (long) i)
                .orElse(0L);
        return String.format("KB-%03d", max + 1);
    }

    @Data
    public static class PositionUpsert {
        private String name;
        private String description;
        private Boolean enabled;
    }

    @Data
    public static class QuestionUpsert {
        private Long positionId;
        private String category;
        private String difficulty;
        private String stem;
        private List<String> followUpHints;
    }

    @Data
    public static class KnowledgeUpsert {
        private Long positionId;
        private String category;
        private String topic;
        private String content;
        private String aliases;
    }
}
