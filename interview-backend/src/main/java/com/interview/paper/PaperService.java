package com.interview.paper;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.interview.audit.AuditService;
import com.interview.common.BizException;
import com.interview.entity.*;
import com.interview.mapper.*;
import com.interview.session.SessionDto;
import com.interview.session.SessionService;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.*;

/**
 * 收藏夹与自建套卷（第四条业务流程，V11）：
 * 收藏题目 → 按岗位自组套卷（固定题序）→ 用 PAPER 模式按卷内题目发起面试。
 */
@Service
@RequiredArgsConstructor
public class PaperService {

    private final QuestionFavoriteMapper favoriteMapper;
    private final CustomPaperMapper paperMapper;
    private final CustomPaperItemMapper paperItemMapper;
    private final QuestionMapper questionMapper;
    private final PositionMapper positionMapper;
    private final SessionService sessionService;

    @Autowired(required = false)
    private AuditService auditService;

    // ---------- 收藏 ----------

    public List<PaperDto.FavoriteView> listFavorites(Long userId) {
        List<QuestionFavorite> rows = favoriteMapper.selectList(new LambdaQueryWrapper<QuestionFavorite>()
                .eq(QuestionFavorite::getUserId, userId)
                .orderByDesc(QuestionFavorite::getId));
        Map<Long, Question> qById = new HashMap<>();
        Map<Long, Position> pById = new HashMap<>();
        for (QuestionFavorite f : rows) {
            if (qById.containsKey(f.getQuestionId())) continue;
            Question q = questionMapper.selectById(f.getQuestionId());
            if (q != null) {
                qById.put(q.getId(), q);
                pById.computeIfAbsent(q.getPositionId(), positionMapper::selectById);
            }
        }
        return rows.stream().map(f -> {
            Question q = qById.get(f.getQuestionId());
            Position p = q == null ? null : pById.get(q.getPositionId());
            PaperDto.FavoriteView v = new PaperDto.FavoriteView();
            v.setId(f.getId());
            v.setQuestionId(f.getQuestionId());
            v.setNote(f.getNote());
            v.setCreatedAt(f.getCreatedAt());
            if (q != null) {
                v.setPositionId(q.getPositionId());
                v.setPositionName(p == null ? null : p.getName());
                v.setCategory(q.getCategory());
                v.setDifficulty(q.getDifficulty());
                v.setStem(q.getStem());
            }
            return v;
        }).toList();
    }

    /** 201 = 首次收藏；200 = 幂等命中（更新备注） */
    @Transactional
    public boolean favorite(Long userId, PaperDto.FavoriteReq req, boolean[] created) {
        Question q = activeQuestion(req.getQuestionId());
        QuestionFavorite exist = favoriteMapper.selectOne(new LambdaQueryWrapper<QuestionFavorite>()
                .eq(QuestionFavorite::getUserId, userId)
                .eq(QuestionFavorite::getQuestionId, q.getId())
                .last("LIMIT 1"));
        if (exist != null) {
            if (req.getNote() != null) {
                exist.setNote(req.getNote());
                favoriteMapper.updateById(exist);
            }
            created[0] = false;
            return false;
        }
        QuestionFavorite row = new QuestionFavorite();
        row.setUserId(userId);
        row.setQuestionId(q.getId());
        row.setNote(req.getNote());
        row.setCreatedAt(LocalDateTime.now());
        try {
            favoriteMapper.insert(row);
        } catch (DuplicateKeyException ignored) {
            created[0] = false;
            return false;
        }
        created[0] = true;
        audit(userId, "FAVORITE_ADD", "QUESTION", q.getId(), null);
        return true;
    }

    @Transactional
    public void unfavorite(Long userId, Long questionId) {
        int deleted = favoriteMapper.delete(new LambdaQueryWrapper<QuestionFavorite>()
                .eq(QuestionFavorite::getUserId, userId)
                .eq(QuestionFavorite::getQuestionId, questionId));
        if (deleted == 0) throw BizException.notFound("收藏不存在");
        audit(userId, "FAVORITE_REMOVE", "QUESTION", questionId, null);
    }

    // ---------- 自建套卷 ----------

    public List<PaperDto.PaperView> listPapers(Long userId) {
        return paperMapper.selectList(new LambdaQueryWrapper<CustomPaper>()
                .eq(CustomPaper::getUserId, userId)
                .orderByDesc(CustomPaper::getId))
                .stream().map(p -> toView(p, false)).toList();
    }

    public PaperDto.PaperView detail(Long userId, Long paperId) {
        return toView(owned(userId, paperId), true);
    }

