package com.campus.paper.dto;

import java.util.List;

/**
 * 前后端交互用的视图对象，统一放在一个类里避免文件过多。
 */
public final class Views {

    private Views() {
    }

    public record TopicCard(long topicId, String title, String student, String studentNo,
                            String field, String advisor, int targetWords, int status,
                            int words, int sectionCount, int refCount,
                            Double dupRate, String updatedAt) {
    }

    public record SectionRow(long sectionId, Long parentId, String sectionNo, String heading,
                             int level, String content, int wordCount, int orderNo, int sectionType,
                             Long ownerId, String ownerName, long revision) {
    }

    public record RefRow(long refId, int refNo, String refType, String authors, String title,
                         String source, Integer pubYear, String volume, String pages,
                         String rawText, int formatOk, String doi, String url, int isForeign) {
    }

    public record CitationRow(long citationId, long sectionId, String sectionNo, int refNo,
                              String marker, String contextText, int verifyStatus,
                              Double similarity, String issue, String refTitle) {
    }

    /**
     * 块级匹配结果，含分项评分。
     *
     * similarity 是 bge-m3 向量分，只作参考；
     * total 才是判定用的综合分：有技术实体时按“句式 0.35 / 实体 0.45 / 字符 0.20”加权，
     * 没有技术实体时退回向量分（这类句子靠语义判断）。
     * verdict = paraphrase（可改写）/ template（只是句式撞车，实体不同）。
     */
    public record SentencePair(int mineIndex, int otherIndex, double similarity,
                               boolean hasEntity, double skeletonSim, double entitySim,
                               double charSim, double total, String verdict,
                               List<String> sharedEntities, List<String> mineOnlyEntities,
                               List<String> otherOnlyEntities) {
    }

    /**
     * 句组：从第 start 块到第 end 块属于同一句，similarity 为该句与对方最接近一句的相似度。
     * 块级相似度只说明“这两个分句沾边”，句级相似度才说明“这一整句意思对得上”，
     * 两者同时达标才标黄，避免把同领域但不相干的短句误判成改写。
     */
    public record ClauseGroup(int start, int end, double similarity) {
    }

    /** 来源匹配到的本篇计数单元范围，首尾从 1 起，均含在内。 */
    public record MatchSpan(int first,int last,String excerpt) {}

    public record Evidence(int words, String citation, boolean vectorAvailable, double bm25,
                           String terms, String reason, int keywordRank, int vectorRank,
                           String sourceText, String targetText, List<MatchSpan> spans) {}

    public record DupHitRow(long sectionId, String sectionNo, String heading,
                            long matchedSectionId, String matchedTopic, String matchedSectionNo,
                            String matchedHeading, double similarity, int riskLevel, String snippet,
                            String sectionText, String matchedSectionText,
                            List<SentencePair> sentencePairs,
                            List<ClauseGroup> clauseGroups, Evidence evidence) {
    }

    public record DupReport(long checkId, long topicId, int strategy, double thresholdHigh,
                            double thresholdLow, int sectionCount, int hitCount, int dupWords,
                            double dupRate, double maxSimilarity, long costMs,
                            boolean sentenceAware,
                            List<DupHitRow> hits, String modeNote) {
    }

    public record IssueRow(String ruleCode, int severity, String message,
                           Long sectionId, String sectionNo) {
    }

    public record VersionRow(long versionId, int versionNo, int wordCount, int sectionCount,
                             int refCount, String changeSummary, String createdAt) {
    }

    public record MilestoneRow(long milestoneId, String name, String dueDate, int status,
                               String remark, String finishedAt) {
    }

    public record WritingLogRow(String logDate, int wordsAdded, int minutes) {
    }

    public record CitationReport(long topicId, int markerCount, int validCount, int suspectCount,
                                 int invalidCount, int uncitedCount, double threshold,
                                 List<CitationRow> citations, List<RefRow> uncitedRefs) {
    }

