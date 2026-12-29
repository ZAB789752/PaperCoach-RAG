package com.campus.paper.service;

import com.campus.paper.dao.WritingDao;
import com.campus.paper.dto.Views;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Word 成稿导出（.docx）。
 *
 * 不引入 POI，直接按 OOXML 规范拼装最小包：正文使用 Heading1-3 样式，
 * 目录用 TOC 域，并在 settings.xml 中打开 updateFields，
 * Word/WPS 打开时更新域即可得到带页码的目录。
 */
@Service
public class DocxExportService {

    private static final String W_NS = "http://schemas.openxmlformats.org/wordprocessingml/2006/main";
    private static final String R_NS = "http://schemas.openxmlformats.org/officeDocument/2006/relationships";

    private final WritingDao dao;
    private final TemplateService templateService;

    public DocxExportService(WritingDao dao, TemplateService templateService) {
        this.dao = dao;
        this.templateService = templateService;
    }

    public byte[] docx(long topicId) {
        WritingDao.TopicMeta meta = dao.topic(topicId);
        List<Views.SectionRow> sections = dao.sections(topicId);
        List<Views.RefRow> refs = dao.refs(topicId);
        int words = sections.stream().mapToInt(Views.SectionRow::wordCount).sum();
        Views.FormatTemplate tpl = templateService.get(topicId);
        int lineTwips = (int) Math.round(tpl.lineSpacing() * 240);
        int marginTop = (int) Math.round(tpl.marginTop() * 567);
        int marginLeft = (int) Math.round(tpl.marginLeft() * 567);

        StringBuilder b = new StringBuilder();
        b.append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>");
        b.append("<w:document xmlns:w=\"").append(W_NS).append("\" xmlns:r=\"")
                .append(R_NS).append("\"><w:body>");

        b.append(p("Title", "center", run(meta.title(), 44, true, null)));
        b.append(p("Meta", "center", run("学生：" + nz(meta.student()) + "（" + nz(meta.studentNo())
                + "）", 21, false, "595959")));
        b.append(p("Meta", "center", run("课程：" + nz(meta.courseName()) + "　指导教师："
                + nz(meta.advisor()), 21, false, "595959")));
        b.append(p("Meta", "center", run("研究方向：" + nz(meta.field()) + "　全文字数："
                + words + "　导出时间：" + LocalDateTime.now()
                .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")), 21, false, "595959")));

        b.append(pageBreak());
        b.append(p("TOCHeading", "center", run("目　录", 32, true, null)));
        b.append("""
                <w:p><w:pPr><w:jc w:val="left"/></w:pPr>
                <w:r><w:fldChar w:fldCharType="begin" w:dirty="true"/></w:r>
                <w:r><w:instrText xml:space="preserve"> TOC \\o "1-3" \\h \\z \\u </w:instrText></w:r>
                <w:r><w:fldChar w:fldCharType="separate"/></w:r>
                <w:r><w:rPr><w:color w:val="808080"/></w:rPr><w:t>目录将自动生成；若未显示，请按 Ctrl+A 后按 F9 更新域</w:t></w:r>
                <w:r><w:fldChar w:fldCharType="end"/></w:r></w:p>
                """);
        b.append(pageBreak());

        for (Views.SectionRow s : sections) {
            if (s.sectionType() == 4) {
                continue;
            }
            int level = Math.max(1, Math.min(3, s.level()));
            String heading = headingText(s);
            b.append(p("Heading" + level, "left", run(heading, level == 1 ? 32 : 28, true, null)));
            String content = s.content();
            if (content != null && !content.isBlank()) {
                for (String line : content.split("\\r?\\n")) {
                    if (!line.isBlank()) {
                        b.append(p("BodyText", "both", run(line.trim(), 24, false, null)));
                    }
                }
            }
        }

        b.append(pageBreak());
        b.append(p("Heading1", "left", run("参考文献", 32, true, null)));
        if (refs.isEmpty()) {
            b.append(p("BodyText", "left", run("（未著录）", 24, false, null)));
        } else {
            for (Views.RefRow r : refs) {
                String raw = r.rawText() == null ? "" : r.rawText();
                b.append(p("RefItem", "left", run("[" + r.refNo() + "] " + raw, 21, false, null)));
            }
        }

        b.append("""
                <w:sectPr>
                  <w:footerReference w:type="default" r:id="rIdFooter"/>
                """).append("<w:pgSz w:w=\"11906\" w:h=\"16838\"/>")
                .append("<w:pgMar w:top=\"").append(marginTop)
                .append("\" w:right=\"1418\" w:bottom=\"1440\" w:left=\"").append(marginLeft)
                .append("\" w:header=\"851\" w:footer=\"992\" w:gutter=\"0\"/>")
                .append("""
                </w:sectPr>
                </w:body></w:document>
                """);

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(out, StandardCharsets.UTF_8)) {
            put(zip, "[Content_Types].xml", contentTypes());
            put(zip, "_rels/.rels", rootRels());
            put(zip, "word/document.xml", b.toString());
            put(zip, "word/styles.xml", styles(lineTwips));
            put(zip, "word/settings.xml", settings());
            put(zip, "word/footer1.xml", footer(tpl.pageNumber()));
            put(zip, "word/_rels/document.xml.rels", documentRels());
            put(zip, "docProps/core.xml", core(meta));
            put(zip, "docProps/app.xml", app());
        } catch (IOException e) {
            throw new IllegalStateException("生成 Word 失败: " + e.getMessage(), e);
        }
        return out.toByteArray();
    }

    // ---------------- 片段 ----------------

    /** 标题里通常已带编号，避免导出成“1 1 引言”。 */
    private static String headingText(Views.SectionRow s) {
        String no = nz(s.sectionNo()).trim();
        String h = nz(s.heading()).trim();
        if (no.isEmpty()) {
            return h;
        }
        return h.startsWith(no + " ") ? h : no + " " + h;
    }

    private static String p(String style, String jc, String runs) {
        return "<w:p><w:pPr><w:pStyle w:val=\"" + style + "\"/>"
                + (jc == null ? "" : "<w:jc w:val=\"" + jc + "\"/>")
                + "</w:pPr>" + runs + "</w:p>";
    }

    private static String run(String text, int halfPoint, boolean bold, String color) {
        StringBuilder r = new StringBuilder("<w:r><w:rPr>");
        if (bold) {
            r.append("<w:b/>");
        }
        if (color != null) {
            r.append("<w:color w:val=\"").append(color).append("\"/>");
        }
        r.append("<w:sz w:val=\"").append(halfPoint).append("\"/>");
        r.append("<w:szCs w:val=\"").append(halfPoint).append("\"/>");
        r.append("</w:rPr><w:t xml:space=\"preserve\">").append(esc(text)).append("</w:t></w:r>");
        return r.toString();
    }

    private static String pageBreak() {
        return "<w:p><w:r><w:br w:type=\"page\"/></w:r></w:p>";
    }

    private static String esc(String s) {
        if (s == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '&' -> sb.append("&amp;");
                case '<' -> sb.append("&lt;");
                case '>' -> sb.append("&gt;");
                case '"' -> sb.append("&quot;");
                case '\'' -> sb.append("&apos;");
                default -> {
                    if (c < 0x20 && c != '\t' && c != '\n' && c != '\r') {
                        sb.append(' ');
                    } else {
                        sb.append(c);
                    }
                }
            }
        }
        return sb.toString();
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }

    private static void put(ZipOutputStream zip, String name, String content) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(content.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }

    // ---------------- 包内固定部件 ----------------

    private static String contentTypes() {
        return """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
                  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
                  <Default Extension="xml" ContentType="application/xml"/>
                  <Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>
                  <Override PartName="/word/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.styles+xml"/>
                  <Override PartName="/word/settings.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.settings+xml"/>
                  <Override PartName="/word/footer1.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.footer+xml"/>
                  <Override PartName="/docProps/core.xml" ContentType="application/vnd.openxmlformats-package.core-properties+xml"/>
                  <Override PartName="/docProps/app.xml" ContentType="application/vnd.openxmlformats-officedocument.extended-properties+xml"/>
                </Types>
                """;
    }

    private static String rootRels() {
        return """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/>
                  <Relationship Id="rId2" Type="http://schemas.openxmlformats.org/package/2006/relationships/metadata/core-properties" Target="docProps/core.xml"/>
                  <Relationship Id="rId3" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/extended-properties" Target="docProps/app.xml"/>
                </Relationships>
                """;
    }

    private static String documentRels() {
        return """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                  <Relationship Id="rIdStyles" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>
                  <Relationship Id="rIdSettings" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/settings" Target="settings.xml"/>
                  <Relationship Id="rIdFooter" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/footer" Target="footer1.xml"/>
                </Relationships>
                """;
    }

    private static String settings() {
        return """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <w:settings xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
                  <w:updateFields w:val="true"/>
                  <w:defaultTabStop w:val="420"/>
                  <w:compat/>
                </w:settings>
                """;
    }

    /** 页脚：模板开启页码时插入 PAGE 域，否则留空段落占位。 */
    private static String footer(boolean pageNumber) {
        if (!pageNumber) {
            return """
                    <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                    <w:ftr xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
                      <w:p><w:pPr><w:jc w:val="center"/></w:pPr></w:p>
                    </w:ftr>
                    """;
        }
        return """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <w:ftr xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
                  <w:p><w:pPr><w:jc w:val="center"/></w:pPr>
                    <w:r><w:fldChar w:fldCharType="begin"/></w:r>
                    <w:r><w:instrText xml:space="preserve"> PAGE </w:instrText></w:r>
                    <w:r><w:fldChar w:fldCharType="separate"/></w:r>
                    <w:r><w:t>1</w:t></w:r>
                    <w:r><w:fldChar w:fldCharType="end"/></w:r>
                  </w:p>
                </w:ftr>
                """;
    }

    private static String styles(int line) {
        return """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <w:styles xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
                  <w:docDefaults>
                    <w:rPrDefault><w:rPr>
                      <w:rFonts w:ascii="Times New Roman" w:hAnsi="Times New Roman" w:eastAsia="宋体"/>
                      <w:sz w:val="24"/><w:szCs w:val="24"/>
                    </w:rPr></w:rPrDefault>
                    <w:pPrDefault><w:pPr>
                      <w:spacing w:line="%d" w:lineRule="auto"/>
                    </w:pPr></w:pPrDefault>
                  </w:docDefaults>
                  <w:style w:type="paragraph" w:default="1" w:styleId="Normal">
                    <w:name w:val="Normal"/><w:qFormat/>
                  </w:style>
                  <w:style w:type="paragraph" w:styleId="Title">
                    <w:name w:val="Title"/><w:basedOn w:val="Normal"/><w:qFormat/>
                    <w:pPr><w:jc w:val="center"/><w:spacing w:before="240" w:after="240"/></w:pPr>
                    <w:rPr><w:rFonts w:eastAsia="黑体"/><w:b/><w:sz w:val="44"/><w:szCs w:val="44"/></w:rPr>
                  </w:style>
                  <w:style w:type="paragraph" w:styleId="Meta">
                    <w:name w:val="Meta"/><w:basedOn w:val="Normal"/>
                    <w:pPr><w:jc w:val="center"/><w:spacing w:after="60"/></w:pPr>
                    <w:rPr><w:color w:val="595959"/><w:sz w:val="21"/><w:szCs w:val="21"/></w:rPr>
                  </w:style>
                  <w:style w:type="paragraph" w:styleId="TOCHeading">
                    <w:name w:val="TOC Heading"/><w:basedOn w:val="Normal"/>
                    <w:pPr><w:jc w:val="center"/><w:spacing w:after="240"/></w:pPr>
                    <w:rPr><w:rFonts w:eastAsia="黑体"/><w:b/><w:sz w:val="32"/><w:szCs w:val="32"/></w:rPr>
                  </w:style>
                  <w:style w:type="paragraph" w:styleId="Heading1">
                    <w:name w:val="heading 1"/><w:basedOn w:val="Normal"/><w:qFormat/>
                    <w:pPr>
                      <w:keepNext/><w:spacing w:before="240" w:after="120"/>
                      <w:outlineLvl w:val="0"/>
                    </w:pPr>
                    <w:rPr><w:rFonts w:eastAsia="黑体"/><w:b/><w:sz w:val="32"/><w:szCs w:val="32"/></w:rPr>
                  </w:style>
                  <w:style w:type="paragraph" w:styleId="Heading2">
                    <w:name w:val="heading 2"/><w:basedOn w:val="Normal"/><w:qFormat/>
                    <w:pPr>
                      <w:keepNext/><w:spacing w:before="180" w:after="90"/>
                      <w:outlineLvl w:val="1"/>
                    </w:pPr>
                    <w:rPr><w:rFonts w:eastAsia="黑体"/><w:b/><w:sz w:val="28"/><w:szCs w:val="28"/></w:rPr>
                  </w:style>
                  <w:style w:type="paragraph" w:styleId="Heading3">
                    <w:name w:val="heading 3"/><w:basedOn w:val="Normal"/><w:qFormat/>
                    <w:pPr>
                      <w:keepNext/><w:spacing w:before="120" w:after="60"/>
                      <w:outlineLvl w:val="2"/>
                    </w:pPr>
                    <w:rPr><w:rFonts w:eastAsia="黑体"/><w:b/><w:sz w:val="24"/><w:szCs w:val="24"/></w:rPr>
                  </w:style>
                  <w:style w:type="paragraph" w:styleId="BodyText">
                    <w:name w:val="Body Text"/><w:basedOn w:val="Normal"/>
                    <w:pPr>
                      <w:spacing w:line="%d" w:lineRule="auto" w:after="0"/>
                      <w:ind w:firstLine="480"/>
                      <w:jc w:val="both"/>
                    </w:pPr>
                  </w:style>
                  <w:style w:type="paragraph" w:styleId="RefItem">
                    <w:name w:val="Reference Item"/><w:basedOn w:val="Normal"/>
                    <w:pPr>
                      <w:spacing w:line="300" w:lineRule="auto" w:after="60"/>
                      <w:ind w:left="420" w:hanging="420"/>
                      <w:jc w:val="left"/>
                    </w:pPr>
                    <w:rPr><w:sz w:val="21"/><w:szCs w:val="21"/></w:rPr>
                  </w:style>
                </w:styles>
                """.formatted(line, line);
    }

    private static String core(WritingDao.TopicMeta meta) {
        return """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <cp:coreProperties xmlns:cp="http://schemas.openxmlformats.org/package/2006/metadata/core-properties"
                    xmlns:dc="http://purl.org/dc/elements/1.1/">
                  <dc:title>%s</dc:title>
                  <dc:creator>%s</dc:creator>
                  <cp:lastModifiedBy>paper-coach</cp:lastModifiedBy>
                </cp:coreProperties>
                """.formatted(esc(meta.title()), esc(meta.student()));
    }

    private static String app() {
        return """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <Properties xmlns="http://schemas.openxmlformats.org/officeDocument/2006/extended-properties">
                  <Application>paper-coach</Application>
                </Properties>
                """;
    }
}
