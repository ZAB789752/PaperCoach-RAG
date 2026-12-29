package com.campus.paper.service;

import com.campus.paper.dao.WritingDao;
import com.campus.paper.dto.Views;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 著录格式与排版规范检查。
 *
 * 规则编号与教学中的检查表一一对应：
 *   REF001 文献类型标识缺失      REF002 期刊缺少起止页码
 *   REF003 出版年缺失            CITE01 著者-出版年制与顺序编码制混用
 *   FMT001  图表编号未采用章-序  PARA01 段落过长
 *   FMT002  行距与模板要求不一致 FMT003 未启用途页脚页码
 *   FMT004  标题层级跳跃         FMT005 章节编号层级与标题级别不一致
 *
 * FMT002/FMT003 读的是选题自己的格式模板参数，导出 Word/PDF 用的是同一份参数，
 * 所以“检查结论”和“导出成稿”不会互相矛盾。
 */
@Service
public class FormatCheckService {

    private static final Pattern TYPE = Pattern.compile(
            "\\[(M|J|C|D|P|S|N|R/OL|EB/OL|J/OL|C/OL)]");
    private static final Pattern PAGES = Pattern.compile("\\d+\\s*[-–]\\s*\\d+");
    private static final Pattern AUTHOR_YEAR = Pattern.compile(
            "[（(][\\p{IsHan}A-Za-z·\\s]{2,20}[，,]\\s*(19|20)\\d{2}\\s*[）)]");
    private static final Pattern FIG_TABLE = Pattern.compile("(图|表)\\s*(\\d+)(?![\\d\\-])");

    /** 学校模板要求：正文 1.5 倍行距、每页标注页码。 */
    private static final double REQUIRED_LINE_SPACING = 1.5;

    private final WritingDao dao;
    private final TemplateService templateService;

    public FormatCheckService(WritingDao dao, TemplateService templateService) {
        this.dao = dao;
        this.templateService = templateService;
    }

    public List<Views.IssueRow> check(long topicId) {
        List<Views.IssueRow> issues = new ArrayList<>();
        Views.FormatTemplate tpl = templateService.get(topicId);

        if (Math.abs(tpl.lineSpacing() - REQUIRED_LINE_SPACING) > 0.01) {
            issues.add(new Views.IssueRow("FMT002", 2,
                    "模板行距为 " + fmt(tpl.lineSpacing()) + " 倍，学校模板要求 "
                            + fmt(REQUIRED_LINE_SPACING) + " 倍", null, null));
        }
        if (!tpl.pageNumber()) {
            issues.add(new Views.IssueRow("FMT003", 3,
                    "未启用页脚页码，定稿要求每页标注页码", null, null));
        }

        for (Views.RefRow ref : dao.refs(topicId)) {
            String raw = ref.rawText() == null ? "" : ref.rawText();
            if (!TYPE.matcher(raw).find()) {
                issues.add(new Views.IssueRow("REF001", 3,
                        "文献 [" + ref.refNo() + "] 缺少文献类型标识（如 [J]/[M]/[C]）",
                        null, null));
            }
            if (raw.contains("[J]") && !PAGES.matcher(raw).find()) {
                issues.add(new Views.IssueRow("REF002", 2,
                        "期刊文献 [" + ref.refNo() + "] 缺少起止页码",
                        null, null));
            }
            if (ref.pubYear() == null) {
                issues.add(new Views.IssueRow("REF003", 3,
                        "文献 [" + ref.refNo() + "] 缺少出版年", null, null));
            }
        }

        boolean hasLevel2 = false;
        for (Views.SectionRow s : dao.sections(topicId)) {
            String content = s.content();
            if (s.sectionType() == 4) {
                continue;
            }
            if (s.level() == 1) {
                hasLevel2 = false;
            } else if (s.level() == 2) {
                hasLevel2 = true;
            } else if (s.level() == 3 && !hasLevel2) {
                issues.add(new Views.IssueRow("FMT004", 2,
                        "小节 [" + nz(s.sectionNo()) + "] 前面没有二级标题，标题层级出现跳跃",
                        s.sectionId(), s.sectionNo()));
            }

            String no = s.sectionNo() == null ? "" : s.sectionNo().trim();
            if (!no.isEmpty()) {
                int depth = no.split("\\.").length;
                if (depth != s.level()) {
                    issues.add(new Views.IssueRow("FMT005", 1,
                            "章节 [" + no + "] 编号为 " + depth + " 段，但标题级别是 "
                                    + s.level() + " 级", s.sectionId(), s.sectionNo()));
                }
            }

            if (content == null || content.isBlank()) {
                continue;
            }
            Matcher ay = AUTHOR_YEAR.matcher(content);
            if (ay.find()) {
                issues.add(new Views.IssueRow("CITE01", 2,
                        "正文使用了著者-出版年制引用“" + ay.group() + "”，与顺序编码制不一致",
                        s.sectionId(), s.sectionNo()));
            }
            Matcher ft = FIG_TABLE.matcher(content);
            if (ft.find()) {
                issues.add(new Views.IssueRow("FMT001", 1,
                        "图表编号“" + ft.group() + "”未采用“章-序”格式（如 图2-1）",
                        s.sectionId(), s.sectionNo()));
            }
            if (s.level() == 2 && s.wordCount() > 600) {
                issues.add(new Views.IssueRow("PARA01", 1,
                        "段落 " + s.sectionNo() + " 共 " + s.wordCount() + " 字，建议拆分",
                        s.sectionId(), s.sectionNo()));
            }
        }

        dao.clearFormatIssues(topicId);
        for (Views.IssueRow i : issues) {
            dao.insertFormatIssue(topicId, i.sectionId(), i.ruleCode(), i.severity(), i.message());
        }
        return issues;
    }

    private static String fmt(double v) {
        return String.valueOf(Math.round(v * 100) / 100.0);
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }
}
