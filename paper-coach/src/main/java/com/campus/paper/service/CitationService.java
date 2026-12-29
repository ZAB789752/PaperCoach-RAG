package com.campus.paper.service;

import com.campus.paper.dao.WritingDao;
import com.campus.paper.dto.Views;
import com.campus.paper.embedding.EmbeddingClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 引用智能校验。
 *
 * 规则一：编号有效性——正文 [n] 在参考文献表中是否存在；
 * 规则二：语义一致性——引用句向量与文献题录向量的余弦相似度是否达标；
 * 规则三：引用覆盖——参考文献是否在正文中被引用（反向核对）。
 *
 * 每次校验都会按正文重新解析引用标记，避免手工改动后引用表与正文脱节。
 */
@Service
public class CitationService {

    private static final Pattern MARKER = Pattern.compile("\\[(\\d+)]");
    /** 中文段落常以逗号串联多个分句，这里把逗号也视为上下文边界，避免整段稀释语义。 */
    private static final String SENTENCE_END = "。；！？!?;，,";

    private final WritingDao dao;
    private final EmbeddingClient embeddingClient;
    private final TextKit textKit;
    private final double threshold;

    public CitationService(WritingDao dao, EmbeddingClient embeddingClient, TextKit textKit,
                           @Value("${check.citation.threshold:0.35}") double threshold) {
        this.dao = dao;
        this.embeddingClient = embeddingClient;
        this.textKit = textKit;
        this.threshold = threshold;
    }

    public Views.CitationReport verify(long topicId) {
        Map<Integer, Long> refIds = dao.refIds(topicId);
        Map<Integer, float[]> refVectors = dao.refEmbeddings(topicId);

        reparse(topicId);

        List<Views.CitationRow> rows = dao.citations(topicId);
        for (Views.CitationRow row : rows) {
            if (!refIds.containsKey(row.refNo())) {
                dao.updateCitation(row.citationId(), 3, null,
                        "参考文献表中不存在编号 [" + row.refNo() + "]");
                continue;
            }
            float[] rv = refVectors.get(row.refNo());
            if (rv == null) {
                dao.updateCitation(row.citationId(), 2, null, "该文献缺少向量，无法做语义核验");
                continue;
            }
            float[] cv = embeddingClient.embed(row.contextText());
            double sim = textKit.cosine(cv, rv);
            boolean ok = sim >= threshold;
            String issue = ok ? null
                    : String.format("引用句与文献主题相似度 %.3f，低于阈值 %.2f，请核对是否文不对题",
                    sim, threshold);
            dao.updateCitation(row.citationId(), ok ? 1 : 2, Math.round(sim * 10000) / 10000.0, issue);
        }

        List<Views.CitationRow> updated = dao.citations(topicId);
        Set<Integer> cited = new HashSet<>();
        int valid = 0;
        int suspect = 0;
        int invalid = 0;
        for (Views.CitationRow r : updated) {
            cited.add(r.refNo());
            switch (r.verifyStatus()) {
                case 1 -> valid++;
                case 2 -> suspect++;
                case 3 -> invalid++;
                default -> {
                }
            }
        }
        List<Views.RefRow> uncited = new ArrayList<>();
        for (Views.RefRow ref : dao.refs(topicId)) {
            if (!cited.contains(ref.refNo())) {
                uncited.add(ref);
            }
        }
        dao.touchTopic(topicId);
        return new Views.CitationReport(topicId, updated.size(), valid, suspect, invalid,
                uncited.size(), threshold, updated, uncited);
    }

    /**
     * 只按正文重新解析引用标记，不做语义核验。
     * 编号重排前先刷新 citation 中的段落与偏移，否则重排依据的是旧位置。
     */
    public void reparse(long topicId) {
        Map<Integer, Long> refIds = dao.refIds(topicId);
        dao.deleteCitations(topicId);
        for (Views.SectionRow s : dao.sections(topicId)) {
            String content = s.content();
            if (content == null || content.isBlank()) {
                continue;
            }
            Matcher m = MARKER.matcher(content);
            while (m.find()) {
                int refNo = Integer.parseInt(m.group(1));
                dao.insertCitation(topicId, new WritingDao.ParsedCitation(
                        s.sectionId(), refNo, m.group(), sentenceAt(content, m.start()),
                        m.start(), refIds.get(refNo)));
            }
        }
    }

    /** 取标记所在的整句，作为语义核验的上下文。 */
    private static String sentenceAt(String content, int index) {
        int start = 0;
        for (int i = index - 1; i >= 0; i--) {
            if (SENTENCE_END.indexOf(content.charAt(i)) >= 0) {
                start = i + 1;
                break;
            }
        }
        int end = content.length();
        for (int i = index; i < content.length(); i++) {
            if (SENTENCE_END.indexOf(content.charAt(i)) >= 0) {
                end = i + 1;
                break;
            }
        }
        return content.substring(start, end).trim();
    }
}
