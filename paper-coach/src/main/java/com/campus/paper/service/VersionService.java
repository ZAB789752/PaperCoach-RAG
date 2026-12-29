package com.campus.paper.service;

import com.campus.paper.dao.WritingDao;
import com.campus.paper.dto.Views;
import com.campus.paper.embedding.EmbeddingClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;

/**
 * 版本管理：快照、差异对比、回滚。
 *
 * version 表保留汇总信息与内容指纹，version_section 保留逐段正文。
 * 差异对比以“句”为粒度做最长公共子序列，输出新增/删除/未变三种行，
 * 回滚只恢复正文与章节结构，不恢复参考文献表（文献是全局共享资源）。
 */
@Service
public class VersionService {

    private static final Logger log = LoggerFactory.getLogger(VersionService.class);
    private static final int MAX_DIFF_LINES = 200;

    private final WritingDao dao;
    private final TextKit textKit;
    private final EmbeddingClient embeddingClient;

    public VersionService(WritingDao dao, TextKit textKit, EmbeddingClient embeddingClient) {
        this.dao = dao;
        this.textKit = textKit;
        this.embeddingClient = embeddingClient;
    }

    @Transactional
    public Views.VersionRow save(long topicId, String summary) {
        return saveAs(topicId,summary,dao.topicStudentId(topicId));
    }

    @Transactional
    public Views.VersionRow saveAs(long topicId,String summary,long actor) {
        dao.lockTopic(topicId);
        List<Views.SectionRow> sections = dao.sections(topicId);
        StringBuilder all = new StringBuilder();
        int words = 0;
        int written = 0;
        for (Views.SectionRow s : sections) {
            words += s.wordCount();
            if (s.content() != null && !s.content().isBlank()) {
                written++;
            }
            all.append(s.heading()).append('\n')
                    .append(s.content() == null ? "" : s.content()).append('\n');
        }
        int refCnt = dao.refs(topicId).size();
        int no = dao.nextVersionNo(topicId);
        String text = summary == null || summary.isBlank() ? "手动保存" : summary.trim();
        dao.insertVersion(topicId, no, words, written, refCnt, sha256(all.toString()), text, actor);
        Long versionId = dao.versionId(topicId, no);
        if (versionId != null) {
            dao.snapshotSections(versionId, sections);
        }
        dao.touchTopic(topicId);
        return new Views.VersionRow(versionId == null ? -1L : versionId, no, words, written, refCnt,
                text, "刚刚");
    }

    public Views.VersionDiff diff(long topicId, int toNo, Integer fromNo) {
        Long toId = dao.versionId(topicId, toNo);
        if (toId == null) {
            throw new IllegalArgumentException("目标版本 v" + toNo + " 不存在");
        }
        int from = fromNo == null ? toNo - 1 : fromNo;
        List<Views.SectionRow> before = from <= 0 || dao.versionId(topicId, from) == null
                ? List.of() : dao.versionSections(dao.versionId(topicId, from));
        List<Views.SectionRow> after = dao.versionSections(toId);

        Map<Long, Views.SectionRow> oldMap = new LinkedHashMap<>();
        for (Views.SectionRow s : before) {
            oldMap.put(s.sectionId(), s);
        }
        Map<Long, Views.SectionRow> newMap = new LinkedHashMap<>();
        for (Views.SectionRow s : after) {
            newMap.put(s.sectionId(), s);
        }

        List<Long> keys = new ArrayList<>(oldMap.keySet());
        for (Long k : newMap.keySet()) {
            if (!oldMap.containsKey(k)) {
                keys.add(k);
            }
        }

        List<Views.SectionDiff> diffs = new ArrayList<>();
        int added = 0;
        int removed = 0;
        int changed = 0;
        for (Long key : keys) {
            Views.SectionRow a = oldMap.get(key);
            Views.SectionRow b = newMap.get(key);
            if (a == null) {
                added++;
                diffs.add(new Views.SectionDiff(key, b.sectionNo(), b.heading(), "added",
                        0, b.wordCount(), tag("ins", sentences(b.content()))));
            } else if (b == null) {
                removed++;
                diffs.add(new Views.SectionDiff(key, a.sectionNo(), a.heading(), "removed",
                        a.wordCount(), 0, tag("del", sentences(a.content()))));
            } else if (!same(a.heading(), b.heading()) || !same(a.content(), b.content())) {
                changed++;
                diffs.add(new Views.SectionDiff(key, b.sectionNo(), b.heading(), "modified",
                        a.wordCount(), b.wordCount(), diffSentences(a.content(), b.content())));
            }
        }
        return new Views.VersionDiff(topicId, from, toNo, added, removed, changed, diffs);
    }