    @Transactional
    public PaperDto.PaperView create(Long userId, PaperDto.PaperReq req) {
        Position pos = positionMapper.selectById(req.getPositionId());
        if (pos == null || !Boolean.TRUE.equals(pos.getEnabled())) {
            throw BizException.badRequest("岗位不存在或已停用");
        }
        List<Long> ids = new ArrayList<>(new LinkedHashSet<>(req.getQuestionIds()));
        if (ids.size() > 20) throw BizException.badRequest("自建套卷最多 20 道题");
        List<Question> questions = new ArrayList<>();
        for (Long qid : ids) {
            Question q = activeQuestion(qid);
            if (!req.getPositionId().equals(q.getPositionId())) {
                throw BizException.badRequest("题目 " + qid + " 不属于所选岗位");
            }
            questions.add(q);
        }
        LocalDateTime now = LocalDateTime.now();
        CustomPaper p = new CustomPaper();
        p.setUserId(userId);
        p.setPositionId(req.getPositionId());
        p.setTitle(req.getTitle().trim());
        p.setDescription(req.getDescription());
        p.setCreatedAt(now);
        p.setUpdatedAt(now);
        paperMapper.insert(p);
        int order = 1;
        for (Question q : questions) {
            CustomPaperItem item = new CustomPaperItem();
            item.setPaperId(p.getId());
            item.setQuestionId(q.getId());
            item.setSortOrder(order++);
            paperItemMapper.insert(item);
        }
        audit(userId, "PAPER_CREATE", "CUSTOM_PAPER", p.getId(), "questions=" + questions.size());
        return toView(p, true);
    }

    @Transactional
    public void delete(Long userId, Long paperId) {
        CustomPaper p = owned(userId, paperId);
        paperItemMapper.delete(new LambdaQueryWrapper<CustomPaperItem>()
                .eq(CustomPaperItem::getPaperId, paperId));
        paperMapper.deleteById(p.getId());
        audit(userId, "PAPER_DELETE", "CUSTOM_PAPER", paperId, null);
    }

    /** 用自建套卷发起面试（PAPER 模式，题单按卷内固定顺序快照） */
    public SessionDto.SessionView startSession(Long userId, Long paperId, boolean[] created) {
        CustomPaper p = owned(userId, paperId);
        SessionDto.CreateReq req = new SessionDto.CreateReq();
        req.setPositionId(p.getPositionId());
        req.setMode(InterviewSession.MODE_PAPER);
        req.setPaperId(paperId);
        SessionDto.SessionView view = sessionService.create(userId, req, created);
        audit(userId, "PAPER_START_SESSION", "CUSTOM_PAPER", paperId, null);
        return view;
    }

    private CustomPaper owned(Long userId, Long paperId) {
        CustomPaper p = paperMapper.selectOne(new LambdaQueryWrapper<CustomPaper>()
                .eq(CustomPaper::getId, paperId)
                .eq(CustomPaper::getUserId, userId)
                .last("LIMIT 1"));
        if (p == null) throw BizException.notFound("套卷不存在");
        return p;
    }

    private Question activeQuestion(Long questionId) {
        Question q = questionMapper.selectById(questionId);
        if (q == null || (q.getDeleted() != null && q.getDeleted() != 0L)) {
            throw BizException.notFound("题目不存在");
        }
        return q;
    }

    private PaperDto.PaperView toView(CustomPaper p, boolean withItems) {
        List<CustomPaperItem> items = paperItemMapper.selectList(new LambdaQueryWrapper<CustomPaperItem>()
                .eq(CustomPaperItem::getPaperId, p.getId())
                .orderByAsc(CustomPaperItem::getSortOrder)
                .orderByAsc(CustomPaperItem::getId));
        Position pos = positionMapper.selectById(p.getPositionId());
        PaperDto.PaperView v = new PaperDto.PaperView();
        v.setId(p.getId());
        v.setTitle(p.getTitle());
        v.setPositionId(p.getPositionId());
        v.setPositionName(pos == null ? null : pos.getName());
        v.setDescription(p.getDescription());
        v.setCreatedAt(p.getCreatedAt());
        v.setUpdatedAt(p.getUpdatedAt());
        v.setQuestionCount(items.size());
        if (withItems) {
            v.setItems(items.stream().map(it -> {
                Question q = questionMapper.selectById(it.getQuestionId());
                PaperDto.PaperItemView iv = new PaperDto.PaperItemView();
                iv.setQuestionId(it.getQuestionId());
                iv.setSortOrder(it.getSortOrder());
                if (q != null) {
                    iv.setStem(q.getStem());
                    iv.setCategory(q.getCategory());
                    iv.setDifficulty(q.getDifficulty());
                }
                return iv;
            }).toList());
        }
        return v;
    }

    private void audit(Long userId, String action, String type, Long id, String detail) {
        if (auditService != null) auditService.log(userId, action, type, id, detail);
    }
}
