package com.campus.paper.service;

import com.campus.paper.dao.WritingDao;
import com.campus.paper.dto.Views;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;


class OverlapTest {
    static final class Fixture extends WritingDao {
        Views.SectionRow row;
        Candidate vector,keyword;
        Fixture(){super(null);}
        public List<Views.SectionRow> sections(long t){return List.of(row);}
        public Map<Long,float[]> embeddings(long t){return vector==null?Map.of():Map.of(1L,new float[]{1,0});}
        public Map<Integer,Long> refIds(long t){return Map.of();}
        public List<Candidate> vectorTop(long t,String v,int limit){return vector==null?List.of():List.of(vector);}
        public List<Candidate> keywordTop(long t,String terms,String v,int limit){return keyword==null?List.of():List.of(keyword);}
        public long saveReport(long t,double h,int n,int w,double r,double m,long ms,List<Views.DupHitRow> rows,String mode){return 1;}
    }

    @Test void noExcerptCount() {
        var t=new TextOverlap("甲".repeat(100));
        for (int n:new int[]{0,9,10,20}) {
            var b=t.compare("乙".repeat(100-n)+"甲".repeat(n));
            // 来源中的连续重复窗口不能被反复利用。
            assertEquals(n<10?0:n,b.cardinality());
        }
    }

    @Test void actualServiceBoundary() {
        StringBuilder chars=new StringBuilder();
        for(int i=0;i<100;i++) chars.append((char)(0x5200+i));
        String text=chars.toString();
        for(int n:new int[]{0,9,10,20}){
            Fixture dao=new Fixture();
            var row=new Views.SectionRow(1,null,"1","正文",1,text,100,1,2,null,null,0);
            dao.row=row;
            
            var c=new WritingDao.Candidate(2,2,"来源","1","段落",text.substring(0,n)+"乙".repeat(100-n),0.93,0,"");
            dao.vector=c;
            var check=new DupCheckService(dao,x->new float[]{1,0},new TextKit(),0.88,0.8,5);
            var r=check.check(1,null,null);
            assertEquals(n<10?0:n,r.dupWords());
            assertEquals(n<10?0:n/100d,r.dupRate());
            assertEquals(1,r.hitCount());
        }
    }

    @Test void unionAcrossSources() {
        var t=new TextOverlap("一二三四五六七八九十甲乙丙丁戊己庚辛壬癸");
        t.include(t.compare("一二三四五六七八九十甲乙"));
        t.include(t.compare("九十甲乙丙丁戊己庚辛壬癸"));
        assertEquals(20,t.count());
    }

    @Test void separatedRuns(){
        var t=new TextOverlap("一二三四五六七八九十中间不同甲乙丙丁戊己庚辛壬癸");
        assertEquals(20,t.compare("一二三四五六七八九十改写甲乙丙丁戊己庚辛壬癸").cardinality());
    }

    @Test void numbersAndLatinAreNotCharacters(){
        var t=new TextOverlap("one two three four five six seven eight nine ten");
        assertEquals(10,t.size());
        assertEquals(10,t.compare("ONE two three four five six seven eight nine ten.").cardinality());
        assertEquals(0,t.compare("onetwothreefourfivesixseveneightnineten").cardinality());
    }

    @Test void citationScope(){
        String a="一二三四五六七八九十";
        for(String marker:List.of("[1]","[7]","。后一句[1]")){
            var t=new TextOverlap(a+marker);
            assertTrue(t.citation(t.compare(a),Set.of(1)).contains(marker.equals("[1]")?"已有":marker.equals("[7]")?"无效":"未标注"));
        }
    }

    @Test void longTokenAndTail(){
        TextKit kit=new TextKit();
        assertEquals("结尾",kit.searchText("a".repeat(300)+" 结尾"));
        assertTrue(kit.termsCsv("abcdefghijklmnopqrstuvwxyz 测试中文分词全篇覆盖尾部",4).endsWith("尾部"));
    }

