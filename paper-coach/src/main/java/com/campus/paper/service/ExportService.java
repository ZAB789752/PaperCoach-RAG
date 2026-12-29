package com.campus.paper.service;

import com.campus.paper.dao.WritingDao;
import com.campus.paper.dto.Views;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * 成稿导出：把章节、正文与参考文献拼装为 Markdown，
 * 便于直接粘贴到 Word 或转为 PDF。
 */
@Service
public class ExportService {

    private final WritingDao dao;

    public ExportService(WritingDao dao) {
        this.dao = dao;
    }

    public String markdown(long topicId) {
        WritingDao.TopicMeta meta = dao.topic(topicId);
        List<Views.SectionRow> sections = dao.sections(topicId);
        List<Views.RefRow> refs = dao.refs(topicId);

        StringBuilder sb = new StringBuilder();
        sb.append("# ").append(meta.title()).append("\n\n");
        sb.append("> 学生：").append(meta.student()).append("（").append(meta.studentNo()).append("）  \n");
        sb.append("> 课程：").append(meta.courseName()).append("  \n");
        sb.append("> 指导教师：").append(meta.advisor()).append("  \n");
        int words = sections.stream().mapToInt(Views.SectionRow::wordCount).sum();
        sb.append("> 字数：").append(words).append("  \n");
        sb.append("> 导出时间：")
                .append(LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")))
                .append("\n\n");

        for (Views.SectionRow s : sections) {
            if (s.sectionType() == 4) {
                continue;
            }
            if (s.level() == 1) {
                sb.append("## ").append(s.heading()).append("\n\n");
            } else {
                sb.append("### ").append(s.heading()).append("\n\n");
            }
            if (s.content() != null && !s.content().isBlank()) {
                sb.append(s.content()).append("\n\n");
            }
        }

        sb.append("## 参考文献\n\n");
        if (refs.isEmpty()) {
            sb.append("（未著录）\n");
        } else {
            for (Views.RefRow r : refs) {
                sb.append("[").append(r.refNo()).append("] ").append(r.rawText()).append("\n\n");
            }
        }
        return sb.toString();
    }
}