    public record AiFinding(long topicId, int score, List<String> missing, List<String> logic,
                            List<String> suggestions, String model, long costMs) {
    }

    public record PolishItem(String original, String rewritten, String reason) {
    }

    public record AiPolish(long sectionId, String sectionNo, String heading,
                           List<PolishItem> items, String model, long costMs) {
    }

    public record AiVerdict(long citationId, String sectionNo, int refNo,
                            String verdict, String reason) {
    }

    public record AiCitationReview(long topicId, int checked, List<AiVerdict> items,
                                   String model, long costMs) {
    }

    public record AiSuggestionRow(long id, String sectionNo, String kind, String model,
                                  String content, int status, String createdAt) {
    }

    // ---------------- 提纲 ----------------

    public record OutlineNode(long nodeId, Long parentId, String nodeNo, String title, int level,
                              int orderNo, String note, Long sectionId,
                              List<OutlineNode> children) {
    }

    public record OutlineApply(int created, int updated, int total) {
    }

    public record OutlineVersion(int versionNo, String content) {
    }

    // ---------------- 协作 ----------------

    public record FeedbackRow(long feedbackId, Long sectionId, String sectionNo, String heading,
                              Long teacherId, String teacher, String content, int severity,
                              int status, String createdAt) {
    }

    public record CommentRow(long commentId, long sectionId, String sectionNo, String heading,
                             Long userId, String user, String content, int resolved,
                             String createdAt) {
    }

    public record MemberRow(long userId, String name, String studentNo, int role) {
    }

    public record MemberLoad(long userId, String name, int sections, int words) {
    }

    // ---------------- 版本 ----------------

    public record DiffLine(String op, String text) {
    }

    public record SectionDiff(long sectionId, String sectionNo, String heading, String changeType,
                              int oldWords, int newWords, List<DiffLine> lines) {
    }

    public record VersionDiff(long topicId, int fromVersion, int toVersion,
                              int addedSections, int removedSections, int changedSections,
                              List<SectionDiff> sections) {
    }

    public record RollbackResult(int restored, int createdVersion) {
    }

    // ---------------- 写作画像 ----------------

    public record ChangeStat(String label, int versions, int words) {
    }

    public record Profile(long topicId, int words, int targetWords, int sectionsWritten,
                          int sectionsTotal, int versions, int feedbackTotal, int feedbackDone,
                          double feedbackRate, int comments, int commentsResolved,
                          int aiTotal, int aiAdopted, int milestonesDone, int milestonesTotal,
                          List<WritingLogRow> logs, List<ChangeStat> changes,
                          List<MemberLoad> members, List<FeedbackRow> pendingFeedback) {
    }

    public record TopicDetail(long topicId, String title, String student, String studentNo,
                              String field, String advisor, String courseName,
                              int targetWords, int status, String outline,
                              int words, int sectionCount, int refCount,
                              List<SectionRow> sections, List<RefRow> references,
                              List<CitationRow> citations, List<VersionRow> versions,
                              List<MilestoneRow> milestones, List<WritingLogRow> writingLogs,
                              DupReport latestCheck, FormatTemplate template) {
    }

    /**
     * 学校格式模板参数。检查与导出共用同一份配置，
     * 避免出现“检查说符合、导出却不同”的两套标准。
     */
    public record FormatTemplate(double lineSpacing, int bodyFontSize, boolean pageNumber,
                                 double marginTop, double marginLeft) {
        public static final FormatTemplate DEFAULT =
                new FormatTemplate(1.5, 12, true, 2.54, 3.17);
    }

    /** 前端提交的模板参数，允许只改其中几项，缺省项沿用旧值。 */
    public record TemplateForm(Double lineSpacing, Integer bodyFontSize, Boolean pageNumber,
                               Double marginTop, Double marginLeft) {
    }

    /** 选题新增/修改表单。 */
    public record TopicForm(Long studentId, String title, String field, String courseName,
                            String advisor, Integer targetWords, Integer status) {
    }
}
