package com.campus.paper.service;

import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SourceRetrievalTest {
    @Test void prioritizesEvidenceAndCapsContext() {
        var hits = AiService.retrieve("图书检索", "温室\n传感器\n音乐\n图书检索实验");
        assertEquals(List.of("图书检索实验", "温室", "传感器"), hits);
    }

    @Test void preservesEvidenceAcrossBoundary() {
        var hits = AiService.retrieve("图书检索", "水".repeat(799) + "图书检索");
        assertTrue(hits.getFirst().contains("图书检索"));
    }

    @Test void rejectsInvalidSources() {
        for (String input : List.of(" ", "水".repeat(30001)))
            assertThrows(IllegalArgumentException.class, () -> AiService.retrieve("图书", input));
    }

    @Test void requiresVerbatimQuoteWithinOnePassage() {
        var passages = List.of("图书检索效果", "实验结果");
        assertEquals("图书检索", AiService.verifiedQuote("图书检索", passages));
        for (String invalid : List.of("图书", "效果实验", "图书推荐", "水".repeat(161)))
            assertEquals("", AiService.verifiedQuote(invalid, passages));
    }
}