    @Transactional
    public Views.RollbackResult rollback(long topicId, int versionNo,long actor) {
        dao.lockTopic(topicId);
        Long versionId = dao.versionId(topicId, versionNo);
        if (versionId == null) {
            throw new IllegalArgumentException("版本 v" + versionNo + " 不存在");
        }
        List<Views.SectionRow> snapshot = dao.versionSections(versionId);
        if (snapshot.isEmpty()) {
            throw new IllegalArgumentException("该版本没有正文快照，无法回滚");
        }
        Map<Long, Views.SectionRow> current = new LinkedHashMap<>();
        for (Views.SectionRow s : dao.sections(topicId)) {
            current.put(s.sectionId(), s);
        }

        List<Long> ordered = new ArrayList<>();
        int restored = 0;
        for (Views.SectionRow s : snapshot) {
            String content = s.content();
            String text = content == null ? "" : content;
            int wc = textKit.wordCount(text);
            long targetId;
            if (current.containsKey(s.sectionId())) {
                targetId = s.sectionId();
            } else {
                targetId = dao.insertSection(topicId, null, s.sectionNo(), s.heading(),
                        s.level(), s.orderNo(), 2);
            }
            dao.restoreSection(targetId, s.heading(), content, wc,
                    textKit.searchText(s.heading() + " " + text));
            ordered.add(targetId);
            embed(targetId, s.heading(), text);
            restored++;
        }
        for (Views.SectionRow s : current.values()) {
            if (!ordered.contains(s.sectionId())) {
                ordered.add(s.sectionId());
            }
        }
        dao.reorderSections(topicId, ordered);
        Views.VersionRow created = saveAs(topicId, "回滚到 v" + versionNo,actor);
        return new Views.RollbackResult(restored, created.versionNo());
    }

    // ---------------- 差异算法 ----------------

    /** 句级 LCS：中文以句号、分号、问号、叹号、换行断句。 */
    private static List<Views.DiffLine> diffSentences(String before, String after) {
        List<String> x = sentences(before);
        List<String> y = sentences(after);
        int n = x.size();
        int m = y.size();
        if ((long) n * m > 400_000L) {
            List<Views.DiffLine> fallback = new ArrayList<>(tag("del", x));
            fallback.addAll(tag("ins", y));
            return limit(fallback);
        }
        int[][] dp = new int[n + 1][m + 1];
        for (int i = 1; i <= n; i++) {
            for (int j = 1; j <= m; j++) {
                dp[i][j] = x.get(i - 1).equals(y.get(j - 1))
                        ? dp[i - 1][j - 1] + 1
                        : Math.max(dp[i - 1][j], dp[i][j - 1]);
            }
        }
        LinkedList<Views.DiffLine> out = new LinkedList<>();
        int i = n;
        int j = m;
        while (i > 0 && j > 0) {
            if (x.get(i - 1).equals(y.get(j - 1))) {
                out.addFirst(new Views.DiffLine("eq", x.get(i - 1)));
                i--;
                j--;
            } else if (dp[i - 1][j] >= dp[i][j - 1]) {
                out.addFirst(new Views.DiffLine("del", x.get(i - 1)));
                i--;
            } else {
                out.addFirst(new Views.DiffLine("ins", y.get(j - 1)));
                j--;
            }
        }
        while (i-- > 0) {
            out.addFirst(new Views.DiffLine("del", x.get(i)));
        }
        while (j-- > 0) {
            out.addFirst(new Views.DiffLine("ins", y.get(j)));
        }
        return merge(limit(out));
    }

    private static List<Views.DiffLine> merge(List<Views.DiffLine> lines) {
        List<Views.DiffLine> out = new ArrayList<>();
        for (Views.DiffLine line : lines) {
            if (!out.isEmpty() && out.get(out.size() - 1).op().equals(line.op())) {
                Views.DiffLine prev = out.remove(out.size() - 1);
                out.add(new Views.DiffLine(prev.op(), prev.text() + line.text()));
            } else {
                out.add(line);
            }
        }
        return out;
    }

    private static List<Views.DiffLine> tag(String op, List<String> sentences) {
        List<Views.DiffLine> out = new ArrayList<>();
        for (String s : sentences) {
            out.add(new Views.DiffLine(op, s));
        }
        return limit(out);
    }

    private static List<Views.DiffLine> limit(List<Views.DiffLine> lines) {
        if (lines.size() <= MAX_DIFF_LINES) {
            return lines;
        }
        List<Views.DiffLine> out = new ArrayList<>(lines.subList(0, MAX_DIFF_LINES));
        out.add(new Views.DiffLine("more", "……仅显示前 " + MAX_DIFF_LINES + " 行差异"));
        return out;
    }

    private static List<String> sentences(String text) {
        List<String> out = new ArrayList<>();
        if (text == null || text.isBlank()) {
            return out;
        }
        int start = 0;
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (ch == '。' || ch == '！' || ch == '？' || ch == '；' || ch == '!'
                    || ch == '?' || ch == ';' || ch == '\n') {
                String s = text.substring(start, i + 1).trim();
                if (!s.isEmpty()) {
                    out.add(s);
                }
                start = i + 1;
            }
        }
        String rest = text.substring(start).trim();
        if (!rest.isEmpty()) {
            out.add(rest);
        }
        return out;
    }

    private static boolean same(String a, String b) {
        return a == null ? b == null : a.equals(b);
    }

    private void embed(long sectionId, String heading, String text) {
        if (text == null || text.isBlank()) {
            return;
        }
        try {
            float[] vec = embeddingClient.embed(heading + "\n" + text);
            dao.upsertEmbedding(sectionId, "bge-m3", textKit.vectorLiteral(vec));
        } catch (RuntimeException e) {
            log.warn("回滚时向量重建失败 sectionId={}: {}", sectionId, e.getMessage());
        }
    }

    private static String sha256(String s) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] d = md.digest(s.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : d) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException("摘要计算失败", e);
        }
    }
}

