package com.interview.position;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.interview.common.BizException;
import com.interview.entity.Position;
import com.interview.entity.Question;
import com.interview.entity.KnowledgeItem;
import com.interview.llm.LlmClient;
import com.interview.mapper.PositionMapper;
import com.interview.mapper.QuestionMapper;
import com.interview.mapper.KnowledgeItemMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
@RequiredArgsConstructor
public class PositionService {

    private final PositionMapper positionMapper;
    private final QuestionMapper questionMapper;
    private final KnowledgeItemMapper knowledgeItemMapper;
    private final LlmClient llmClient;

    /** 岗位列表（登录后；仅启用岗位；aiAvailable 来自 LLM 健康检查，C4） */
    @Cacheable(cacheNames = "positions", key = "'enabled'")
    public List<PositionView> listEnabled() {
        List<Position> positions = positionMapper.selectList(new LambdaQueryWrapper<Position>()
                .eq(Position::getEnabled, true));
        boolean aiAvailable = llmClient.isAvailable();
        return positions.stream().map(p -> {
            PositionView v = new PositionView();
            v.setId(p.getId());
            v.setName(p.getName());
            v.setDescription(p.getDescription());
            v.setQuestionCount(questionMapper.selectCount(new LambdaQueryWrapper<Question>()
                    .eq(Question::getPositionId, p.getId())
                    .eq(Question::getDeleted, 0L)));
            v.setKbCount(knowledgeItemMapper.selectCount(new LambdaQueryWrapper<KnowledgeItem>()
                    .eq(KnowledgeItem::getPositionId, p.getId())
                    .eq(KnowledgeItem::getDeleted, 0L)));
            v.setEnabled(p.getEnabled());
            v.setAiAvailable(aiAvailable);
            return v;
        }).toList();
    }

    /** 练习者可见的岗位题库列表（自建套卷选题用，只返回题干与分类难度） */
    public List<QuestionView> listQuestions(Long positionId) {
        requireEnabled(positionId);
        return questionMapper.selectList(new LambdaQueryWrapper<Question>()
                .eq(Question::getPositionId, positionId)
                .eq(Question::getDeleted, 0L)
                .orderByAsc(Question::getId))
                .stream().map(q -> {
                    QuestionView v = new QuestionView();
                    v.setId(q.getId());
                    v.setStem(q.getStem());
                    v.setCategory(q.getCategory());
                    v.setDifficulty(q.getDifficulty());
                    return v;
                }).toList();
    }

    /** 题单抽样用的内部校验：岗位必须存在且启用（发起会话 S03 前置） */
    public Position requireEnabled(Long positionId) {
        Position p = positionMapper.selectById(positionId);
        if (p == null || !Boolean.TRUE.equals(p.getEnabled())) {
            throw BizException.badRequest("岗位不存在或已停用");
        }
        return p;
    }

    @lombok.Data
    public static class PositionView {
        private Long id;
        private String name;
        private String description;
        private Long questionCount;
        private Long kbCount;
        private Boolean enabled;
        private Boolean aiAvailable;
    }

    @lombok.Data
    public static class QuestionView {
        private Long id;
        private String stem;
        private String category;
        private String difficulty;
    }
}
