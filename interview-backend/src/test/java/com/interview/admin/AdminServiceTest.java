package com.interview.admin;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.interview.common.BizException;
import com.interview.entity.KnowledgeItem;
import com.interview.entity.Position;
import com.interview.entity.Question;
import com.interview.mapper.KnowledgeItemMapper;
import com.interview.mapper.PositionMapper;
import com.interview.mapper.QuestionMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.*;

/** AdminService：岗位/题库/知识库的校验、重名冲突与软删除语义（只影响未来，不动历史） */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class AdminServiceTest {

    @Mock PositionMapper positionMapper;
    @Mock QuestionMapper questionMapper;
    @Mock KnowledgeItemMapper knowledgeItemMapper;
    private AdminService service;

    @BeforeAll
    static void initTableInfoCache() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        assistant.setCurrentNamespace("test");
        for (Class<?> e : List.of(Position.class, Question.class, KnowledgeItem.class)) {
            TableInfoHelper.initTableInfo(assistant, e);
        }
    }

    @BeforeEach
    void setUp() {
        service = new AdminService(positionMapper, questionMapper, knowledgeItemMapper);
    }

    private static Position position(long id, String name) {
        Position p = new Position();
        p.setId(id);
        p.setName(name);
        p.setEnabled(true);
        return p;
    }

    // ---------- 岗位 ----------

    @Test
    @DisplayName("新增岗位：默认启用、描述缺省为空串")
    void createPositionDefaults() {
        when(positionMapper.selectCount(any())).thenReturn(0L);
        Position p = service.createPosition("数据分析师", null);
        assertEquals("数据分析师", p.getName());
        assertEquals("", p.getDescription());
        assertTrue(p.getEnabled());
        assertNotNull(p.getCreatedAt());
        verify(positionMapper).insert(p);
    }

    @Test
    @DisplayName("岗位名空白或超 50 字 400")
    void createPositionInvalidName() {
        BizException blank = assertThrows(BizException.class, () -> service.createPosition("  ", "x"));
        assertEquals(400, blank.getStatus().value());
        BizException tooLong = assertThrows(BizException.class, () -> service.createPosition("岗".repeat(51), "x"));
        assertEquals(400, tooLong.getStatus().value());
        verify(positionMapper, never()).insert(any(Position.class));
    }

    @Test
    @DisplayName("岗位重名 409 POSITION_NAME_TAKEN")
    void createPositionDuplicate() {
        when(positionMapper.selectCount(any())).thenReturn(1L);
        BizException ex = assertThrows(BizException.class, () -> service.createPosition("Java 后端开发工程师", ""));
        assertEquals(409, ex.getStatus().value());
        assertEquals("POSITION_NAME_TAKEN", ex.getCode());
    }

    @Test
    @DisplayName("编辑岗位：不存在 404；改名撞别家 409；只改启用状态不动其它字段")
    void updatePosition() {
        when(positionMapper.selectById(999L)).thenReturn(null);
        assertEquals(404, assertThrows(BizException.class,
                () -> service.updatePosition(999L, "x", null, null)).getStatus().value());

        Position p = position(1L, "旧名");
        when(positionMapper.selectById(1L)).thenReturn(p);
        when(positionMapper.selectCount(any())).thenReturn(1L);
        BizException dup = assertThrows(BizException.class, () -> service.updatePosition(1L, "别家名", null, null));
        assertEquals(409, dup.getStatus().value());

        when(positionMapper.selectCount(any())).thenReturn(0L);
        service.updatePosition(1L, null, null, false);
        assertFalse(p.getEnabled());
        assertEquals("旧名", p.getName());
        verify(positionMapper).updateById(p);
    }

    // ---------- 题库 ----------

    @Test
    @DisplayName("新增题目：岗位不存在 / 分类非法 / 难度非法 / 题干空或超 500 均 400")
    void createQuestionValidation() {
        when(positionMapper.selectById(1L)).thenReturn(position(1L, "Java"));
        when(positionMapper.selectById(99L)).thenReturn(null);

        assertEquals(400, assertThrows(BizException.class,
                () -> service.createQuestion(99L, "TECH", "EASY", "题干", null)).getStatus().value());
        assertEquals(400, assertThrows(BizException.class,
                () -> service.createQuestion(1L, "OTHER", "EASY", "题干", null)).getStatus().value());
        assertEquals(400, assertThrows(BizException.class,
                () -> service.createQuestion(1L, "TECH", "IMPOSSIBLE", "题干", null)).getStatus().value());
        assertEquals(400, assertThrows(BizException.class,
                () -> service.createQuestion(1L, "TECH", "EASY", "  ", null)).getStatus().value());
        assertEquals(400, assertThrows(BizException.class,
                () -> service.createQuestion(1L, "TECH", "EASY", "题".repeat(501), null)).getStatus().value());
        verify(questionMapper, never()).insert(any(Question.class));
    }

    @Test
    @DisplayName("新增题目成功：deleted=0，追问提示序列化成 JSON")
    void createQuestionSuccess() {
        when(positionMapper.selectById(1L)).thenReturn(position(1L, "Java"));
        Question q = service.createQuestion(1L, "TECH", "MEDIUM", "说说 B+ 树", List.of("追问一", "追问二"));
        assertEquals(0L, q.getDeleted());
        assertEquals("[\"追问一\",\"追问二\"]", q.getFollowUpHints());
        assertNotNull(q.getCreatedAt());
        verify(questionMapper).insert(q);
    }

    @Test
    @DisplayName("编辑题目：不存在 404；只传部分字段时保留其余原值")
    void updateQuestion() {
        when(questionMapper.selectOne(any())).thenReturn(null);
        assertEquals(404, assertThrows(BizException.class,
                () -> service.updateQuestion(8L, null, null, null, null, null)).getStatus().value());

        Question q = new Question();
        q.setId(2L); q.setPositionId(1L); q.setCategory("TECH"); q.setDifficulty("EASY"); q.setStem("旧题干");
        when(questionMapper.selectOne(any())).thenReturn(q);
        when(positionMapper.selectById(1L)).thenReturn(position(1L, "Java"));

        service.updateQuestion(2L, null, null, "HARD", null, null);
        assertEquals("HARD", q.getDifficulty());
        assertEquals("旧题干", q.getStem());
        assertEquals("TECH", q.getCategory());
        verify(questionMapper).updateById(q);
    }

    @Test
    @DisplayName("删除题目：软删 deleted=自身 id（释放唯一键），不物理删除")
    void deleteQuestionSoft() {
        when(questionMapper.selectOne(any())).thenReturn(null);
        assertEquals(404, assertThrows(BizException.class, () -> service.deleteQuestion(5L)).getStatus().value());

        Question q = new Question();
        q.setId(5L);
        when(questionMapper.selectOne(any())).thenReturn(q);
        service.deleteQuestion(5L);
        verify(questionMapper).update(isNull(), any());
        verify(questionMapper, never()).deleteById(any(Long.class));
        verify(questionMapper, never()).delete(any());
    }

    // ---------- 知识库 ----------

    @Test
    @DisplayName("新增知识条目：KB 编号取当前最大号 +1，并补零到三位")
    void createKnowledgeItemKbCode() {
        when(positionMapper.selectById(1L)).thenReturn(position(1L, "Java"));
        KnowledgeItem last = new KnowledgeItem();
        last.setId(7L);
        last.setKbCode("KB-009");
        when(knowledgeItemMapper.selectList(any())).thenReturn(List.of(last));

        KnowledgeItem k = service.createKnowledgeItem(1L, "B+ 树", "叶子节点双向链表");
        assertEquals("KB-010", k.getKbCode());
        assertEquals(0L, k.getDeleted());
        verify(knowledgeItemMapper).insert(k);
    }

    @Test
    @DisplayName("新增知识条目：岗位不存在 / topic 或 content 为空或超长均 400")
    void createKnowledgeValidation() {
        when(positionMapper.selectById(1L)).thenReturn(position(1L, "Java"));
        when(positionMapper.selectById(99L)).thenReturn(null);
        assertEquals(400, assertThrows(BizException.class,
                () -> service.createKnowledgeItem(99L, "t", "c")).getStatus().value());
        assertEquals(400, assertThrows(BizException.class,
                () -> service.createKnowledgeItem(1L, " ", "c")).getStatus().value());
        assertEquals(400, assertThrows(BizException.class,
                () -> service.createKnowledgeItem(1L, "t", " ")).getStatus().value());
        assertEquals(400, assertThrows(BizException.class,
                () -> service.createKnowledgeItem(1L, "t".repeat(101), "c")).getStatus().value());
        assertEquals(400, assertThrows(BizException.class,
                () -> service.createKnowledgeItem(1L, "t", "c".repeat(5001))).getStatus().value());
        verify(knowledgeItemMapper, never()).insert(any(KnowledgeItem.class));
    }

    @Test
    @DisplayName("编辑/删除知识条目：不存在 404；删除走软删 update 而非物理删除")
    void updateAndDeleteKnowledge() {
        when(knowledgeItemMapper.selectOne(any())).thenReturn(null);
        assertEquals(404, assertThrows(BizException.class,
                () -> service.updateKnowledgeItem(3L, null, null, null)).getStatus().value());
        assertEquals(404, assertThrows(BizException.class,
                () -> service.deleteKnowledgeItem(3L)).getStatus().value());

        KnowledgeItem k = new KnowledgeItem();
        k.setId(3L); k.setTopic("旧 topic"); k.setContent("旧 content");
        when(knowledgeItemMapper.selectOne(any())).thenReturn(k);
        service.updateKnowledgeItem(3L, null, "新 topic", null);
        assertEquals("新 topic", k.getTopic());
        assertEquals("旧 content", k.getContent());

        service.deleteKnowledgeItem(3L);
        verify(knowledgeItemMapper).update(isNull(), any());
        verify(knowledgeItemMapper, never()).deleteById(any(Long.class));
    }
}
