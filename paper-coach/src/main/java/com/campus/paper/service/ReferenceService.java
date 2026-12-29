package com.campus.paper.service;

import com.campus.paper.dao.WritingDao;
import com.campus.paper.dto.Views;
import com.campus.paper.embedding.EmbeddingClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 参考文献管理：条目增删改、GB/T 7714-2015 著录格式化、按正文引用顺序重排编号。
 *
 * 编号是引用校验的桥梁：正文写 [3]，citation 表存 ref_no=3，
 * 因此删除文献后引用会变成“编号不存在”，需要重新执行引用校验；
 * 重排编号则在同一个事务里同步更新 citation.ref_no，避免正文与列表脱节。
 */
@Service
public class ReferenceService {

    private static final Logger log = LoggerFactory.getLogger(ReferenceService.class);
    private static final String MODEL = "bge-m3";
    private static final Pattern MARKER = Pattern.compile("\\[(\\d+)]");

    private final WritingDao dao;
    private final EmbeddingClient embeddingClient;
    private final TextKit textKit;
    private final CitationService citationService;

    public ReferenceService(WritingDao dao, EmbeddingClient embeddingClient, TextKit textKit,
                            CitationService citationService) {
        this.dao = dao;
        this.embeddingClient = embeddingClient;
        this.textKit = textKit;
        this.citationService = citationService;
    }

    public record RefInput(String refType, String authors, String title, String source,
                           Integer pubYear, String volume, String pages, String doi, String url,
                           String rawText, Integer isForeign) {
    }

    public List<Views.RefRow> list(long topicId) {
        return dao.refs(topicId);
    }

    @Transactional
    public Views.RefRow create(long topicId, RefInput in) {
        Input v = validate(in);
        int no = dao.maxRefNo(topicId) + 1;
        String raw = v.rawText == null || v.rawText.isBlank()
                ? format(v) : v.rawText.trim();
        long id = dao.insertRef(topicId, no, v.type, v.authors, v.title, v.source, v.year,
                v.volume, v.pages, v.doi, v.url, raw, v.foreign);
        embed(id, v);
        dao.advanceTopicStatus(topicId, 2);
        dao.touchTopic(topicId);
        return dao.ref(id);
    }

    @Transactional
    public Views.RefRow update(long refId, RefInput in) {
        Long topicId = dao.refTopicId(refId);
        if (topicId == null) {
            throw new IllegalArgumentException("文献不存在");
        }
        Input v = validate(in);
        String raw = v.rawText == null || v.rawText.isBlank() ? format(v) : v.rawText.trim();
        dao.updateRef(refId, v.type, v.authors, v.title, v.source, v.year, v.volume, v.pages,
                v.doi, v.url, raw, v.foreign);
        embed(refId, v);
        dao.touchTopic(topicId);
        return dao.ref(refId);
    }

    @Transactional
    public void delete(long refId) {
        Long topicId = dao.refTopicId(refId);
        if (topicId == null) {
            return;
        }
        dao.deleteRef(refId);
        dao.touchTopic(topicId);
    }

    /** 按字段重新生成全部著录串，供“一键格式化”使用。 */
    @Transactional
    public int formatAll(long topicId) {
        int count = 0;
        for (Views.RefRow r : dao.refs(topicId)) {
            String raw = format(new Input(r.refType(), r.authors(), r.title(), r.source(),
                    r.pubYear(), r.volume(), r.pages(), r.doi(), r.url(), null, r.isForeign()));
            dao.updateRefRaw(r.refId(), raw);
            count++;
        }
        dao.touchTopic(topicId);
        return count;
    }

    /**
     * 按正文首次引用位置重排 [1]..[n]，未引用文献排在最后（保留原相对顺序）。
     * 正文中的 [n] 标记同步改写，最后重新解析引用表，
     * 避免“文献表换了编号、正文还指向旧编号”的错位。
     */
    @Transactional
    public int renumber(long topicId) {
        List<Views.RefRow> refs = dao.refs(topicId);
        if (refs.isEmpty()) {
            return 0;
        }
        // 先按当前正文刷新引用位置，避免依据过期偏移排序。
        citationService.reparse(topicId);
        Map<Long, Integer> oldNo = new HashMap<>();
        for (Views.RefRow r : refs) {
            oldNo.put(r.refId(), r.refNo());
        }
        List<Long> ordered = dao.refIdsOrderedByCitation(topicId);
        Map<Integer, Integer> newNoByOld = new HashMap<>();
        Map<Long, Integer> newNoById = new HashMap<>();
        int seq = 1;
        for (Long refId : ordered) {
            Integer old = oldNo.get(refId);
            if (old != null) {
                newNoByOld.put(old, seq);
            }
            newNoById.put(refId, seq);
            seq++;
        }

        for (Views.SectionRow s : dao.sections(topicId)) {
            String content = s.content();
            if (content == null || content.indexOf('[') < 0) {
                continue;
            }
            String rewritten = MARKER.matcher(content).replaceAll(m -> {
                int old = Integer.parseInt(m.group(1));
                Integer n = newNoByOld.get(old);
                return n == null ? m.group() : "[" + n + "]";
            });
            if (!rewritten.equals(content)) {
                dao.updateSection(s.sectionId(), rewritten, textKit.wordCount(rewritten),
                        textKit.searchText(s.heading() + " " + rewritten),s.revision());
            }
        }

        dao.shiftRefNos(topicId, 1000);
        for (Long refId : ordered) {
            Integer n = newNoById.get(refId);
            if (n != null) {
                dao.setRefNo(refId, n);
            }
        }
        // 正文标记已经改写，重新解析引用表，保证 ref_no 与正文一致。
        citationService.verify(topicId);
        dao.touchTopic(topicId);
        return ordered.size();
    }

