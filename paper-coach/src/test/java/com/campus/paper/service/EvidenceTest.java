package com.campus.paper.service;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;

class EvidenceTest {
    @Test void marker(){assertEquals("乙[1]",AiService.claimAt("甲[1]。乙[1]。",1,2));}
    @Test void missing(){assertThrows(IllegalArgumentException.class,()->AiService.claimAt("甲[10]。",1,1));}
    @Test void bounds(){assertThrows(IllegalArgumentException.class,()->AiService.retrieve("甲","乙".repeat(30001)));}
    @Test void evidence(){
        var v=AiService.retrieve("先检索再排序[1]","火车站\n树木\n鸟类\n先检索再排序。");
        assertEquals(3,v.size());
        assertEquals("先检索再排序。",v.getFirst());
        assertEquals("检索再排序",AiService.verifiedQuote("检索再排序",v));
    }
    @Test void rejectFabricated(){assertEquals("",AiService.verifiedQuote("提升百分之九十",List.of("提升百分之十")));}
    @Test void noCrossSpan(){assertEquals("",AiService.verifiedQuote("多个章节",List.of("多个","章节")));}
}
