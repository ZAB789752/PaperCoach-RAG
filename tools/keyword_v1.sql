
        WITH stats AS (
            SELECT count(*)::numeric AS n, avg(term_count::numeric) AS avgdl
            FROM section WHERE term_count>0 AND word_count>=10
        ), query_terms AS (
            SELECT DISTINCT unnest(string_to_array(?, ',')) AS term
        ), df AS (
            SELECT st.term, count(*)::numeric AS d
            FROM section_term st JOIN query_terms q ON q.term=st.term
            JOIN section s ON s.section_id=st.section_id
            WHERE s.term_count>0 AND s.word_count>=10
            GROUP BY st.term ORDER BY d,st.term LIMIT 48
        ), ranked AS (
            SELECT st.section_id,
              sum(ln(1+(stats.n-df.d+0.5)/(df.d+0.5))*st.tf*2.2/
              (st.tf+1.2*(0.25+0.75*s.term_count/stats.avgdl))) AS bm25,
              string_agg(st.term, ' ' ORDER BY df.d,st.term) AS terms
            FROM df JOIN section_term st ON st.term=df.term
            JOIN section s ON s.section_id=st.section_id CROSS JOIN stats
            WHERE s.topic_id<>? AND s.word_count>=10 AND s.term_count>0
            GROUP BY st.section_id ORDER BY bm25 DESC,st.section_id LIMIT ?
        )
        SELECT s.section_id,s.topic_id,t.title AS topic_title,s.section_no,s.heading,s.content,
               CASE WHEN e.embedding IS NULL OR CAST(? AS text) IS NULL THEN NULL
                    ELSE 1-POWER((e.embedding <-> CAST(? AS vector)),2)/2 END AS sim,
               r.bm25,r.terms
        FROM ranked r JOIN section s ON s.section_id=r.section_id
        JOIN topic t ON t.topic_id=s.topic_id
        LEFT JOIN section_embedding e ON e.section_id=r.section_id
        ORDER BY r.bm25 DESC,r.section_id
        