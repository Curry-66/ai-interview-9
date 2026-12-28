package com.interview.competency;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.interview.audit.AuditService;
import com.interview.common.BizException;
import com.interview.entity.*;
import com.interview.jd.JdDto;
import com.interview.jd.JdService;
import com.interview.mapper.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * P1 岗位能力标注与定制卷盲评 + P2 同能力陌生变式题复答（V13–V15）。
 *
 * <p>P1 盲评分两段：创建匿名 A/B 对照卷时来源只落库不回传；提交逐题覆盖判断后服务端才揭晓，
 * 并给出每个能力的逐题证据、遗漏项、重题与 V12 JD 命中关联。每条记录绑定一名评审人，
 * 第二名评审人创建自己的记录即可对同一对试卷（同一 pairFingerprint）独立复核。</p>
 *
 * <p>P2 复答对照同样分两段：先创建匿名 A/B 答案记录，评审提交逐要点命中后才揭晓哪份是首答、
 * 哪份是陌生变式复答；两种业务背景使用同一份能力要点清单，首答缺失要点在揭晓后计算。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CompetencyService {

    private final PositionMapper positionMapper;
    private final PositionCompetencyMapper competencyMapper;
    private final QuestionMapper questionMapper;
    private final BlindReviewRecordMapper blindReviewMapper;
    private final AnswerComparisonMapper comparisonMapper;
    private final InterviewSessionMapper sessionMapper;
    private final QuestionItemMapper questionItemMapper;
    private final QaRoundMapper qaRoundMapper;
    private final JdService jdService;
    private final ObjectMapper objectMapper;

    @Autowired(required = false)
    private AuditService auditService;

    private static final String SOURCE_NORMAL = "NORMAL";
    private static final String SOURCE_CUSTOM = "CUSTOM";
    private static final int BLIND_PAPER_SIZE = 5;
    private static final int MAX_RUBRIC_POINTS = 12;
    private static final Pattern CODE_PATTERN = Pattern.compile("[A-Z0-9][A-Z0-9_-]{1,39}");
    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final List<String> DEFAULT_RUBRIC = List.of(
            "核心概念与原理说清楚", "适用场景与取舍能展开", "结合新背景给出可执行做法");

    // ==================== P1：岗位能力标注 ====================

    public CompetencyDto.AdminView adminView(Long positionId) {
        Position p = requirePosition(positionId);
        CompetencyDto.AdminView v = new CompetencyDto.AdminView();
        v.setPositionId(positionId);
        v.setPositionName(p.getName());
        v.setCompetencies(competencyViews(positionId));
        v.setQuestions(questionTags(positionId));
        try {
            JdDto.JdView jd = jdService.adminView(positionId);
            v.setJdConfigured(Boolean.TRUE.equals(jd.getHasJd()));
            v.setJdKeywords(jd.getKeywords() == null ? List.of() : jd.getKeywords().stream().map(k -> {
                CompetencyDto.KeywordBrief kv = new CompetencyDto.KeywordBrief();
                kv.setKeyword(k.getKeyword());
                kv.setWeight(k.getWeight());
                return kv;
            }).toList());
        } catch (Exception e) {
            v.setJdConfigured(false);
            v.setJdKeywords(List.of());
        }
        return v;
    }

    @Transactional
    @org.springframework.cache.annotation.CacheEvict(cacheNames = "positions", allEntries = true)
    public CompetencyDto.AdminView save(Long adminId, Long positionId, CompetencyDto.SaveReq req) {
        requirePosition(positionId);
        if (req == null || req.getCompetencies() == null || req.getCompetencies().isEmpty()) {
            throw BizException.badRequest("该岗位至少需要标注一项能力");
        }
        if (req.getCompetencies().size() > 20) throw BizException.badRequest("单个岗位最多 20 项能力");
        List<CompetencyDto.CompetencyView> list = req.getCompetencies();
        Set<String> codes = new HashSet<>();
        for (CompetencyDto.CompetencyView c : list) {
            if (c.getCode() == null || c.getCode().isBlank() || c.getName() == null || c.getName().isBlank()) {
                throw BizException.badRequest("能力项编码与名称不能为空");
            }
            String code = c.getCode().trim().toUpperCase(Locale.ROOT);
            if (!CODE_PATTERN.matcher(code).matches()) {
                throw BizException.badRequest("能力项编码须为 2–40 位大写字母/数字/下划线/短横线：" + code);
            }
            if (!codes.add(code)) throw BizException.badRequest("能力项编码重复：" + code);
            if (c.getName().trim().length() > 80) throw BizException.badRequest("能力项名称最多 80 字：" + code);
            if (c.getDescription() != null && c.getDescription().length() > 300) {
                throw BizException.badRequest("能力项描述最多 300 字：" + code);
            }
            c.setCode(code);
            c.setName(c.getName().trim());
            c.setRubricPoints(normalizeRubric(c.getRubricPoints(), true));
        }
        // 删除被移除的能力项，并清空题目上的悬挂标注（历史会话使用题干快照，不受影响）
        competencyMapper.delete(new LambdaQueryWrapper<PositionCompetency>()
                .eq(PositionCompetency::getPositionId, positionId)
                .notIn(PositionCompetency::getCode, codes));
        questionMapper.update(null, new LambdaUpdateWrapper<Question>()
                .eq(Question::getPositionId, positionId)
                .isNotNull(Question::getCompetencyCode)
                .notIn(Question::getCompetencyCode, codes)
                .set(Question::getCompetencyCode, null)
                .set(Question::getVariantGroup, null));
        int order = 1;
        for (CompetencyDto.CompetencyView c : list) {
            PositionCompetency row = competencyMapper.selectOne(new LambdaQueryWrapper<PositionCompetency>()
                    .eq(PositionCompetency::getPositionId, positionId)
                    .eq(PositionCompetency::getCode, c.getCode()).last("LIMIT 1"));
            if (row == null) {
                row = new PositionCompetency();
                row.setPositionId(positionId);
                row.setCode(c.getCode());
            }
            row.setName(c.getName());
            row.setDescription(c.getDescription() == null ? null : c.getDescription().trim());
            row.setRubricJson(toJson(c.getRubricPoints()));
            row.setSortOrder(c.getSortOrder() == null ? order++ : c.getSortOrder());
            if (row.getId() == null) competencyMapper.insert(row);
            else competencyMapper.updateById(row);
        }
        if (req.getQuestions() != null) {
            for (CompetencyDto.QuestionTagUpdate u : req.getQuestions()) {
                if (u.getQuestionId() == null) continue;
                Question q = questionMapper.selectById(u.getQuestionId());
                if (q == null || !positionId.equals(q.getPositionId()) || !Long.valueOf(0L).equals(q.getDeleted())) {
                    throw BizException.notFound("题目不存在或不属于该岗位：" + u.getQuestionId());
                }
                String code = u.getCompetencyCode() == null || u.getCompetencyCode().isBlank()
                        ? null : u.getCompetencyCode().trim().toUpperCase(Locale.ROOT);
                if (code != null && !codes.contains(code)) {
                    throw BizException.badRequest("题目能力项未定义：" + code);
                }
                String group = u.getVariantGroup() == null || u.getVariantGroup().isBlank()
                        ? null : u.getVariantGroup().trim().toUpperCase(Locale.ROOT);
                if (code != null && group == null) {
                    throw BizException.badRequest("标注能力项的题目必须同时填写变式组（同能力不同组即陌生变式题）");
                }
                if (group != null && group.length() > 40) throw BizException.badRequest("变式组编码最多 40 字符");
                q.setCompetencyCode(code);
                q.setVariantGroup(code == null ? null : group);
                questionMapper.updateById(q);
            }
        }
        audit(adminId, "ADMIN_SAVE_COMPETENCY", "POSITION", positionId, "competencies=" + codes.size());
        return adminView(positionId);
    }

    // ==================== P1：定制卷盲评 ====================

    /** 生成匿名 A/B 对照卷并落一条 PENDING 盲评，先不暴露哪卷是定制卷 */
    @Transactional
    public CompetencyDto.BlindPaperView createBlindPaper(Long adminId, Long positionId) {
        Position pos = requirePosition(positionId);
        List<CompetencyDto.CompetencyView> tasks = competencyViews(positionId);
        if (tasks.isEmpty()) throw BizException.badRequest("该岗位尚未标注能力项，请先完成能力标注");

        List<Question> all = validQuestions(positionId);
        int target = Math.min(BLIND_PAPER_SIZE, all.size() / 2);
        if (target < 2) throw BizException.badRequest("该岗位有效题目不足 4 道，无法生成同题量匿名对照卷");
        List<Long> customIds = customPaperIds(positionId, target, all);
        List<Long> normalIds = normalPaperIds(all, customIds, target);
        if (customIds.size() != target || normalIds.size() != target) {
            throw BizException.badRequest("该岗位有效题目不足，无法生成同题量且不重题的匿名对照卷");
        }
        // A/B 分配由服务端决定并入库，评审提交前无从得知来源；同岗位同题量时分配稳定，便于第二人复核同一对卷
        boolean aIsCustom = Math.floorMod(Objects.hash(positionId, all.size(), customIds), 2) == 0;
        List<Long> paperAIds = aIsCustom ? customIds : normalIds;
        List<Long> paperBIds = aIsCustom ? normalIds : customIds;
        String fingerprint = fingerprint(paperAIds, paperBIds);

        BlindReviewRecord rec = new BlindReviewRecord();
        rec.setPositionId(positionId);
        rec.setReviewerId(adminId);
        rec.setPaperASource(aIsCustom ? SOURCE_CUSTOM : SOURCE_NORMAL);
        rec.setPaperBSource(aIsCustom ? SOURCE_NORMAL : SOURCE_CUSTOM);
        rec.setPaperAIdsJson(toJson(paperAIds));
        rec.setPaperBIdsJson(toJson(paperBIds));
        rec.setStatus(BlindReviewRecord.STATUS_PENDING);
        rec.setJudgmentsJson("[]");
        rec.setSummaryJson(toJson(Map.of("revealed", false, "paperA", paperAIds, "paperB", paperBIds)));
        rec.setCreatedAt(LocalDateTime.now());
        blindReviewMapper.insert(rec);

        CompetencyDto.BlindPaperView v = new CompetencyDto.BlindPaperView();
        v.setReviewId(rec.getId());
        v.setPositionId(positionId);
        v.setPositionName(pos.getName());
        v.setRevealed(false);
        v.setTotalTasks(tasks.size());
        v.setPairFingerprint(fingerprint);
        v.setTasks(tasks);
        v.setPaperA(anonymousPaper("A", paperAIds, all));
        v.setPaperB(anonymousPaper("B", paperBIds, all));
        audit(adminId, "ADMIN_CREATE_BLIND_REVIEW", "BLIND_REVIEW", rec.getId(), "pair=" + fingerprint);
        return v;
    }

    /** 提交逐题覆盖判断 → 服务端揭晓来源，硬校验证据题号并统计能力覆盖差异 */
    @Transactional
    public CompetencyDto.BlindResultView submitBlindReview(Long adminId, Long positionId,
                                                           Long reviewId, CompetencyDto.BlindSubmitReq req) {
        requirePosition(positionId);
        BlindReviewRecord rec = blindReviewMapper.selectOne(new LambdaQueryWrapper<BlindReviewRecord>()
                .eq(BlindReviewRecord::getId, reviewId)
                .eq(BlindReviewRecord::getPositionId, positionId)
                .last("LIMIT 1"));
        if (rec == null) throw BizException.notFound("盲评记录不存在");
        if (rec.getReviewerId() != null && !rec.getReviewerId().equals(adminId)) {
            throw BizException.forbidden("该匿名卷已分配给其他评审人，请由第二位评审人独立创建复核记录");
        }
        if (isRevealed(rec)) throw BizException.conflict("BLIND_REVIEW_ALREADY_SUBMITTED", "该盲评已提交并揭晓，不可覆盖；复核请新建独立记录");
        if (req == null || req.getJudgments() == null || req.getJudgments().isEmpty()) {
            throw BizException.badRequest("请至少提交一条逐题覆盖判断");
        }

        Set<String> validCodes = competencyViews(positionId).stream()
                .map(CompetencyDto.CompetencyView::getCode).collect(Collectors.toSet());
        List<Long> idsA = paperIds(rec, "paperA", rec.getPaperAIdsJson());
        List<Long> idsB = paperIds(rec, "paperB", rec.getPaperBIdsJson());
        Set<Long> setA = new HashSet<>(idsA);
        Set<Long> setB = new HashSet<>(idsB);
        if (idsA.isEmpty() || idsB.isEmpty()) {
            throw BizException.badRequest("匿名卷快照缺失，无法核验证据，请重新生成盲评");
        }
        Map<Long, String> stems = questionMapper.selectBatchIds(
                        java.util.stream.Stream.concat(idsA.stream(), idsB.stream()).distinct().toList())
                .stream().collect(Collectors.toMap(Question::getId, Question::getStem));

        Map<String, Map<String, LinkedHashSet<Long>>> evidence = new LinkedHashMap<>();
        evidence.put(SOURCE_NORMAL, new LinkedHashMap<>());
        evidence.put(SOURCE_CUSTOM, new LinkedHashMap<>());
        List<CompetencyDto.Judgment> normalized = new ArrayList<>();
        List<CompetencyDto.QuestionCoverageView> questionCoverage = new ArrayList<>();
        int claims = 0;
        for (CompetencyDto.Judgment j : req.getJudgments()) {
            if (j == null || j.getPaper() == null || j.getQuestionId() == null || j.getCoveredCodes() == null) {
                throw BizException.badRequest("每条判断必须包含 paper、questionId 与 coveredCodes");
            }
            String paper = j.getPaper().trim().toUpperCase(Locale.ROOT);
            String source = switch (paper) {
                case "A" -> rec.getPaperASource();
                case "B" -> rec.getPaperBSource();
                default -> null;
            };
            if (source == null) throw BizException.badRequest("paper 必须是 A 或 B");
            boolean belongs = "A".equals(paper) ? setA.contains(j.getQuestionId()) : setB.contains(j.getQuestionId());
            if (!belongs) {
                throw BizException.badRequest("题目 " + j.getQuestionId() + " 不属于匿名卷 " + paper + "，覆盖判断必须指向具体一道卷内题");
            }
            LinkedHashSet<String> distinctCodes = new LinkedHashSet<>();
            for (String code : j.getCoveredCodes()) {
                String c = code == null ? "" : code.trim().toUpperCase(Locale.ROOT);
                if (!validCodes.contains(c)) throw BizException.badRequest("覆盖判断包含未定义的能力项：" + code);
                distinctCodes.add(c);
            }
            for (String c : distinctCodes) {
                evidence.get(source).computeIfAbsent(c, k -> new LinkedHashSet<>()).add(j.getQuestionId());
                claims++;
            }
            CompetencyDto.Judgment nj = new CompetencyDto.Judgment();
            nj.setPaper(paper);
            nj.setQuestionId(j.getQuestionId());
            nj.setCoveredCodes(new ArrayList<>(distinctCodes));
            normalized.add(nj);

            CompetencyDto.QuestionCoverageView qc = new CompetencyDto.QuestionCoverageView();
            qc.setPaper(paper);
            qc.setSource(source);
            qc.setQuestionId(j.getQuestionId());
            qc.setStem(stems.getOrDefault(j.getQuestionId(), ""));
            qc.setCoveredCodes(new ArrayList<>(distinctCodes));
            questionCoverage.add(qc);
        }
        if (normalized.isEmpty()) throw BizException.badRequest("请至少提交一条有效的逐题覆盖判断");
        // 一人一记录：每条提交必须有逐题判断（允许某题为空列表，表示逐题判定为未覆盖）
        if (normalized.size() < idsA.size() + idsB.size()) {
            throw BizException.badRequest("需要逐题判断两卷共 " + (idsA.size() + idsB.size()) + " 道题，当前只提交了 " + normalized.size() + " 道");
        }

        Set<Long> dupIds = new LinkedHashSet<>(idsA);
        dupIds.retainAll(idsB);
        List<Long> duplicates = new ArrayList<>(dupIds);

        List<CompetencyDto.CoverageView> coverage = new ArrayList<>();
        List<String> normalMissing = new ArrayList<>();
        List<String> customMissing = new ArrayList<>();
        int normalCovered = 0, customCovered = 0;
        for (CompetencyDto.CompetencyView t : competencyViews(positionId)) {
            Map<String, LinkedHashSet<Long>> normalEv = evidence.get(SOURCE_NORMAL);
            Map<String, LinkedHashSet<Long>> customEv = evidence.get(SOURCE_CUSTOM);
            boolean n = normalEv.containsKey(t.getCode());
            boolean c = customEv.containsKey(t.getCode());
            if (n) normalCovered++; else normalMissing.add(t.getCode());
            if (c) customCovered++; else customMissing.add(t.getCode());
            CompetencyDto.CoverageView cv = new CompetencyDto.CoverageView();
            cv.setCode(t.getCode());
            cv.setName(t.getName());
            cv.setNormalCovered(n ? 1 : 0);
            cv.setCustomCovered(c ? 1 : 0);
            cv.setNormalMissed(n ? 0 : 1);
            cv.setCustomMissed(c ? 0 : 1);
            cv.setNormalEvidence(coverageEvidence(t.getCode(), SOURCE_NORMAL, normalEv, rec, stems));
            cv.setCustomEvidence(coverageEvidence(t.getCode(), SOURCE_CUSTOM, customEv, rec, stems));
            coverage.add(cv);
        }

        LocalDateTime now = LocalDateTime.now();
        CompetencyDto.BlindResultView out = new CompetencyDto.BlindResultView();
        out.setReviewId(rec.getId());
        out.setPositionId(positionId);
        out.setRevealed(true);
        out.setPaperASource(rec.getPaperASource());
        out.setPaperBSource(rec.getPaperBSource());
        out.setJudgmentCount(claims);
        out.setDuplicateCount(duplicates.size());
        out.setTotalTasks(validCodes.size());
        out.setNormalCovered(normalCovered);
        out.setCustomCovered(customCovered);
        out.setCoverageDelta(customCovered - normalCovered);
        out.setNormalMissedTaskCount(normalMissing.size());
        out.setCustomMissedTaskCount(customMissing.size());
        out.setNormalMissingCodes(normalMissing);
        out.setCustomMissingCodes(customMissing);
        out.setCoverage(coverage);
        out.setQuestionCoverage(questionCoverage);
        out.setDuplicateQuestionIds(duplicates);
        out.setJdEvidence(jdEvidence(positionId, idsA, idsB, rec));
        out.setPairFingerprint(fingerprint(idsA, idsB));
        out.setReviewerId(adminId);
        out.setSubmittedAt(now.format(TS));

        int updated = blindReviewMapper.update(null, new LambdaUpdateWrapper<BlindReviewRecord>()
                .eq(BlindReviewRecord::getId, rec.getId())
                .eq(BlindReviewRecord::getStatus, BlindReviewRecord.STATUS_PENDING)
                .set(BlindReviewRecord::getStatus, BlindReviewRecord.STATUS_REVEALED)
                .set(BlindReviewRecord::getJudgmentsJson, toJson(normalized))
                .set(BlindReviewRecord::getSummaryJson, toJson(out))
                .set(BlindReviewRecord::getSubmittedAt, now));
        if (updated == 0) throw BizException.conflict("BLIND_REVIEW_ALREADY_SUBMITTED", "该盲评已被提交，请刷新记录");
        audit(adminId, "ADMIN_BLIND_REVIEW", "POSITION", positionId,
                "review=" + rec.getId() + ",delta=" + out.getCoverageDelta() + ",pair=" + out.getPairFingerprint());
        return out;
    }

    public List<CompetencyDto.BlindRecordView> blindRecords(Long positionId) {
        requirePosition(positionId);
        return blindReviewMapper.selectList(new LambdaQueryWrapper<BlindReviewRecord>()
                .eq(BlindReviewRecord::getPositionId, positionId)
                .orderByDesc(BlindReviewRecord::getId)
                .last("LIMIT 20")).stream().map(r -> {
            CompetencyDto.BlindRecordView v = new CompetencyDto.BlindRecordView();
            v.setId(r.getId());
            v.setPositionId(r.getPositionId());
            v.setReviewerId(r.getReviewerId());
            boolean revealed = isRevealed(r);
            v.setRevealed(revealed);
            v.setStatus(revealed ? BlindReviewRecord.STATUS_REVEALED : BlindReviewRecord.STATUS_PENDING);
            List<Long> a = paperIds(r, "paperA", r.getPaperAIdsJson());
            List<Long> b = paperIds(r, "paperB", r.getPaperBIdsJson());
            v.setPairFingerprint(fingerprint(a, b));
            if (revealed) {
                v.setPaperASource(r.getPaperASource());
                v.setPaperBSource(r.getPaperBSource());
                v.setSummary(fromJson(r.getSummaryJson(), CompetencyDto.BlindResultView.class));
                v.setSubmittedAt(r.getSubmittedAt() == null ? null : r.getSubmittedAt().format(TS));
            }
            v.setCreatedAt(r.getCreatedAt() == null ? "" : r.getCreatedAt().format(TS));
            return v;
        }).toList();
    }

    // ==================== P2：同能力变式题与匿名复答对照 ====================

    /** 练习者可见：同能力项下不同变式组的题目集合（首题 + 陌生变式题）及共用评分要点 */
    public List<CompetencyDto.VariantGroupView> variants(Long positionId) {
        requirePosition(positionId);
        Map<String, CompetencyDto.CompetencyView> comps = competencyViews(positionId).stream()
                .collect(Collectors.toMap(CompetencyDto.CompetencyView::getCode, c -> c, (a, b) -> a));
        Map<String, List<CompetencyDto.QuestionTagView>> grouped = questionTags(positionId).stream()
                .filter(q -> q.getCompetencyCode() != null && !q.getCompetencyCode().isBlank())
                .collect(Collectors.groupingBy(CompetencyDto.QuestionTagView::getCompetencyCode, LinkedHashMap::new, Collectors.toList()));
        List<CompetencyDto.VariantGroupView> out = new ArrayList<>();
        grouped.forEach((code, qs) -> {
            Set<String> groups = qs.stream().map(CompetencyDto.QuestionTagView::getVariantGroup)
                    .filter(Objects::nonNull).collect(Collectors.toSet());
            if (groups.size() < 2) return; // 至少两种业务背景不同的变式才构成「陌生变式题」
            CompetencyDto.VariantGroupView g = new CompetencyDto.VariantGroupView();
            g.setCompetencyCode(code);
            CompetencyDto.CompetencyView c = comps.get(code);
            g.setCompetencyName(c == null ? code : c.getName());
            g.setRubricPoints(c == null ? DEFAULT_RUBRIC : c.getRubricPoints());
            g.setVariants(qs);
            out.add(g);
        });
        return out;
    }

    /** 创建匿名首答/陌生变式复答对照：A/B 来源只落库，提交盲评前不回传 */
    @Transactional
    public CompetencyDto.ComparisonView createComparison(Long userId, CompetencyDto.ComparisonReq req) {
        if (req == null || req.getCompetencyCode() == null || req.getFirstQuestionId() == null
                || req.getVariantQuestionId() == null) {
            throw BizException.badRequest("competencyCode / firstQuestionId / variantQuestionId 必填");
        }
        String code = req.getCompetencyCode().trim().toUpperCase(Locale.ROOT);
        if (req.getFirstQuestionId().equals(req.getVariantQuestionId())) {
            throw BizException.badRequest("首答与复答必须使用不同的变式题");
        }
        Question q1 = questionMapper.selectById(req.getFirstQuestionId());
        Question q2 = questionMapper.selectById(req.getVariantQuestionId());
        if (q1 == null || q2 == null || !Long.valueOf(0L).equals(q1.getDeleted()) || !Long.valueOf(0L).equals(q2.getDeleted())) {
            throw BizException.badRequest("首答或变式复答题不存在");
        }
        if (!Objects.equals(q1.getPositionId(), q2.getPositionId())) {
            throw BizException.badRequest("两道题必须属于同一岗位");
        }
        if (!code.equals(q1.getCompetencyCode()) || !code.equals(q2.getCompetencyCode())) {
            throw BizException.badRequest("两道题必须同属该能力项");
        }
        if (q1.getVariantGroup() == null || q2.getVariantGroup() == null
                || q1.getVariantGroup().equals(q2.getVariantGroup())) {
            throw BizException.badRequest("复答题必须与首答题分属不同变式组（业务背景不同）");
        }
        Long positionId = q1.getPositionId();
        if (req.getPositionId() != null && !req.getPositionId().equals(positionId)) {
            throw BizException.badRequest("positionId 与题目所属岗位不一致");
        }
        String firstAnswer = resolveAnswer(userId, positionId, req.getFirstSessionId(), req.getFirstQuestionId(), req.getFirstAnswer());
        String variantAnswer = resolveAnswer(userId, positionId, req.getVariantSessionId(), req.getVariantQuestionId(), req.getVariantAnswer());
        if (firstAnswer == null || firstAnswer.isBlank() || variantAnswer == null || variantAnswer.isBlank()) {
            throw BizException.badRequest("首答与变式复答都必须有回答文本，或提供本人对应会话 ID 由服务端导入");
        }
        CompetencyDto.CompetencyView comp = competencyViews(positionId).stream()
                .filter(c -> c.getCode().equals(code)).findFirst().orElse(null);
        List<String> rubric = comp == null || comp.getRubricPoints().isEmpty()
                ? DEFAULT_RUBRIC : comp.getRubricPoints();

        boolean aIsOriginal = Math.floorMod(Objects.hash(code, req.getFirstQuestionId(), req.getVariantQuestionId()), 2) == 0;
        AnswerComparison row = new AnswerComparison();
        row.setUserId(userId);
        row.setPositionId(positionId);
        row.setCompetencyCode(code);
        row.setFirstQuestionId(req.getFirstQuestionId());
        row.setVariantQuestionId(req.getVariantQuestionId());
        row.setFirstAnswer(firstAnswer);
        row.setVariantAnswer(variantAnswer);
        row.setRubricJson(toJson(rubric));
        row.setAnswerASource(aIsOriginal ? AnswerComparison.SOURCE_ORIGINAL : AnswerComparison.SOURCE_VARIANT);
        row.setAnswerBSource(aIsOriginal ? AnswerComparison.SOURCE_VARIANT : AnswerComparison.SOURCE_ORIGINAL);
        row.setJudgmentsJson("[]");
        row.setKeptPointsJson("[]");
        row.setMissingPointsJson("[]");
        row.setVerdict(AnswerComparison.PENDING);
        row.setFirstSessionId(req.getFirstSessionId());
        row.setVariantSessionId(req.getVariantSessionId());
        LocalDateTime now = LocalDateTime.now();
        row.setCreatedAt(now);
        row.setUpdatedAt(now);
        comparisonMapper.insert(row);
        audit(userId, "CREATE_ANSWER_COMPARISON", "ANSWER_COMPARISON", row.getId(), code + ":PENDING");
        return comparisonView(row);
    }

    /** 提交盲评：同一要点清单分别判定 A/B，服务端揭晓来源并计算首答缺项/复答保留要点 */
    @Transactional
    public CompetencyDto.ComparisonView reviewComparison(Long userId, Long id, CompetencyDto.ComparisonReviewReq req) {
        if (req == null) throw BizException.badRequest("盲评内容不能为空");
        AnswerComparison row = comparisonMapper.selectOne(new LambdaQueryWrapper<AnswerComparison>()
                .eq(AnswerComparison::getId, id).eq(AnswerComparison::getUserId, userId).last("LIMIT 1"));
        if (row == null) throw BizException.notFound("复答对照记录不存在");
        if (!AnswerComparison.PENDING.equals(row.getVerdict()) || row.getReviewedAt() != null) {
            throw BizException.conflict("COMPARISON_ALREADY_REVIEWED", "该对照记录已揭晓，不可覆盖评分");
        }
        String verdict = req.getVerdict() == null ? "" : req.getVerdict().trim().toUpperCase(Locale.ROOT);
        if (!List.of(AnswerComparison.TRANSFER, AnswerComparison.MEMORIZED).contains(verdict)) {
            throw BizException.badRequest("verdict 必须是 TRANSFER 或 MEMORIZED");
        }
        if (req.getExplanation() == null || req.getExplanation().isBlank()
                || req.getExplanation().trim().length() > 1000) {
            throw BizException.badRequest("请填写 1–1000 字的解题思路与迁移判定说明");
        }
        List<String> rubric = rubricOf(row);
        if (req.getPointJudgments() == null || req.getPointJudgments().size() != rubric.size()) {
            throw BizException.badRequest("需要按同一评分要点逐条盲评，共 " + rubric.size() + " 条");
        }
        Map<String, CompetencyDto.PointJudgment> byPoint = new LinkedHashMap<>();
        for (CompetencyDto.PointJudgment pj : req.getPointJudgments()) {
            if (pj == null || pj.getPoint() == null || pj.getHitA() == null || pj.getHitB() == null) {
                throw BizException.badRequest("每条要点判断必须包含 point、hitA 与 hitB");
            }
            if (byPoint.put(pj.getPoint().trim(), pj) != null) throw BizException.badRequest("评分要点重复：" + pj.getPoint());
        }
        boolean aOriginal = !AnswerComparison.SOURCE_VARIANT.equals(row.getAnswerASource());
        List<CompetencyDto.PointJudgment> canonical = new ArrayList<>();
        List<String> firstHit = new ArrayList<>(), variantHit = new ArrayList<>(), bothHit = new ArrayList<>();
        for (String point : rubric) {
            CompetencyDto.PointJudgment raw = byPoint.get(point);
            if (raw == null) throw BizException.badRequest("缺少评分要点的盲评：" + point);
            boolean orig = aOriginal ? Boolean.TRUE.equals(raw.getHitA()) : Boolean.TRUE.equals(raw.getHitB());
            boolean variant = aOriginal ? Boolean.TRUE.equals(raw.getHitB()) : Boolean.TRUE.equals(raw.getHitA());
            CompetencyDto.PointJudgment saved = new CompetencyDto.PointJudgment();
            saved.setPoint(point);
            saved.setHitOriginal(orig);
            saved.setHitVariant(variant);
            saved.setHitA(Boolean.TRUE.equals(raw.getHitA()));
            saved.setHitB(Boolean.TRUE.equals(raw.getHitB()));
            canonical.add(saved);
            if (orig) firstHit.add(point);
            if (variant) variantHit.add(point);
            if (orig && variant) bothHit.add(point);
        }
        List<String> missing = rubric.stream().filter(p -> !firstHit.contains(p)).toList();
        List<String> kept = List.copyOf(variantHit);
        if (AnswerComparison.TRANSFER.equals(verdict) && kept.isEmpty()) {
            throw BizException.badRequest("判定为迁移应用（TRANSFER）时，陌生变式复答应至少命中一条评分要点");
        }
        LocalDateTime now = LocalDateTime.now();
        int updated = comparisonMapper.update(null, new LambdaUpdateWrapper<AnswerComparison>()
                .eq(AnswerComparison::getId, id)
                .eq(AnswerComparison::getUserId, userId)
                .eq(AnswerComparison::getVerdict, AnswerComparison.PENDING)
                .set(AnswerComparison::getVerdict, verdict)
                .set(AnswerComparison::getExplanation, req.getExplanation().trim())
                .set(AnswerComparison::getJudgmentsJson, toJson(canonical))
                .set(AnswerComparison::getKeptPointsJson, toJson(kept))
                .set(AnswerComparison::getMissingPointsJson, toJson(missing))
                .set(AnswerComparison::getReviewerId, userId)
                .set(AnswerComparison::getReviewedAt, now)
                .set(AnswerComparison::getUpdatedAt, now));
        if (updated == 0) throw BizException.conflict("COMPARISON_ALREADY_REVIEWED", "该对照记录已被评审，请刷新");
        audit(userId, "REVIEW_ANSWER_COMPARISON", "ANSWER_COMPARISON", id,
                row.getCompetencyCode() + ":" + verdict + ",missing=" + missing.size());
        return comparisonView(comparisonMapper.selectById(id));
    }

    public List<CompetencyDto.ComparisonView> comparisons(Long userId) {
        return comparisonMapper.selectList(new LambdaQueryWrapper<AnswerComparison>()
                .eq(AnswerComparison::getUserId, userId)
                .orderByDesc(AnswerComparison::getUpdatedAt)
                .last("LIMIT 50")).stream().map(this::comparisonView).toList();
    }

    // ==================== 内部工具 ====================

    private Position requirePosition(Long positionId) {
        Position p = positionMapper.selectById(positionId);
        if (p == null) throw BizException.notFound("岗位不存在");
        return p;
    }

    private List<CompetencyDto.CompetencyView> competencyViews(Long positionId) {
        return competencyMapper.selectList(new LambdaQueryWrapper<PositionCompetency>()
                .eq(PositionCompetency::getPositionId, positionId)
                .orderByAsc(PositionCompetency::getSortOrder)
                .orderByAsc(PositionCompetency::getId)).stream().map(c -> {
            CompetencyDto.CompetencyView v = new CompetencyDto.CompetencyView();
            v.setCode(c.getCode());
            v.setName(c.getName());
            v.setDescription(c.getDescription());
            List<String> rubric = parseStringList(c.getRubricJson());
            v.setRubricPoints(rubric.isEmpty() ? DEFAULT_RUBRIC : rubric);
            v.setSortOrder(c.getSortOrder());
            return v;
        }).toList();
    }

    private List<CompetencyDto.QuestionTagView> questionTags(Long positionId) {
        return validQuestions(positionId).stream().map(q -> {
            CompetencyDto.QuestionTagView v = new CompetencyDto.QuestionTagView();
            v.setQuestionId(q.getId());
            v.setStem(q.getStem());
            v.setCategory(q.getCategory());
            v.setCompetencyCode(q.getCompetencyCode());
            v.setVariantGroup(q.getVariantGroup());
            return v;
        }).toList();
    }

    private List<Question> validQuestions(Long positionId) {
        return questionMapper.selectList(new LambdaQueryWrapper<Question>()
                .eq(Question::getPositionId, positionId)
                .eq(Question::getDeleted, 0L)
                .orderByAsc(Question::getId));
    }

    /** 定制卷来源：V12 JD 加权命中优先；不足时以已标能力项的题目补足，再以其余题目补足，始终去重 */
    private List<Long> customPaperIds(Long positionId, int size, List<Question> all) {
        LinkedHashSet<Long> ids = new LinkedHashSet<>();
        try {
            JdDto.MatchPreviewView preview = jdService.preview(positionId, size);
            if (preview != null && preview.getQuestions() != null) {
                preview.getQuestions().stream().map(JdDto.MatchQuestionView::getQuestionId)
                        .filter(id -> id != null).forEach(ids::add);
            }
        } catch (Exception ignored) {
            // 未录入 JD 时退化为能力标注题目
        }
        // 没有 JD 或 JD 命中不足时，按能力项轮转补齐，避免定制卷退化成「前几道带标签的题」
        Map<String, java.util.ArrayDeque<Question>> byComp = new LinkedHashMap<>();
        for (Question q : all) {
            if (q.getCompetencyCode() != null && !q.getCompetencyCode().isBlank()) {
                byComp.computeIfAbsent(q.getCompetencyCode(), k -> new java.util.ArrayDeque<>()).add(q);
            }
        }
        while (ids.size() < size) {
            boolean added = false;
            for (java.util.ArrayDeque<Question> dq : byComp.values()) {
                if (ids.size() >= size) break;
                while (!dq.isEmpty() && ids.contains(dq.peek().getId())) dq.poll();
                if (!dq.isEmpty()) {
                    ids.add(dq.poll().getId());
                    added = true;
                }
            }
            if (!added) break;
        }
        all.stream().map(Question::getId).forEach(ids::add);
        return new ArrayList<>(ids).stream().limit(size).toList();
    }

    /** 普通卷：排除定制卷题目，按四类均衡取同题量；题库不足时宁可报错也不制造重题 */
    private List<Long> normalPaperIds(List<Question> all, List<Long> exclude, int size) {
        Set<Long> ex = new HashSet<>(exclude);
        List<Question> pool = all.stream().filter(q -> !ex.contains(q.getId())).toList();
        if (pool.size() < size) return List.of();
        Map<String, List<Question>> byCat = pool.stream().collect(Collectors.groupingBy(Question::getCategory));
        List<Long> out = new ArrayList<>();
        for (String cat : List.of("TECH", "PROJECT", "SCENARIO", "BEHAVIOR")) {
            if (out.size() >= size) break;
            List<Question> qs = byCat.get(cat);
            if (qs != null && !qs.isEmpty()) out.add(qs.get(0).getId());
        }
        for (Question q : pool) {
            if (out.size() >= size) break;
            if (!out.contains(q.getId())) out.add(q.getId());
        }
        return out;
    }

    private CompetencyDto.AnonymousPaper anonymousPaper(String label, List<Long> ids, List<Question> all) {
        Map<Long, Question> byId = all.stream().collect(Collectors.toMap(Question::getId, q -> q, (a, b) -> a));
        CompetencyDto.AnonymousPaper p = new CompetencyDto.AnonymousPaper();
        p.setLabel(label);
        p.setQuestions(ids.stream().map(byId::get).filter(Objects::nonNull).map(q -> {
            CompetencyDto.PaperQuestion pq = new CompetencyDto.PaperQuestion();
            pq.setQuestionId(q.getId());
            pq.setStem(q.getStem());
            pq.setCategory(q.getCategory());
            return pq;
        }).toList());
        return p;
    }

    private List<CompetencyDto.CoverageEvidence> coverageEvidence(String code, String source,
                                                                  Map<String, LinkedHashSet<Long>> ev,
                                                                  BlindReviewRecord rec,
                                                                  Map<Long, String> stems) {
        LinkedHashSet<Long> ids = ev.get(code);
        if (ids == null || ids.isEmpty()) return List.of();
        String paperLabel = source.equals(rec.getPaperASource()) ? "A" : "B";
        return ids.stream().map(id -> {
            CompetencyDto.CoverageEvidence e = new CompetencyDto.CoverageEvidence();
            e.setPaper(paperLabel);
            e.setQuestionId(id);
            e.setStem(stems.getOrDefault(id, ""));
            return e;
        }).toList();
    }

    private List<CompetencyDto.JdEvidenceView> jdEvidence(Long positionId, List<Long> idsA, List<Long> idsB,
                                                         BlindReviewRecord rec) {
        List<Long> customIds = SOURCE_CUSTOM.equals(rec.getPaperASource()) ? idsA : idsB;
        Set<Long> customSet = new HashSet<>(customIds);
        try {
            JdDto.MatchPreviewView preview = jdService.preview(positionId, Math.max(customIds.size(), 1));
            return preview.getQuestions().stream().filter(q -> customSet.contains(q.getQuestionId())).map(q -> {
                CompetencyDto.JdEvidenceView v = new CompetencyDto.JdEvidenceView();
                v.setQuestionId(q.getQuestionId());
                v.setStem(q.getStem());
                v.setHits(q.getHits() == null ? List.of() : q.getHits());
                return v;
            }).toList();
        } catch (Exception e) {
            return List.of();
        }
    }

    private static boolean isRevealed(BlindReviewRecord r) {
        return BlindReviewRecord.STATUS_REVEALED.equals(r.getStatus())
                || (r.getSummaryJson() != null && r.getSummaryJson().contains("\"revealed\":true"));
    }

    private List<Long> paperIds(BlindReviewRecord rec, String key, String columnJson) {
        List<Long> ids = parseLongList(columnJson);
        if (ids.isEmpty()) {
            Map<String, Object> pending = fromJson(rec.getSummaryJson(), Map.class);
            if (pending != null && pending.get(key) instanceof List<?> list) {
                ids = list.stream().filter(Number.class::isInstance).map(o -> ((Number) o).longValue()).toList();
            }
        }
        return ids;
    }

    private String resolveAnswer(Long userId, Long positionId, Long sessionId, Long questionId, String provided) {
        if (sessionId == null) return provided == null ? null : provided.trim();
        InterviewSession s = sessionMapper.selectById(sessionId);
        if (s == null || !Objects.equals(s.getUserId(), userId)) throw BizException.notFound("来源会话不存在");
        if (!Objects.equals(s.getPositionId(), positionId)) throw BizException.badRequest("来源会话与题目岗位不一致");
        List<QuestionItem> items = questionItemMapper.selectList(new LambdaQueryWrapper<QuestionItem>()
                .eq(QuestionItem::getSessionId, sessionId)
                .eq(QuestionItem::getQuestionId, questionId)
                .orderByAsc(QuestionItem::getQuestionIndex));
        for (QuestionItem item : items) {
            QaRound r = qaRoundMapper.selectOne(new LambdaQueryWrapper<QaRound>()
                    .eq(QaRound::getQuestionItemId, item.getId())
                    .eq(QaRound::getRole, QaRound.ROLE_USER)
                    .orderByAsc(QaRound::getSeq).last("LIMIT 1"));
            if (r != null && r.getContent() != null) {
                if (provided != null && !provided.isBlank() && !provided.trim().equals(r.getContent())) {
                    throw BizException.badRequest("填入的回答与本人来源会话不一致，请留空由服务端导入或核对文本");
                }
                return r.getContent();
            }
        }
        throw BizException.badRequest("来源会话中没有这道题的作答");
    }

    private CompetencyDto.ComparisonView comparisonView(AnswerComparison r) {
        CompetencyDto.ComparisonView v = new CompetencyDto.ComparisonView();
        v.setId(r.getId());
        v.setUserId(r.getUserId());
        v.setPositionId(r.getPositionId());
        v.setCompetencyCode(r.getCompetencyCode());
        CompetencyDto.CompetencyView comp = competencyViews(r.getPositionId()).stream()
                .filter(c -> c.getCode().equals(r.getCompetencyCode())).findFirst().orElse(null);
        v.setCompetencyName(comp == null ? r.getCompetencyCode() : comp.getName());
        List<String> rubric = rubricOf(r);
        v.setRubricPoints(rubric);
        boolean aOriginal = !AnswerComparison.SOURCE_VARIANT.equals(r.getAnswerASource());
        v.setAnswerA(aOriginal ? r.getFirstAnswer() : r.getVariantAnswer());
        v.setAnswerB(aOriginal ? r.getVariantAnswer() : r.getFirstAnswer());
        v.setCreatedAt(r.getCreatedAt() == null ? "" : r.getCreatedAt().format(TS));
        v.setUpdatedAt(r.getUpdatedAt() == null ? "" : r.getUpdatedAt().format(TS));
        boolean revealed = r.getReviewedAt() != null || (!AnswerComparison.PENDING.equals(r.getVerdict())
                && r.getAnswerASource() == null);
        v.setStatus(revealed ? "REVEALED" : "PENDING");
        v.setVerdict(r.getVerdict() == null ? AnswerComparison.PENDING : r.getVerdict());
        if (!revealed) return v;
        v.setAnswerASource(r.getAnswerASource());
        v.setAnswerBSource(r.getAnswerBSource());
        v.setFirstQuestionId(r.getFirstQuestionId());
        v.setVariantQuestionId(r.getVariantQuestionId());
        Question q1 = r.getFirstQuestionId() == null ? null : questionMapper.selectById(r.getFirstQuestionId());
        Question q2 = r.getVariantQuestionId() == null ? null : questionMapper.selectById(r.getVariantQuestionId());
        v.setFirstStem(q1 == null ? null : q1.getStem());
        v.setVariantStem(q2 == null ? null : q2.getStem());
        v.setFirstAnswer(r.getFirstAnswer());
        v.setVariantAnswer(r.getVariantAnswer());
        v.setExplanation(r.getExplanation());
        v.setReviewerId(r.getReviewerId());
        v.setReviewedAt(r.getReviewedAt() == null ? null : r.getReviewedAt().format(TS));
        v.setFirstSessionId(r.getFirstSessionId());
        v.setVariantSessionId(r.getVariantSessionId());
        v.setMissingPoints(parseStringList(r.getMissingPointsJson()));
        v.setKeptPoints(parseStringList(r.getKeptPointsJson()));
        List<CompetencyDto.PointJudgment> saved = parsePointJudgments(r.getJudgmentsJson());
        v.setPointJudgments(saved);
        List<String> firstHit = new ArrayList<>(), variantHit = new ArrayList<>(), both = new ArrayList<>();
        for (CompetencyDto.PointJudgment p : saved) {
            boolean o = Boolean.TRUE.equals(p.getHitOriginal());
            boolean var = Boolean.TRUE.equals(p.getHitVariant());
            if (o) firstHit.add(p.getPoint());
            if (var) variantHit.add(p.getPoint());
            if (o && var) both.add(p.getPoint());
        }
        v.setFirstHitPoints(firstHit);
        v.setVariantHitPoints(variantHit);
        v.setBothHitPoints(both);
        return v;
    }

    private List<CompetencyDto.PointJudgment> parsePointJudgments(String json) {
        if (json == null || json.isBlank()) return List.of();
        try {
            return objectMapper.readValue(json, new TypeReference<List<CompetencyDto.PointJudgment>>() {});
        } catch (Exception e) {
            return List.of();
        }
    }

    private List<String> rubricOf(AnswerComparison row) {
        List<String> rubric = parseStringList(row.getRubricJson());
        if (!rubric.isEmpty()) return rubric;
        return competencyViews(row.getPositionId()).stream().filter(c -> c.getCode().equals(row.getCompetencyCode()))
                .map(CompetencyDto.CompetencyView::getRubricPoints).findFirst().orElse(DEFAULT_RUBRIC);
    }

    private List<String> normalizeRubric(List<String> raw, boolean allowDefault) {
        List<String> src = raw == null ? List.of() : raw;
        LinkedHashSet<String> out = new LinkedHashSet<>();
        for (String p : src) {
            if (p == null) continue;
            String t = p.trim();
            if (t.isEmpty()) continue;
            if (t.length() > 80) throw BizException.badRequest("评分要点最多 80 字");
            out.add(t);
        }
        if (out.isEmpty()) {
            if (allowDefault) return new ArrayList<>(DEFAULT_RUBRIC);
            throw BizException.badRequest("评分要点不能为空");
        }
        if (out.size() > MAX_RUBRIC_POINTS) throw BizException.badRequest("同一能力最多 " + MAX_RUBRIC_POINTS + " 条评分要点");
        return new ArrayList<>(out);
    }

    private List<String> parseStringList(String json) {
        if (json == null || json.isBlank()) return List.of();
        try {
            List<String> list = objectMapper.readValue(json, new TypeReference<List<String>>() {});
            return list == null ? List.of() : list.stream().filter(Objects::nonNull).map(String::trim).filter(s -> !s.isEmpty()).toList();
        } catch (Exception e) {
            return List.of();
        }
    }

    private List<Long> parseLongList(String json) {
        if (json == null || json.isBlank()) return List.of();
        try {
            List<?> list = objectMapper.readValue(json, List.class);
            return list == null ? List.of() : list.stream().filter(Number.class::isInstance).map(o -> ((Number) o).longValue()).toList();
        } catch (Exception e) {
            return List.of();
        }
    }

    private String fingerprint(List<Long> idsA, List<Long> idsB) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(("A=" + idsA + ";B=" + idsB).getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 8; i++) sb.append(String.format("%02x", digest[i]));
            return sb.toString();
        } catch (Exception e) {
            return Integer.toHexString(Objects.hash(idsA, idsB));
        }
    }

    private void audit(Long userId, String action, String type, Long id, String detail) {
        if (auditService != null) auditService.log(userId, action, type, id, detail);
    }

    private String toJson(Object o) {
        try { return objectMapper.writeValueAsString(o); }
        catch (Exception ex) { return "{}"; }
    }

    private <T> T fromJson(String json, Class<T> type) {
        if (json == null || json.isBlank()) return null;
        try { return objectMapper.readValue(json, type); }
        catch (Exception ex) { return null; }
    }
}
