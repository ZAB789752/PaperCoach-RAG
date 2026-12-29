package com.campus.paper.service;

import com.campus.paper.dao.WritingDao;
import com.campus.paper.embedding.EmbeddingClient;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import java.util.Map;

/** 旧数据和演示数据的初始化。网络调用在锁外进行，写入时核对版本。 */
@Service
public class IndexMaintenance implements ApplicationRunner {
    private final WritingDao dao;
    private final JdbcTemplate db;
    private final TransactionTemplate tx;
    private final EmbeddingClient client;
    private final TextKit kit;

    IndexMaintenance(WritingDao dao, JdbcTemplate db, TransactionTemplate tx, EmbeddingClient client,TextKit kit) {
        this.dao=dao;this.db=db;this.tx=tx;this.client=client;this.kit=kit;
    }
    @Override public void run(ApplicationArguments args) {
        int count=db.queryForObject("""
            SELECT count(*) FROM section s LEFT JOIN
                 (SELECT section_id,sum(tf) AS cnt FROM section_term GROUP BY section_id) x
                 ON x.section_id=s.section_id
            WHERE s.term_count<>coalesce(x.cnt,0) OR (s.content IS NOT NULL AND s.term_count=0)
            """,Integer.class);
        if(count>0) dao.rebuildAllTerms();
    }

    public synchronized Map<String,Integer> repairVectors() {
        var ids=db.queryForList("""
                SELECT s.section_id FROM section s LEFT JOIN section_embedding e
                ON e.section_id=s.section_id WHERE e.section_id IS NULL AND s.word_count>0
                ORDER BY s.section_id
                """,Long.class);
        int updated=0;
        for(long id:ids) {
            var s=dao.section(id);
            String literal=kit.vectorLiteral(client.embed(s.heading()+"\n"+s.content()));
            if(Boolean.TRUE.equals(tx.execute(status->{
                var current=db.queryForList("SELECT revision FROM section WHERE section_id=? FOR UPDATE",Long.class,id);
                if(current.isEmpty() || current.getFirst()!=s.revision())return false;
                dao.upsertEmbedding(id,"bge-m3",literal);
                return true;
            }))) updated++;
        }
        return Map.of("missing",ids.size(),"updated",updated);
    }
}