    // ---------------- GB/T 7714-2015 ----------------

    public static String format(String type, String authors, String title, String source,
                                Integer year, String volume, String pages, String url) {
        return format(new Input(type, authors, title, source, year, volume, pages, null, url,
                null, 0));
    }

    private static String format(Input v) {
        String a = nz(v.authors);
        String t = nz(v.title);
        String s = nz(v.source);
        String y = v.year == null ? "" : String.valueOf(v.year);
        String vol = nz(v.volume);
        String pg = nz(v.pages);
        String head = a.isEmpty() ? t : a + ". " + t;
        String tailYear = y.isEmpty() ? "" : ", " + y;
        return switch (v.type) {
            case "M" -> head + "[M]. "
                    + (vol.isEmpty() ? "" : vol + ". ")
                    + s + tailYear + (pg.isEmpty() ? "" : ": " + pg) + ".";
            case "J" -> head + "[J]. " + s + tailYear
                    + (vol.isEmpty() ? "" : ", " + vol) + (pg.isEmpty() ? "" : ": " + pg) + ".";
            case "C" -> head + "[C]//" + s + "." + (y.isEmpty() ? "" : " " + y)
                    + (pg.isEmpty() ? "" : ": " + pg) + ".";
            case "D" -> head + "[D]. " + s + tailYear + ".";
            case "P" -> head + "[P]. " + (y.isEmpty() ? "" : y + ".");
            case "W" -> head + "[W/OL]. " + s + tailYear + "."
                    + (nz(v.url).isEmpty() ? "" : " " + v.url + ".");
            default -> head + "[" + v.type + "]. " + s + tailYear + ".";
        };
    }

    // ---------------- 内部 ----------------

    private record Input(String type, String authors, String title, String source, Integer year,
                         String volume, String pages, String doi, String url, String rawText,
                         int foreign) {
    }

    private Input validate(RefInput in) {
        if (in == null) {
            throw new IllegalArgumentException("缺少文献信息");
        }
        String type = in.refType() == null ? "J" : in.refType().trim().toUpperCase();
        if (!List.of("M", "J", "C", "D", "W", "P").contains(type)) {
            throw new IllegalArgumentException("文献类型只能是 M/J/C/D/W/P");
        }
        String authors = clean(in.authors(), 200, "作者");
        String title = clean(in.title(), 300, "题名");
        String source = clean(in.source(), 200, "来源");
        if (in.pubYear() != null && (in.pubYear() < 1500 || in.pubYear() > 2100)) {
            throw new IllegalArgumentException("出版年不合理");
        }
        return new Input(type, authors, title, source, in.pubYear(),
                clip(in.volume(), 30), clip(in.pages(), 40), clip(in.doi(), 100),
                clip(in.url(), 300), in.rawText(), in.isForeign() == null ? 0 : in.isForeign());
    }

    private static String clean(String s, int max, String label) {
        String v = s == null ? "" : s.trim();
        if (v.isEmpty()) {
            throw new IllegalArgumentException(label + "不能为空");
        }
        return clip(v, max);
    }

    private static String clip(String s, int max) {
        if (s == null) {
            return null;
        }
        String v = s.trim();
        if (v.isEmpty()) {
            return null;
        }
        return v.length() > max ? v.substring(0, max) : v;
    }

    private static String nz(String s) {
        return s == null ? "" : s.trim();
    }

    /** 题录向量用于引用语义核验；模型服务异常不影响条目保存。 */
    private void embed(long refId, Input v) {
        String text = (nz(v.title) + " " + nz(v.source)).trim();
        if (text.isEmpty()) {
            return;
        }
        try {
            float[] vec = embeddingClient.embed(text);
            dao.upsertRefEmbedding(refId, MODEL, textKit.vectorLiteral(vec));
        } catch (RuntimeException e) {
            log.warn("文献向量生成失败 refId={}: {}", refId, e.getMessage());
        }
    }
}
