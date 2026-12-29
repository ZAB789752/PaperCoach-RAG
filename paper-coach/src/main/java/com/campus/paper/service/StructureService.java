package com.campus.paper.service;

import com.campus.paper.dao.WritingDao;
import com.campus.paper.dto.Views;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 结构诊断：必备章节、章节编号连续性、空段落与字数达标情况。
 *
 * 规则编号：
 *   STR001 缺少摘要   STR002 缺少结论   STR003 缺少参考文献
 *   STR004 编号断档   STR005 正文段落为空   STR006 字数不足
 */
@Service
public class StructureService {

    private final WritingDao dao;

    public StructureService(WritingDao dao) {
        this.dao = dao;
    }

    public List<Views.IssueRow> diagnose(long topicId) {
        List<Views.SectionRow> sections = dao.sections(topicId);
        WritingDao.TopicMeta meta = dao.topic(topicId);
        List<Views.IssueRow> issues = new ArrayList<>();

        boolean hasAbstract = false;
        boolean hasConclusion = false;
        boolean hasRefSection = false;
        for (Views.SectionRow s : sections) {
            if (s.sectionType() == 1) {
                hasAbstract = true;
            }
            if (s.sectionType() == 3) {
                hasConclusion = true;
            }
            if (s.sectionType() == 4) {
                hasRefSection = true;
            }
        }
        if (!hasAbstract) {
            issues.add(new Views.IssueRow("STR001", 3, "缺少摘要章节", null, null));
        }
        if (!hasConclusion) {
            issues.add(new Views.IssueRow("STR002", 3, "缺少结论章节", null, null));
        }
        if (!hasRefSection) {
            issues.add(new Views.IssueRow("STR003", 3, "缺少参考文献章节", null, null));
        }

        // 一级章节编号：1、2、3……
        List<Views.SectionRow> level1 = sections.stream()
                .filter(s -> s.level() == 1 && s.sectionNo().matches("\\d+"))
                .toList();
        int expected = 1;
        for (Views.SectionRow s : level1) {
            int no = Integer.parseInt(s.sectionNo());
            if (no != expected) {
                issues.add(new Views.IssueRow("STR004", 2,
                        "一级章节编号不连续：期望 " + expected + "，实际 " + no,
                        s.sectionId(), s.sectionNo()));
            }
            expected = no + 1;
        }

        // 二级编号：同一章下 1、2、3……
        Map<String, List<Views.SectionRow>> byChapter = new LinkedHashMap<>();
        for (Views.SectionRow s : sections) {
            if (s.level() == 2 && s.sectionNo().matches("\\d+\\.\\d+")) {
                String chapter = s.sectionNo().split("\\.")[0];
                byChapter.computeIfAbsent(chapter, k -> new ArrayList<>()).add(s);
            }
        }
        for (Map.Entry<String, List<Views.SectionRow>> e : byChapter.entrySet()) {
            int exp = 1;
            for (Views.SectionRow s : e.getValue()) {
                int no = Integer.parseInt(s.sectionNo().split("\\.")[1]);
                if (no != exp) {
                    issues.add(new Views.IssueRow("STR004", 2,
                            "第 " + e.getKey() + " 章小节编号不连续：期望 " + e.getKey() + "." + exp
                                    + "，实际 " + s.sectionNo(),
                            s.sectionId(), s.sectionNo()));
                }
                exp = no + 1;
            }
        }

        for (Views.SectionRow s : sections) {
            if (s.level() == 2 && (s.content() == null || s.content().isBlank())) {
                issues.add(new Views.IssueRow("STR005", 2,
                        "段落 " + s.sectionNo() + " 正文为空", s.sectionId(), s.sectionNo()));
            }
        }

        int words = dao.totalWords(topicId);
        int target = meta.targetWords();
        if (words < target * 0.8) {
            issues.add(new Views.IssueRow("STR006", 2,
                    "全文 " + words + " 字，低于目标 " + target + " 字的 80%", null, null));
        }
        return issues;
    }
}