    @Test void missingEmbeddingStillMatches(){
        var dao=new Fixture();
        String text="完整的文字重合不依赖语义向量";
        dao.row=new Views.SectionRow(1,null,"1","段",1,text,14,1,2,null,null,0);
        var c=new WritingDao.Candidate(2,2,"来源","2","章",text,null,8.5,"重合");
        dao.keyword=c;
        var service=new DupCheckService(dao,x->{throw new IllegalStateException();},new TextKit(),.88,.8,5);
        var r=service.check(1,null,null);
        assertEquals(1.0,r.dupRate());
        assertFalse(r.hits().getFirst().evidence().vectorAvailable());
    }

    @Test void positionsUseUnitsNotBytes(){
        var t=new TextOverlap("开头，ONE two three four five six seven eight nine ten。另起一行。一二三四五六七八九十");
        var spans=t.spans(t.compare("one two three four five six seven eight nine ten。甲。一二三四五六七八九十"));
        assertEquals(2,spans.size());
        assertEquals(new Views.MatchSpan(3,12,"ONE two three four five six seven eight nine ten"),spans.getFirst());
        assertEquals(new Views.MatchSpan(17,26,"一二三四五六七八九十"),spans.getLast());
    }
    @Test void spansIncludeLateMatches(){
        var t=new TextOverlap("甲".repeat(900)+"一二三四五六七八九十");
        var spans=t.spans(t.compare("一二三四五六七八九十"));
        assertEquals(901,spans.getFirst().first());
        assertEquals(910,spans.getFirst().last());
        assertTrue(t.spans(new BitSet()).isEmpty());
    }
    @Test void fullLengthSampling(){
        var kit=new TextKit();
        var body="开始"+"甲".repeat(9000)+"末尾";
        var text=kit.searchText(body);
        assertEquals(4000,text.split(" ").length);
        assertTrue(text.startsWith("开始 ") && text.endsWith(" 末尾"));
        assertTrue(kit.termsCsv(body,192).contains("末尾"));
    }
    @Test void supplementaryHan(){
        var kit=new TextKit();
        assertEquals("甲𠀀 𠀀乙",kit.searchText("甲𠀀乙"));
        assertEquals("甲…",kit.clip("甲𠀀乙",2));
        assertEquals(3,kit.wordCount("甲𠀀乙"));
        assertEquals("中文 文分 分词 a_b 42",kit.searchText("中文分词 A_B 42"));
    }
    @Test void reportSnapshot(){
        var old=new Views.SectionRow(1,null,"1","正文",1,"内容",2,1,2,null,null,3);
        var newer=new Views.SectionRow(1,null,"1","正文",1,"修改",2,1,2,null,null,4);
        var c=WritingDao.CheckContext.of("双路检索",.9123,.731,100,List.of(old),Map.of(1,8L));
        var parsed=WritingDao.CheckContext.decode(c.encode());
        assertEquals(c,parsed);
        assertFalse(parsed.changed(List.of(old),Map.of(1,8L)));
        assertTrue(parsed.changed(List.of(newer),Map.of(1,8L)));
        assertTrue(parsed.changed(List.of(old),Map.of()));
        assertTrue(parsed.changed(List.of(),Map.of(1,8L)));
        assertTrue(parsed.label(true).contains("历史"));
        assertNull(WritingDao.CheckContext.decode("旧版记录"));
    }
    @Test void oneBodyOnlyOneSlot(){
        var dao=new Fixture();
        var body="一二三四五六七八九十";
        dao.row=new Views.SectionRow(1,null,"1","段",1,body,10,1,2,null,null,0);
        dao.keyword=new WritingDao.Candidate(2,2,"甲","2","章",body,1d,2,"一二");
        dao.vector=new WritingDao.Candidate(3,3,"乙","1","章",body,1d,0,"");
        var r=new DupCheckService(dao,x->new float[]{1,0},new TextKit(),.88,.8,5).check(1,null,null);
        assertEquals(1,r.hitCount());
        assertEquals(10,r.dupWords());
        assertEquals(1,r.hits().getFirst().evidence().spans().size());
    }
}
