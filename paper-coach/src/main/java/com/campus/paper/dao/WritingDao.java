package com.campus.paper.dao;

import com.campus.paper.dto.Views;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 写作数据的统一访问层。所有 SQL 集中在此，业务层只做规则与融合。
 */
@Repository
public class WritingDao {

    public record TopicMeta(long topicId, String title, String student, String studentNo,
                            String field, String advisor, String courseName,
                            int targetWords, int status, String outline) {
    }

    public record Candidate(long sectionId, long topicId, String topicTitle, String sectionNo,
                            String heading, String content, Double similarity, double bm25, String terms) {
    }

    public record ParsedCitation(long sectionId, int refNo, String marker, String context,
                                 int charOffset, Long refId) {
    }

    private static final ObjectMapper JSON = new ObjectMapper();

    private final JdbcTemplate jdbc;

    public WritingDao(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    private static final RowMapper<Views.SectionRow> SECTION = (rs, i) -> new Views.SectionRow(
            rs.getLong("section_id"),
            (Long) rs.getObject("parent_id"),
            rs.getString("section_no"),
            rs.getString("heading"),
            rs.getInt("level"),
            rs.getString("content"),
            rs.getInt("word_count"),
            rs.getInt("order_no"),
            rs.getInt("section_type"),
            (Long) rs.getObject("owner_id"),
            rs.getString("owner_name"), rs.getLong("revision"));

    private static final RowMapper<Views.RefRow> REF = (rs, i) -> new Views.RefRow(
            rs.getLong("ref_id"),
            rs.getInt("ref_no"),
            rs.getString("ref_type"),
            rs.getString("authors"),
            rs.getString("title"),
            rs.getString("source"),
            (Integer) rs.getObject("pub_year"),
            rs.getString("volume"),
            rs.getString("pages"),
            rs.getString("raw_text"),
            rs.getInt("format_ok"),
            rs.getString("doi"),
            rs.getString("url"),
            rs.getInt("is_foreign"));

    private static final RowMapper<Candidate> CANDIDATE = (rs, i) -> new Candidate(
            rs.getLong("section_id"),
            rs.getLong("topic_id"),
            rs.getString("topic_title"),
            rs.getString("section_no"),
            rs.getString("heading"),
            rs.getString("content"),
            rs.getObject("sim")==null ? null : rs.getDouble("sim"), rs.getDouble("bm25"),rs.getString("terms"));

    // ---------------- 选题 ----------------

    public List<Views.TopicCard> topics() {
        String sql = """
                SELECT t.topic_id, t.title, u.name, u.student_no, t.field, t.advisor,
                       t.target_words, t.status,
                       COALESCE((SELECT SUM(s.word_count) FROM section s
                                  WHERE s.topic_id = t.topic_id), 0) AS words,
                       COALESCE((SELECT COUNT(*) FROM section s
                                  WHERE s.topic_id = t.topic_id AND s.content IS NOT NULL), 0) AS sec_cnt,
                       COALESCE((SELECT COUNT(*) FROM reference r WHERE r.topic_id = t.topic_id), 0) AS ref_cnt,
                       (SELECT dc.dup_rate FROM dup_check dc
                         WHERE dc.topic_id = t.topic_id ORDER BY dc.check_id DESC LIMIT 1) AS dup_rate,
                       to_char(t.updated_at, 'YYYY-MM-DD HH24:MI') AS upd
                  FROM topic t
                  JOIN sys_user u ON u.user_id = t.student_id
                 ORDER BY t.topic_id
                """;
        return jdbc.query(sql, (rs, i) -> new Views.TopicCard(
                rs.getLong("topic_id"),
                rs.getString("title"),
                rs.getString("name"),
                rs.getString("student_no"),
                rs.getString("field"),
                rs.getString("advisor"),
                rs.getInt("target_words"),
                rs.getInt("status"),
                rs.getInt("words"),
                rs.getInt("sec_cnt"),
                rs.getInt("ref_cnt"),
                (Double) numberOrNull(rs.getObject("dup_rate")),
                rs.getString("upd")));
    }

    public TopicMeta topic(long topicId) {
        String sql = """
                SELECT t.topic_id, t.title, u.name, u.student_no, t.field, t.advisor,
                       t.course_name, t.target_words, t.status
                  FROM topic t
                  JOIN sys_user u ON u.user_id = t.student_id
                 WHERE t.topic_id = ?
                """;
        TopicMeta meta = jdbc.queryForObject(sql, (rs, i) -> new TopicMeta(
                rs.getLong("topic_id"),
                rs.getString("title"),
                rs.getString("name"),
                rs.getString("student_no"),
                rs.getString("field"),
                rs.getString("advisor"),
                rs.getString("course_name"),
                rs.getInt("target_words"),
                rs.getInt("status"),
                null), topicId);

        String outline = jdbc.query("SELECT content FROM outline WHERE topic_id = ? ORDER BY version_no DESC LIMIT 1",
                (rs, i) -> rs.getString(1), topicId).stream().findFirst().orElse("");
        return new TopicMeta(meta.topicId(), meta.title(), meta.student(), meta.studentNo(),
                meta.field(), meta.advisor(), meta.courseName(), meta.targetWords(),
                meta.status(), outline);
    }

    public void touchTopic(long topicId) {
        jdbc.update("UPDATE topic SET updated_at = current_timestamp WHERE topic_id = ?", topicId);
    }

    /** 只前进不后退地推进选题状态（0选题 1大纲 2写作 3查重 4定稿）。 */
    public void advanceTopicStatus(long topicId, int status) {
        jdbc.update("UPDATE topic SET status = GREATEST(status, ?) WHERE topic_id = ?",
                (short) status, topicId);
    }

    public long insertTopic(long studentId, String title, String field, String courseName,
                            String advisor, int targetWords, int status) {
        Long id = jdbc.queryForObject("""
                INSERT INTO topic (student_id, title, field, course_name, advisor, target_words, status)
                VALUES (?, ?, ?, ?, ?, ?, ?) RETURNING topic_id
                """, Long.class, studentId, title, field, courseName, advisor, targetWords,
                (short) status);
        return id == null ? 0L : id;
    }

    public void updateTopic(long topicId, long studentId, String title, String field,
                            String courseName, String advisor, int targetWords, int status) {
        jdbc.update("""
                UPDATE topic SET student_id = ?, title = ?, field = ?, course_name = ?,
                       advisor = ?, target_words = ?, status = ?, updated_at = current_timestamp
                 WHERE topic_id = ?
                """, studentId, title, field, courseName, advisor, targetWords,
                (short) status, topicId);
    }

    public void deleteTopic(long topicId) {
        jdbc.update("DELETE FROM topic WHERE topic_id = ?", topicId);
    }

    public String formatTemplate(long topicId) {
        List<String> rows = jdbc.query("SELECT format_template FROM topic WHERE topic_id = ?",
                (rs, i) -> rs.getString(1), topicId);
        // 列值可能为 NULL，不能直接 findFirst()，否则 Optional.of(null) 会抛 NPE
        return rows.isEmpty() ? null : rows.get(0);
    }

    public void updateFormatTemplate(long topicId, String json) {
        jdbc.update("""
                UPDATE topic SET format_template = ?, updated_at = current_timestamp
                 WHERE topic_id = ?
                """, json, topicId);
    }

    public void insertMilestone(long topicId, String name, java.time.LocalDate dueDate) {
        jdbc.update("INSERT INTO milestone (topic_id, name, due_date) VALUES (?, ?, ?)",
                topicId, name, java.sql.Date.valueOf(dueDate));
    }

    // ---------------- 章节 ----------------

    public List<Views.SectionRow> sections(long topicId) {
        return jdbc.query("""
                SELECT s.section_id, s.parent_id, s.section_no, s.heading, s.level, s.content,
                       s.word_count, s.order_no, s.section_type, s.owner_id, u.name AS owner_name, s.revision
                  FROM section s
                  LEFT JOIN sys_user u ON u.user_id = s.owner_id
                 WHERE s.topic_id = ? ORDER BY s.order_no
                """, SECTION, topicId);
    }

    public Views.SectionRow section(long sectionId) {
        return jdbc.queryForObject("""
                SELECT s.section_id, s.parent_id, s.section_no, s.heading, s.level, s.content,
                       s.word_count, s.order_no, s.section_type, s.owner_id, u.name AS owner_name, s.revision
                  FROM section s
                  LEFT JOIN sys_user u ON u.user_id = s.owner_id
                 WHERE s.section_id = ?
                """, SECTION, sectionId);
    }

    public long topicStudentId(long id) {
        return jdbc.queryForObject("SELECT student_id FROM topic WHERE topic_id=?",Long.class,id);
    }

    public long topicIdOfSection(long sectionId) {
        Long id = jdbc.queryForObject("SELECT topic_id FROM section WHERE section_id = ?",
                Long.class, sectionId);
        return id == null ? -1L : id;
    }

    public void updateSection(long sectionId, String content, int wordCount, String searchText, long revision) {
        int written=jdbc.update("""
                UPDATE section SET content=?, word_count=?, search_text=?, revision=revision+1,
                       updated_at=current_timestamp WHERE section_id=? AND revision=?
                """,content,wordCount,searchText,sectionId,revision);
        if(written!=1) throw new org.springframework.dao.OptimisticLockingFailureException("正文已被其他窗口修改，请保留草稿，刷新后合并");
        invalidateVector(sectionId);
        refreshTerms(sectionId,searchText);
    }

    public void invalidateVector(long id) {
        jdbc.update("DELETE FROM section_embedding WHERE section_id=?",id);
    }

    /**
     * 同步段落词项倒排明细，作为自建 BM25 的 tf 来源。
     *
     * search_text 已经是二元切分后的空格分隔词串，这里直接按空格统计词频，
     * 保证倒排明细与 GIN 全文索引使用完全相同的切分口径，不会出现两套分词结果。
     */
    public void refreshTerms(long sectionId, String searchText) {
        jdbc.update("UPDATE section SET term_count=? WHERE section_id=?",
                searchText==null || searchText.isBlank() ? 0 : searchText.trim().split("\\s+").length,sectionId);
        jdbc.update("DELETE FROM section_term WHERE section_id = ?", sectionId);
        if (searchText == null || searchText.isBlank()) {
            return;
        }
        Map<String, Integer> tf = new HashMap<>();
        for (String t : searchText.trim().split("\\s+")) {
            if (!t.isEmpty()) {
                tf.merge(t, 1, Integer::sum);
            }
        }
        if (tf.isEmpty()) {
            return;
        }
        List<Object[]> batch = new ArrayList<>(tf.size());
        for (Map.Entry<String, Integer> e : tf.entrySet()) {
            batch.add(new Object[]{sectionId, e.getKey(), e.getValue()});
        }
        jdbc.batchUpdate("INSERT INTO section_term (section_id, term, tf) VALUES (?, ?, ?)", batch);
    }

    /** 全量重建词项明细：历史数据回填，供 BM25 首次上线使用。返回 [段落数, 词项行数]。 */
    @org.springframework.transaction.annotation.Transactional
    public int[] rebuildAllTerms() {
        var kit=new com.campus.paper.service.TextKit();
        var rows=jdbc.query("SELECT section_id,heading,content FROM section ORDER BY section_id FOR UPDATE",
                (rs,i)->new Object[]{rs.getLong(1),kit.searchText(rs.getString(2)+" "+java.util.Objects.toString(rs.getString(3),"")),kit.wordCount(rs.getString(3))});
        for(Object[] r:rows) {
            jdbc.update("UPDATE section SET search_text=?,word_count=? WHERE section_id=?",r[1],r[2],r[0]);
            refreshTerms((Long)r[0],(String)r[1]);
        }
        Integer total = jdbc.queryForObject("SELECT COUNT(*) FROM section_term", Integer.class);
        return new int[]{rows.size(), total == null ? 0 : total};
    }

    public Map<Long, float[]> embeddings(long topicId) {
        Map<Long, float[]> map = new HashMap<>();
        jdbc.query("""
                SELECT e.section_id, e.embedding::text AS vec
                  FROM section_embedding e
                  JOIN section s ON s.section_id = e.section_id
                 WHERE s.topic_id = ?
                """, rs -> {
            map.put(rs.getLong("section_id"), parse(rs.getString("vec")));
        }, topicId);
        return map;
    }

    private static float[] parse(String s) {
        String body = s.trim();
        body = body.substring(1, body.length() - 1);
        String[] parts = body.split(",");
        float[] v = new float[parts.length];
        for (int i = 0; i < parts.length; i++) {
            v[i] = Float.parseFloat(parts[i].trim());
        }
        return v;
    }

    public void upsertEmbedding(long sectionId, String model, String literal) {
        int updated = jdbc.update("""
                UPDATE section_embedding SET embedding = CAST(? AS vector), model_name = ?,
                                             updated_at = current_timestamp
                 WHERE section_id = ?
                """, literal, model, sectionId);
        if (updated == 0) {
            jdbc.update("""
                    INSERT INTO section_embedding (section_id, model_name, dim, embedding)
                    VALUES (?, ?, 1024, CAST(? AS vector))
                    """, sectionId, model, literal);
        }
    }

    // ---------------- 召回 ----------------

    public List<Candidate> vectorTop(long topicId, String vectorLiteral, int limit) {
        String sql = """
                SELECT s.section_id, s.topic_id, t.title AS topic_title, s.section_no,
                       s.heading, s.content,
                       1 - POWER((e.embedding <-> CAST(? AS vector)), 2) / 2 AS sim, 0 AS bm25, CAST(\'\' AS text) AS terms
                  FROM section_embedding e
                  JOIN section s ON s.section_id = e.section_id
                  JOIN topic t   ON t.topic_id = s.topic_id
                 WHERE s.topic_id <> ? AND s.word_count>=10
                 ORDER BY e.embedding <-> CAST(? AS vector)
                 LIMIT ?
                """;
        return jdbc.query(sql, CANDIDATE, vectorLiteral, topicId, vectorLiteral, limit);
    }

    /** 按词项索引建立候选。统计域为有正文且已分词的全库章节，仅返回其他选题。完全相同的正文只保留最高分代表，最后聚合展示词。 */
    public static final String KEYWORD_SQL = """
        WITH stats AS (
            SELECT count(*)::float8 AS n, avg(term_count::float8) AS avgdl
            FROM section WHERE term_count>0 AND word_count>=10
        ), query_terms AS (
            SELECT DISTINCT unnest(string_to_array(?, ',')) AS term
        ), df AS (
            SELECT st.term, count(*)::float8 AS d
            FROM section_term st JOIN query_terms q ON q.term=st.term
            JOIN section s ON s.section_id=st.section_id
            WHERE s.term_count>0 AND s.word_count>=10
            GROUP BY st.term ORDER BY d,st.term LIMIT 48
        ), weights AS (
            SELECT df.term, df.d, ln(1.0+(stats.n-df.d+0.5)/(df.d+0.5))*2.2 AS weight,
                   0.9/stats.avgdl AS norm
              FROM df CROSS JOIN stats
        ), scores AS (
            SELECT st.section_id,
              sum(w.weight*st.tf/(st.tf+0.3+w.norm*s.term_count)) AS bm25
            FROM weights w JOIN section_term st ON st.term=w.term
            JOIN section s ON s.section_id=st.section_id
            WHERE s.topic_id<>? AND s.word_count>=10 AND s.term_count>0
            GROUP BY st.section_id
        ), representatives AS (
            SELECT sc.section_id,sc.bm25,
                   row_number() OVER (PARTITION BY s.content ORDER BY sc.bm25 DESC, sc.section_id) AS rn
            FROM scores sc JOIN section s ON s.section_id=sc.section_id
        ), ranked AS (
            SELECT section_id,bm25 FROM representatives WHERE rn=1
            ORDER BY bm25 DESC,section_id LIMIT ?
        ), matched AS (
            SELECT r.section_id,string_agg(st.term, ' ' ORDER BY df.d,st.term) AS terms
            FROM ranked r JOIN section_term st ON st.section_id=r.section_id
            JOIN df ON st.term=df.term GROUP BY r.section_id
        )
        SELECT s.section_id,s.topic_id,t.title AS topic_title,s.section_no,s.heading,s.content,
               CASE WHEN e.embedding IS NULL OR CAST(? AS text) IS NULL THEN NULL
                    ELSE 1-POWER((e.embedding <-> CAST(? AS vector)),2)/2 END AS sim,
               r.bm25,m.terms
        FROM ranked r JOIN matched m ON m.section_id=r.section_id JOIN section s ON s.section_id=r.section_id
        JOIN topic t ON t.topic_id=s.topic_id
        LEFT JOIN section_embedding e ON e.section_id=r.section_id
        ORDER BY r.bm25 DESC,r.section_id
        """;

    public List<Candidate> keywordTop(long topicId,String termsCsv,String literal,int limit) {
        return jdbc.query(KEYWORD_SQL,CANDIDATE,termsCsv,topicId,limit,literal,literal);
    }

    @org.springframework.transaction.annotation.Transactional
    public long saveReport(long topicId, double high, int size, int words, double rate,
                           double max, long ms, List<Views.DupHitRow> hits, String mode) {
        long id=insertCheck(topicId,2,high,size,hits.size(),words,rate,max,ms);
        jdbc.update("UPDATE dup_check SET mode_note=? WHERE check_id=?",mode,id);
        insertHits(id,hits);
        touchTopic(topicId);
        return id;
    }

    // ---------------- 查重结果 ----------------

    public long insertCheck(long topicId, int strategy, double threshold, int sectionCount,
                            int hitCount, int dupWords, double dupRate, double maxSim, long costMs) {
        Long id = jdbc.queryForObject("""
                INSERT INTO dup_check (topic_id, strategy, threshold, section_cnt, hit_cnt,
                                       dup_words, dup_rate, max_similarity, cost_ms,
                                       sentence_aware)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, true)
                RETURNING check_id
                """, Long.class, topicId, (short) strategy, threshold, sectionCount,
                hitCount, dupWords, dupRate, maxSim, (int) costMs);
        return id == null ? -1L : id;
    }

    private static String encodeEvidence(Views.Evidence value) {
        try { return JSON.writeValueAsString(value); }
        catch(Exception ex) { throw new IllegalStateException("无法保存证据",ex); }
    }

    private static Views.Evidence evidence(String value) {
        if (value==null) return null;
        try { return JSON.readValue(value,Views.Evidence.class); }
        catch(Exception ex) { throw new IllegalStateException("无法读取证据",ex); }
    }

    public void insertHits(long checkId, List<Views.DupHitRow> hits) {
        if (hits.isEmpty()) {
            return;
        }
        List<Object[]> args = new ArrayList<>();
        for (Views.DupHitRow h : hits) {
            args.add(new Object[]{checkId, h.sectionId(), h.matchedSectionId(),
                    h.similarity(), (short) h.riskLevel(), h.snippet(),
                    toJson(h.sentencePairs()), toJson(h.clauseGroups()),encodeEvidence(h.evidence())});
        }
        jdbc.batchUpdate("""
                INSERT INTO dup_hit (check_id, section_id, matched_section_id,
                                     similarity, risk_level, snippet, pair_json, group_json, evidence)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, args);
    }

    /** mode_note 的新版 JSON 快照。兼容旧的纯文字说明，不需要改变现有表结构。 */
    public record CheckContext(String mode,double high,double low,int total,
                               Map<Long,Long> revisions,Map<Integer,Long> refs) {
        public static CheckContext of(String mode,double high,double low,int total,
                                      List<Views.SectionRow> sections, Map<Integer,Long> refs) {
            Map<Long,Long> revisions=new HashMap<>();
            for(var s:sections) revisions.put(s.sectionId(),s.revision());
            return new CheckContext(mode,high,low,total,Map.copyOf(revisions),Map.copyOf(refs));
        }
        public String encode() {
            try {return JSON.writeValueAsString(this);}
            catch(Exception e){throw new IllegalStateException("无法保存检测上下文",e);}
        }
        public static CheckContext decode(String raw) {
            if(raw==null || !raw.startsWith("{")) return null;
            try {return JSON.readValue(raw,CheckContext.class);}
            catch(Exception e){return null;}
        }
        public boolean changed(List<Views.SectionRow> sections,Map<Integer,Long> currentRefs){
            return sections.size()!=revisions.size() || !refs.equals(currentRefs) ||
                    sections.stream().anyMatch(s->!java.util.Objects.equals(revisions.get(s.sectionId()),s.revision()));
        }
        public String label(boolean stale){
            return (stale?"历史结果，正文或题录已变化，请重新查重 · ":"")+mode+" · 参检 "+total+" 字";
        }
    }

    public Views.DupReport latestCheck(long topicId, double high, double low) {
        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT check_id, strategy, section_cnt, hit_cnt, dup_words, dup_rate,
                       max_similarity, cost_ms, sentence_aware,mode_note,threshold
                  FROM dup_check WHERE topic_id = ? ORDER BY check_id DESC LIMIT 1
                """, topicId);
        if (rows.isEmpty()) {
            return null;
        }
        Map<String, Object> r = rows.get(0);
        long checkId = ((Number) r.get("check_id")).longValue();
        List<Views.DupHitRow> hits = jdbc.query("""
                SELECT h.section_id, s.section_no, s.heading,
                       h.matched_section_id, t2.title AS matched_topic,
                       s2.section_no AS matched_no, s2.heading AS matched_heading,
                       h.similarity, h.risk_level, h.snippet,
                       h.pair_json, h.group_json,h.evidence,
                       substring(s.content, 1, 800) AS my_text,
                       substring(s2.content, 1, 800) AS matched_text
                  FROM dup_hit h
                  JOIN section s  ON s.section_id = h.section_id
                  JOIN section s2 ON s2.section_id = h.matched_section_id
                  JOIN topic t2   ON t2.topic_id = s2.topic_id
                 WHERE h.check_id = ?
                 ORDER BY h.risk_level,h.similarity DESC
                """, (rs, i) -> new Views.DupHitRow(
                rs.getLong("section_id"),
                rs.getString("section_no"),
                rs.getString("heading"),
                rs.getLong("matched_section_id"),
                rs.getString("matched_topic"),
                rs.getString("matched_no"),
                rs.getString("matched_heading"),
                rs.getDouble("similarity"),
                rs.getInt("risk_level"),
                rs.getString("snippet"),
                rs.getString("my_text"),
                rs.getString("matched_text"),
                fromJson(rs.getString("pair_json"),
                        new TypeReference<List<Views.SentencePair>>() {
                        }),
                fromJson(rs.getString("group_json"),
                        new TypeReference<List<Views.ClauseGroup>>() {
                        }), evidence(rs.getString("evidence"))), checkId);

        hits=hits.stream().map(h -> h.evidence()==null ? h :
                new Views.DupHitRow(h.sectionId(),h.sectionNo(),h.heading(),h.matchedSectionId(),
                    h.matchedTopic(),h.matchedSectionNo(),h.matchedHeading(),h.similarity(),h.riskLevel(),
                    h.snippet(),h.evidence().sourceText(),h.evidence().targetText(),h.sentencePairs(),
                    h.clauseGroups(),h.evidence())).toList();
        var context=CheckContext.decode((String)r.get("mode_note"));
        String label=context==null ? "旧版记录，阈值及版本请重新确认" :
              context.label(context.changed(sections(topicId),refIds(topicId)));
        if(hits.size()!=((Number)r.get("hit_cnt")).intValue()) label="部分来源已删除，请重新查重 · "+label;
        return new Views.DupReport(checkId, topicId, ((Number) r.get("strategy")).intValue(),
                context==null?((Number) r.get("threshold")).doubleValue():context.high(), context==null?low:context.low(),
                ((Number) r.get("section_cnt")).intValue(),
                ((Number) r.get("hit_cnt")).intValue(),
                ((Number) r.get("dup_words")).intValue(),
                r.get("dup_rate") == null ? 0.0 : ((Number) r.get("dup_rate")).doubleValue(),
                r.get("max_similarity") == null ? 0.0 : ((Number) r.get("max_similarity")).doubleValue(),
                ((Number) r.get("cost_ms")).longValue(),
                Boolean.TRUE.equals(r.get("sentence_aware")),
                hits,label);
    }

    /** 命中详情序列化：刷新页面后仍可还原块级与句组标注。 */
    private static String toJson(Object value) {
        try {
            return JSON.writeValueAsString(value);
        } catch (Exception e) {
            return null;
        }
    }

    private static <T> List<T> fromJson(String json, TypeReference<List<T>> type) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return JSON.readValue(json, type);
        } catch (Exception e) {
            return List.of();
        }
    }

    // ---------------- 文献与引用 ----------------

    public List<Views.RefRow> refs(long topicId) {
        return jdbc.query("""
                SELECT ref_id, ref_no, ref_type, authors, title, source, pub_year,
                       volume, pages, raw_text, format_ok, doi, url, is_foreign
                  FROM reference WHERE topic_id = ? ORDER BY ref_no
                """, REF, topicId);
    }

    public Map<Integer, Long> refIds(long topicId) {
        Map<Integer, Long> map = new HashMap<>();
        jdbc.query("SELECT ref_no, ref_id FROM reference WHERE topic_id = ?",
                rs -> {
                    map.put(rs.getInt(1), rs.getLong(2));
                }, topicId);
        return map;
    }

    public Map<Integer, float[]> refEmbeddings(long topicId) {
        Map<Integer, float[]> map = new HashMap<>();
        jdbc.query("""
                SELECT r.ref_no, e.embedding::text AS vec
                  FROM reference r
                  JOIN reference_embedding e ON e.ref_id = r.ref_id
                 WHERE r.topic_id = ?
                """, rs -> {
            map.put(rs.getInt("ref_no"), parse(rs.getString("vec")));
        }, topicId);
        return map;
    }

    public void deleteCitations(long topicId) {
        jdbc.update("DELETE FROM citation WHERE topic_id = ?", topicId);
    }

    public void insertCitation(long topicId, ParsedCitation c) {
        jdbc.update("""
                INSERT INTO citation (topic_id, section_id, ref_id, ref_no, marker,
                                      context_text, char_offset, verify_status)
                VALUES (?, ?, ?, ?, ?, ?, ?, 0)
                """, topicId, c.sectionId(), c.refId(), c.refNo(), c.marker(),
                c.context(), c.charOffset());
    }

    public void updateCitation(long citationId, int status, Double similarity, String issue) {
        jdbc.update("""
                UPDATE citation SET verify_status = ?, similarity = ?, issue = ?
                 WHERE citation_id = ?
                """, (short) status, similarity, issue, citationId);
    }

    public List<Views.CitationRow> citations(long topicId) {
        return jdbc.query("""
                SELECT c.citation_id, c.section_id, s.section_no, c.ref_no, c.marker,
                       c.context_text, c.verify_status, c.similarity, c.issue,
                       r.title AS ref_title
                  FROM citation c
                  JOIN section s ON s.section_id = c.section_id
                  LEFT JOIN reference r ON r.ref_id = c.ref_id
                 WHERE c.topic_id = ?
                 ORDER BY c.section_id, c.char_offset
                """, (rs, i) -> new Views.CitationRow(
                rs.getLong("citation_id"),
                rs.getLong("section_id"),
                rs.getString("section_no"),
                rs.getInt("ref_no"),
                rs.getString("marker"),
                rs.getString("context_text"),
                rs.getInt("verify_status"),
                (Double) numberOrNull(rs.getObject("similarity")),
                rs.getString("issue"),
                rs.getString("ref_title")), topicId);
    }

    /** openGauss 的 numeric 列由驱动返回 BigDecimal，统一转成 Double 供视图层使用。 */
    private static Double numberOrNull(Object v) {
        return v == null ? null : ((Number) v).doubleValue();
    }

    public List<Long> citationIds(long topicId) {
        return jdbc.queryForList("SELECT citation_id FROM citation WHERE topic_id = ? ORDER BY citation_id",
                Long.class, topicId);
    }

    // ---------------- 版本 / 里程碑 / 写作日志 ----------------

    public void lockTopic(long id) {
        jdbc.queryForObject("SELECT topic_id FROM topic WHERE topic_id=? FOR UPDATE",Long.class,id);
    }

    public Long studentByNumber(String number) {
        var ids=jdbc.queryForList("SELECT user_id FROM sys_user WHERE student_no=? AND role=1",Long.class,number);
        if(ids.size()!=1) throw new IllegalArgumentException("请核对负责人的学生学号");
        return ids.getFirst();
    }

    public List<Views.SectionRow> assignments(long user) {
        return jdbc.query("""
            SELECT s.section_id, s.parent_id, s.section_no, s.heading, s.level, s.content,
                   s.word_count, s.order_no, s.section_type, s.owner_id, u.name AS owner_name, s.revision
            FROM section s JOIN topic t ON t.topic_id=s.topic_id JOIN sys_user u ON s.owner_id=u.user_id
            WHERE s.owner_id=? AND t.student_id<>? ORDER BY s.topic_id,s.order_no
            """, SECTION,user,user);
    }

    public void requireAssigned(long section,long user) {
        var owners=jdbc.queryForList("SELECT owner_id FROM section WHERE section_id=? FOR UPDATE",Long.class,section);
        if(owners.size()!=1 || !java.util.Objects.equals(owners.getFirst(),user))
            throw new IllegalArgumentException("未获分配或协作已撤销");
    }

    public int nextVersionNo(long topicId) {
        Integer max = jdbc.queryForObject(
                "SELECT COALESCE(MAX(version_no), 0) FROM version WHERE topic_id = ?",
                Integer.class, topicId);
        return (max == null ? 0 : max) + 1;
    }

    public int totalWords(long topicId) {
        Integer sum = jdbc.queryForObject(
                "SELECT COALESCE(SUM(word_count), 0) FROM section WHERE topic_id = ?",
                Integer.class, topicId);
        return sum == null ? 0 : sum;
    }

    public int sectionCount(long topicId) {
        Integer c = jdbc.queryForObject(
                "SELECT COUNT(*) FROM section WHERE topic_id = ? AND content IS NOT NULL",
                Integer.class, topicId);
        return c == null ? 0 : c;
    }

    public void insertVersion(long topicId, int versionNo, int words, int sections,
                              int refs, String hash, String summary, long userId) {
        jdbc.update("""
                INSERT INTO version (topic_id, version_no, word_count, section_cnt,
                                     reference_cnt, content_hash, change_summary, created_by)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """, topicId, versionNo, words, sections, refs, hash, summary, userId==0 ? null : userId);
        jdbc.update("UPDATE topic SET current_version = ? WHERE topic_id = ?", versionNo, topicId);
    }

    public List<Views.VersionRow> versions(long topicId) {
        return jdbc.query("""
                SELECT version_id, version_no, word_count, section_cnt, reference_cnt, change_summary,
                       to_char(created_at, 'YYYY-MM-DD HH24:MI') AS created
                  FROM version WHERE topic_id = ? ORDER BY version_no DESC
                """, (rs, i) -> new Views.VersionRow(
                rs.getLong("version_id"),
                rs.getInt("version_no"),
                rs.getInt("word_count"),
                rs.getInt("section_cnt"),
                rs.getInt("reference_cnt"),
                rs.getString("change_summary"),
                rs.getString("created")), topicId);
    }

    public List<Views.MilestoneRow> milestones(long topicId) {
        return jdbc.query("""
                SELECT milestone_id, name, to_char(due_date, 'YYYY-MM-DD') AS due, status, remark,
                       to_char(finished_at, 'YYYY-MM-DD HH24:MI') AS finished
                  FROM milestone WHERE topic_id = ? ORDER BY due_date
                """, (rs, i) -> new Views.MilestoneRow(
                rs.getLong("milestone_id"), rs.getString("name"), rs.getString("due"),
                rs.getInt("status"), rs.getString("remark"), rs.getString("finished")), topicId);
    }

    public List<Views.WritingLogRow> writingLogs(long topicId) {
        return jdbc.query("""
                SELECT to_char(log_date, 'MM-DD') AS d, words_added, minutes
                  FROM writing_log WHERE topic_id = ? ORDER BY log_date
                """, (rs, i) -> new Views.WritingLogRow(
                rs.getString("d"), rs.getInt("words_added"), rs.getInt("minutes")), topicId);
    }

    // ---------------- AI 建议 ----------------

    public long insertAiSuggestion(long topicId, Long sectionId, String kind,
                                   String model, String content, int costMs) {
        Long id = jdbc.queryForObject("""
                INSERT INTO ai_suggestion (topic_id, section_id, kind, model, content, cost_ms)
                VALUES (?, ?, ?, ?, ?, ?)
                RETURNING ai_sug_id
                """, Long.class, topicId, sectionId, kind, model, content, costMs);
        return id == null ? -1L : id;
    }

    public List<Views.AiSuggestionRow> aiSuggestions(long topicId) {
        return jdbc.query("""
                SELECT a.ai_sug_id, s.section_no, a.kind, a.model, a.content, a.status,
                       to_char(a.created_at, 'YYYY-MM-DD HH24:MI') AS created
                  FROM ai_suggestion a
                  LEFT JOIN section s ON s.section_id = a.section_id
                 WHERE a.topic_id = ?
                 ORDER BY a.ai_sug_id DESC
                 LIMIT 50
                """, (rs, i) -> new Views.AiSuggestionRow(
                rs.getLong("ai_sug_id"),
                rs.getString("section_no"),
                rs.getString("kind"),
                rs.getString("model"),
                rs.getString("content"),
                rs.getInt("status"),
                rs.getString("created")), topicId);
    }

    public void updateAiStatus(long id, int status) {
        jdbc.update("UPDATE ai_suggestion SET status = ? WHERE ai_sug_id = ?", (short) status, id);
    }

    // ---------------- 格式问题 ----------------

    public void clearFormatIssues(long topicId) {
        jdbc.update("DELETE FROM format_issue WHERE topic_id = ?", topicId);
    }

    public void insertFormatIssue(long topicId, Long sectionId, String rule, int severity, String message) {
        jdbc.update("""
                INSERT INTO format_issue (topic_id, section_id, rule_code, severity, message)
                VALUES (?, ?, ?, ?, ?)
                """, topicId, sectionId, rule, (short) severity, message);
    }

    // ---------------- 提纲节点 ----------------

    public record OutlineNodeRow(long nodeId, Long parentId, String nodeNo, String title,
                                 int level, int orderNo, String note, Long sectionId) {
    }

    private static final RowMapper<OutlineNodeRow> OUTLINE_NODE = (rs, i) -> new OutlineNodeRow(
            rs.getLong("node_id"),
            (Long) rs.getObject("parent_id"),
            rs.getString("node_no"),
            rs.getString("title"),
            rs.getInt("level"),
            rs.getInt("order_no"),
            rs.getString("note"),
            (Long) rs.getObject("section_id"));

    public List<OutlineNodeRow> outlineNodes(long topicId) {
        return jdbc.query("""
                SELECT node_id, parent_id, node_no, title, level, order_no, note, section_id
                  FROM outline_node WHERE topic_id = ? ORDER BY order_no, node_id
                """, OUTLINE_NODE, topicId);
    }

    public int outlineNodeCount(long topicId) {
        Integer n = jdbc.queryForObject(
                "SELECT COUNT(*) FROM outline_node WHERE topic_id = ?", Integer.class, topicId);
        return n == null ? 0 : n;
    }

    public long insertOutlineNode(long topicId, Long parentId, String title, String note,
                                  int level, int orderNo, String nodeNo) {
        Long id = jdbc.queryForObject("""
                INSERT INTO outline_node (topic_id, parent_id, title, note, level, order_no, node_no)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                RETURNING node_id
                """, Long.class, topicId, parentId, title, note, (short) level, orderNo, nodeNo);
        return id == null ? -1L : id;
    }

    public void updateOutlineNode(long nodeId, String title, String note) {
        jdbc.update("""
                UPDATE outline_node SET title = ?, note = ?, updated_at = current_timestamp
                 WHERE node_id = ?
                """, title, note, nodeId);
    }

    public void deleteOutlineNode(long nodeId) {
        jdbc.update("DELETE FROM outline_node WHERE node_id = ?", nodeId);
    }

    /** 整棵树重排：父节点、层级、同级序号、编号一次性写回。 */
    public void batchUpdateOutlineNodes(List<OutlineNodeRow> rows) {
        List<Object[]> args = new ArrayList<>();
        for (OutlineNodeRow r : rows) {
            args.add(new Object[]{r.parentId(), (short) r.level(), r.orderNo(), r.nodeNo(), r.nodeId()});
        }
        jdbc.batchUpdate("""
                UPDATE outline_node SET parent_id = ?, level = ?, order_no = ?, node_no = ?,
                                       updated_at = current_timestamp
                 WHERE node_id = ?
                """, args);
    }

    public void linkOutlineSection(long nodeId, long sectionId) {
        jdbc.update("UPDATE outline_node SET section_id = ? WHERE node_id = ?", sectionId, nodeId);
    }

    /** 首次进入提纲页时，用现有章节初始化树，避免空树。 */
    public void seedOutlineFromSections(long topicId) {
        List<Views.SectionRow> sections = sections(topicId);
        Map<Long, Long> sectionToNode = new HashMap<>();
        for (Views.SectionRow s : sections) {
            Long parentNode = s.parentId() == null ? null : sectionToNode.get(s.parentId());
            long nodeId = insertOutlineNode(topicId, parentNode, s.heading(), null,
                    Math.min(4, Math.max(1, s.level())), s.orderNo(), s.sectionNo());
            sectionToNode.put(s.sectionId(), nodeId);
            linkOutlineSection(nodeId, s.sectionId());
        }
    }

    public int maxOutlineVersion(long topicId) {
        Integer n = jdbc.queryForObject(
                "SELECT COALESCE(MAX(version_no), 0) FROM outline WHERE topic_id = ?",
                Integer.class, topicId);
        return n == null ? 0 : n;
    }

    public void insertOutlineVersion(long topicId, int versionNo, String content) {
        jdbc.update("""
                INSERT INTO outline (topic_id, version_no, content, approved)
                VALUES (?, ?, ?, 0)
                """, topicId, versionNo, content);
    }

    // ---------------- 章节结构与分工 ----------------

    public long insertSection(long topicId, Long parentId, String sectionNo, String heading,
                              int level, int orderNo, int sectionType) {
        Long id = jdbc.queryForObject("""
                INSERT INTO section (topic_id, parent_id, section_no, heading, level, order_no,
                                     section_type, status)
                VALUES (?, ?, ?, ?, ?, ?, ?, 1)
                RETURNING section_id
                """, Long.class, topicId, parentId, sectionNo, heading, (short) level,
                orderNo, (short) sectionType);
        return id == null ? -1L : id;
    }

    public void updateSectionOutline(long sectionId, String sectionNo, String heading,
                                     int level, int orderNo) {
        var old=section(sectionId);
        if (!java.util.Objects.equals(heading,old.heading())) {
            updateSection(sectionId,old.content(),old.wordCount(),new com.campus.paper.service.TextKit()
                    .searchText(heading+" "+java.util.Objects.toString(old.content(),"")),old.revision());
        }
        jdbc.update("""
                UPDATE section SET section_no = ?, heading = ?, level = ?, order_no = ?,
                                   updated_at = current_timestamp
                 WHERE section_id = ?
                """, sectionNo, heading, (short) level, orderNo, sectionId);
    }

    public void reorderSections(long topicId, List<Long> ids) {
        List<Object[]> args = new ArrayList<>();
        int order = 1;
        for (Long id : ids) {
            args.add(new Object[]{order++, id});
        }
        jdbc.batchUpdate("UPDATE section SET order_no = ? WHERE section_id = ?", args);
    }

    public void updateSectionOwner(long sectionId, Long ownerId) {
        jdbc.update("UPDATE section SET owner_id = ? WHERE section_id = ?", ownerId, sectionId);
    }

    @org.springframework.transaction.annotation.Transactional
    public void updateSectionHeading(long sectionId, String heading) {
        var old=section(sectionId);
        updateSectionOutline(sectionId,old.sectionNo(),heading,old.level(),old.orderNo());
    }

    public List<Views.MemberRow> users() {
        return jdbc.query("""
                SELECT user_id, name, student_no, role FROM sys_user ORDER BY role, user_id
                """, (rs, i) -> new Views.MemberRow(
                rs.getLong("user_id"), rs.getString("name"),
                rs.getString("student_no"), rs.getInt("role")));
    }

    public List<Views.MemberLoad> memberLoad(long topicId) {
        return jdbc.query("""
                SELECT u.user_id, u.name, COUNT(s.section_id) AS secs,
                       COALESCE(SUM(s.word_count), 0) AS words
                  FROM section s
                  JOIN sys_user u ON u.user_id = s.owner_id
                 WHERE s.topic_id = ?
                 GROUP BY u.user_id, u.name
                 ORDER BY words DESC
                """, (rs, i) -> new Views.MemberLoad(
                rs.getLong("user_id"), rs.getString("name"),
                rs.getInt("secs"), rs.getInt("words")), topicId);
    }

    // ---------------- 参考文献增删改 ----------------

    public Views.RefRow ref(long refId) {
        return jdbc.queryForObject("""
                SELECT ref_id, ref_no, ref_type, authors, title, source, pub_year,
                       volume, pages, raw_text, format_ok, doi, url, is_foreign
                  FROM reference WHERE ref_id = ?
                """, REF, refId);
    }

    public Long refTopicId(long refId) {
        return jdbc.queryForObject("SELECT topic_id FROM reference WHERE ref_id = ?",
                Long.class, refId);
    }

    public int maxRefNo(long topicId) {
        Integer n = jdbc.queryForObject(
                "SELECT COALESCE(MAX(ref_no), 0) FROM reference WHERE topic_id = ?",
                Integer.class, topicId);
        return n == null ? 0 : n;
    }

    public long insertRef(long topicId, int refNo, String type, String authors, String title,
                          String source, Integer year, String volume, String pages,
                          String doi, String url, String rawText, int isForeign) {
        Long id = jdbc.queryForObject("""
                INSERT INTO reference (topic_id, ref_no, ref_type, authors, title, source,
                                       pub_year, volume, pages, doi, url, raw_text, is_foreign,
                                       format_ok)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 1)
                RETURNING ref_id
                """, Long.class, topicId, refNo, type, authors, title, source, year, volume,
                pages, doi, url, rawText, (short) isForeign);
        return id == null ? -1L : id;
    }

    public void updateRef(long refId, String type, String authors, String title, String source,
                          Integer year, String volume, String pages, String doi, String url,
                          String rawText, int isForeign) {
        jdbc.update("""
                UPDATE reference SET ref_type = ?, authors = ?, title = ?, source = ?, pub_year = ?,
                                     volume = ?, pages = ?, doi = ?, url = ?, raw_text = ?,
                                     is_foreign = ?, format_ok = 1
                 WHERE ref_id = ?
                """, type, authors, title, source, year, volume, pages, doi, url, rawText,
                (short) isForeign, refId);
    }

    public void deleteRef(long refId) {
        jdbc.update("DELETE FROM reference WHERE ref_id = ?", refId);
    }

    public void updateRefRaw(long refId, String rawText) {
        jdbc.update("UPDATE reference SET raw_text = ?, format_ok = 1 WHERE ref_id = ?",
                rawText, refId);
    }

    public void upsertRefEmbedding(long refId, String model, String literal) {
        int updated = jdbc.update("""
                UPDATE reference_embedding SET embedding = CAST(? AS vector), model_name = ?,
                                               updated_at = current_timestamp
                 WHERE ref_id = ?
                """, literal, model, refId);
        if (updated == 0) {
            jdbc.update("""
                    INSERT INTO reference_embedding (ref_id, model_name, dim, embedding)
                    VALUES (?, ?, 1024, CAST(? AS vector))
                    """, refId, model, literal);
        }
    }

    /** 按“正文中首次出现位置”排序，供顺序编码制重排。 */
    public List<Long> refIdsOrderedByCitation(long topicId) {
        return jdbc.query("""
                SELECT r.ref_id
                  FROM reference r
                  LEFT JOIN (
                        SELECT c.ref_id,
                               MIN(s.order_no::bigint * 1000000 + COALESCE(c.char_offset, 999999)) AS pos
                          FROM citation c
                          JOIN section s ON s.section_id = c.section_id
                         WHERE c.topic_id = ?
                         GROUP BY c.ref_id
                       ) c ON c.ref_id = r.ref_id
                 WHERE r.topic_id = ?
                 ORDER BY COALESCE(c.pos, 9223372036854775807), r.ref_no
                """, (rs, i) -> rs.getLong(1), topicId, topicId);
    }

    public void shiftRefNos(long topicId, int delta) {
        jdbc.update("UPDATE reference SET ref_no = ref_no + ? WHERE topic_id = ?", delta, topicId);
    }

    public void setRefNo(long refId, int refNo) {
        jdbc.update("UPDATE reference SET ref_no = ? WHERE ref_id = ?", refNo, refId);
    }

    // ---------------- 导师反馈 ----------------

    public List<Views.FeedbackRow> feedbacks(long topicId) {
        return jdbc.query("""
                SELECT f.feedback_id, f.section_id, s.section_no, s.heading, f.teacher_id,
                       u.name AS teacher, f.content, f.severity, f.status,
                       to_char(f.created_at, 'YYYY-MM-DD HH24:MI') AS created
                  FROM feedback f
                  LEFT JOIN section s ON s.section_id = f.section_id
                  LEFT JOIN sys_user u ON u.user_id = f.teacher_id
                 WHERE f.topic_id = ?
                 ORDER BY f.status, f.severity DESC, f.feedback_id DESC
                """, (rs, i) -> new Views.FeedbackRow(
                rs.getLong("feedback_id"),
                (Long) rs.getObject("section_id"),
                rs.getString("section_no"),
                rs.getString("heading"),
                (Long) rs.getObject("teacher_id"),
                rs.getString("teacher"),
                rs.getString("content"),
                rs.getInt("severity"),
                rs.getInt("status"),
                rs.getString("created")), topicId);
    }

    public long insertFeedback(long topicId, Long sectionId, Long teacherId,
                               String content, int severity) {
        Long id = jdbc.queryForObject("""
                INSERT INTO feedback (topic_id, section_id, teacher_id, content, severity)
                VALUES (?, ?, ?, ?, ?)
                RETURNING feedback_id
                """, Long.class, topicId, sectionId, teacherId, content, (short) severity);
        return id == null ? -1L : id;
    }

    public Views.FeedbackRow feedback(long feedbackId) {
        return jdbc.queryForObject("""
                SELECT f.feedback_id, f.section_id, s.section_no, s.heading, f.teacher_id,
                       u.name AS teacher, f.content, f.severity, f.status,
                       to_char(f.created_at, 'YYYY-MM-DD HH24:MI') AS created
                  FROM feedback f
                  LEFT JOIN section s ON s.section_id = f.section_id
                  LEFT JOIN sys_user u ON u.user_id = f.teacher_id
                 WHERE f.feedback_id = ?
                """, (rs, i) -> new Views.FeedbackRow(
                rs.getLong("feedback_id"),
                (Long) rs.getObject("section_id"),
                rs.getString("section_no"),
                rs.getString("heading"),
                (Long) rs.getObject("teacher_id"),
                rs.getString("teacher"),
                rs.getString("content"),
                rs.getInt("severity"),
                rs.getInt("status"),
                rs.getString("created")), feedbackId);
    }

    public void updateFeedbackStatus(long feedbackId, int status) {
        jdbc.update("UPDATE feedback SET status = ? WHERE feedback_id = ?",
                (short) status, feedbackId);
    }

    public void deleteFeedback(long feedbackId) {
        jdbc.update("DELETE FROM feedback WHERE feedback_id = ?", feedbackId);
    }

    // ---------------- 评论批注 ----------------

    public List<Views.CommentRow> comments(long topicId) {
        return jdbc.query("""
                SELECT c.comment_id, c.section_id, s.section_no, s.heading, c.user_id,
                       u.name AS user_name, c.content, c.resolved,
                       to_char(c.created_at, 'YYYY-MM-DD HH24:MI') AS created
                  FROM section_comment c
                  JOIN section s ON s.section_id = c.section_id
                  LEFT JOIN sys_user u ON u.user_id = c.user_id
                 WHERE c.topic_id = ?
                 ORDER BY c.resolved, c.comment_id DESC
                """, (rs, i) -> new Views.CommentRow(
                rs.getLong("comment_id"),
                rs.getLong("section_id"),
                rs.getString("section_no"),
                rs.getString("heading"),
                (Long) rs.getObject("user_id"),
                rs.getString("user_name"),
                rs.getString("content"),
                rs.getInt("resolved"),
                rs.getString("created")), topicId);
    }

    public long insertComment(long topicId, long sectionId, Long userId, String content) {
        Long id = jdbc.queryForObject("""
                INSERT INTO section_comment (topic_id, section_id, user_id, content)
                VALUES (?, ?, ?, ?)
                RETURNING comment_id
                """, Long.class, topicId, sectionId, userId, content);
        return id == null ? -1L : id;
    }

    public Views.CommentRow comment(long commentId) {
        return jdbc.queryForObject("""
                SELECT c.comment_id, c.section_id, s.section_no, s.heading, c.user_id,
                       u.name AS user_name, c.content, c.resolved,
                       to_char(c.created_at, 'YYYY-MM-DD HH24:MI') AS created
                  FROM section_comment c
                  JOIN section s ON s.section_id = c.section_id
                  LEFT JOIN sys_user u ON u.user_id = c.user_id
                 WHERE c.comment_id = ?
                """, (rs, i) -> new Views.CommentRow(
                rs.getLong("comment_id"),
                rs.getLong("section_id"),
                rs.getString("section_no"),
                rs.getString("heading"),
                (Long) rs.getObject("user_id"),
                rs.getString("user_name"),
                rs.getString("content"),
                rs.getInt("resolved"),
                rs.getString("created")), commentId);
    }

    public void updateCommentResolved(long commentId, int resolved) {
        jdbc.update("UPDATE section_comment SET resolved = ? WHERE comment_id = ?",
                (short) resolved, commentId);
    }

    public void deleteComment(long commentId) {
        jdbc.update("DELETE FROM section_comment WHERE comment_id = ?", commentId);
    }

    // ---------------- 里程碑 ----------------

    public void updateMilestoneStatus(long milestoneId, int status) {
        if (status == 2) {
            jdbc.update("""
                    UPDATE milestone SET status = ?, finished_at = current_timestamp
                     WHERE milestone_id = ?
                    """, (short) status, milestoneId);
        } else {
            jdbc.update("""
                    UPDATE milestone SET status = ?, finished_at = NULL WHERE milestone_id = ?
                    """, (short) status, milestoneId);
        }
    }

    // ---------------- 版本快照 / 差异 / 回滚 ----------------

    public Long versionId(long topicId, int versionNo) {
        List<Long> ids = jdbc.query(
                "SELECT version_id FROM version WHERE topic_id = ? AND version_no = ?",
                (rs, i) -> rs.getLong(1), topicId, versionNo);
        return ids.isEmpty() ? null : ids.get(0);
    }

    public void snapshotSections(long versionId, List<Views.SectionRow> sections) {
        List<Object[]> args = new ArrayList<>();
        for (Views.SectionRow s : sections) {
            args.add(new Object[]{versionId, s.sectionId(), s.sectionNo(), s.heading(),
                    (short) s.level(), s.orderNo(), s.wordCount(), s.content()});
        }
        jdbc.batchUpdate("""
                INSERT INTO version_section (version_id, section_id, section_no, heading, level,
                                             order_no, word_count, content)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """, args);
    }

    public List<Views.SectionRow> versionSections(long versionId) {
        return jdbc.query("""
                SELECT section_id, section_no, heading, level, order_no, word_count, content
                  FROM version_section WHERE version_id = ? ORDER BY order_no
                """, (rs, i) -> new Views.SectionRow(
                rs.getLong("section_id"), null, rs.getString("section_no"),
                rs.getString("heading"), rs.getInt("level"), rs.getString("content"),
                rs.getInt("word_count"), rs.getInt("order_no"), 2, null, null, 0), versionId);
    }

    public void restoreSection(long sectionId, String heading, String content, int wordCount,
                               String searchText) {
        jdbc.update("""
                UPDATE section SET revision=revision+1, heading = ?, content = ?, word_count = ?, search_text = ?,
                                   updated_at = current_timestamp
                 WHERE section_id = ?
                """, heading, content, wordCount, searchText, sectionId);
        invalidateVector(sectionId);
        refreshTerms(sectionId, searchText);
    }

    // ---------------- 写作画像 ----------------

    /** int[0]=建议总数 int[1]=已采纳数。 */
    public int[] aiStats(long topicId) {
        List<int[]> rows = jdbc.query("""
                SELECT COUNT(*) AS total,
                       COALESCE(SUM(CASE WHEN status = 1 THEN 1 ELSE 0 END), 0) AS adopted
                  FROM ai_suggestion WHERE topic_id = ?
                """, (rs, i) -> new int[]{rs.getInt("total"), rs.getInt("adopted")}, topicId);
        return rows.isEmpty() ? new int[]{0, 0} : rows.get(0);
    }
}

