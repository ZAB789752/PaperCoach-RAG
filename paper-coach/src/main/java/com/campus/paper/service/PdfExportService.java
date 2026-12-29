package com.campus.paper.service;

import com.campus.paper.dao.WritingDao;
import com.campus.paper.dto.Views;
import com.lowagie.text.Chunk;
import com.lowagie.text.Document;
import com.lowagie.text.Font;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.pdf.BaseFont;
import com.lowagie.text.pdf.ColumnText;
import com.lowagie.text.pdf.PdfContentByte;
import com.lowagie.text.pdf.PdfPageEventHelper;
import com.lowagie.text.pdf.PdfWriter;
import com.lowagie.text.pdf.draw.DottedLineSeparator;
import org.springframework.stereotype.Service;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * PDF 成稿导出。
 *
 * 采用两遍排版：第一遍只为拿到每个标题落在第几页，
 * 第二遍带着真实页码生成目录，因此目录页码与正文一致。
 * 版式参数（行距、字号、页边距、页脚页码）统一取自选题的格式模板配置。
 */
@Service
public class PdfExportService {

    /** 中文字体候选：优先系统宋体/黑体，最后退回 PDF 标准中文字体。 */
    private static final String[] BODY_FONTS = {
            "C:/Windows/Fonts/simsun.ttc,0", "C:/Windows/Fonts/msyh.ttc,0", "STSong-Light"};
    private static final String[] HEAD_FONTS = {
            "C:/Windows/Fonts/simhei.ttf", "C:/Windows/Fonts/msyhbd.ttc,0", "STSong-Light"};

    private static final Color GRAY = new Color(89, 89, 89);

    private final WritingDao dao;
    private final TemplateService templateService;

    public PdfExportService(WritingDao dao, TemplateService templateService) {
        this.dao = dao;
        this.templateService = templateService;
    }

    public byte[] pdf(long topicId) {
        WritingDao.TopicMeta meta = dao.topic(topicId);
        List<Views.SectionRow> sections = dao.sections(topicId);
        List<Views.RefRow> refs = dao.refs(topicId);
        Views.FormatTemplate tpl = templateService.get(topicId);

        BaseFont body = loadFont(BODY_FONTS);
        BaseFont head = loadFont(HEAD_FONTS);

        Map<Long, Integer> pageOf = new HashMap<>();
        // 第一遍：空目录占位，仅采集标题页码，保证两遍分页一致
        render(meta, sections, refs, tpl, body, head, new ByteArrayOutputStream(), pageOf);

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        render(meta, sections, refs, tpl, body, head, out, pageOf);
        return out.toByteArray();
    }

    private void render(WritingDao.TopicMeta meta, List<Views.SectionRow> sections,
                        List<Views.RefRow> refs, Views.FormatTemplate tpl,
                        BaseFont bodyFont, BaseFont headFont,
                        OutputStream out, Map<Long, Integer> pageOf) {
        float fs = tpl.bodyFontSize();
        float leading = fs * (float) tpl.lineSpacing() * 1.2f;
        Font body = new Font(bodyFont, fs, Font.NORMAL);
        Font small = new Font(bodyFont, fs - 1.5f, Font.NORMAL, GRAY);

        Document doc = new Document(PageSize.A4,
                cm(tpl.marginLeft()), cm(2.0), cm(tpl.marginTop()), cm(2.0));
        try {
            PdfWriter writer = PdfWriter.getInstance(doc, out);
            if (tpl.pageNumber()) {
                writer.setPageEvent(new FooterEvent(bodyFont, fs - 2));
            }
            doc.open();

            // 封面
            Paragraph title = new Paragraph(meta.title(), new Font(headFont, 20, Font.BOLD));
            title.setAlignment(Paragraph.ALIGN_CENTER);
            title.setSpacingBefore(140);
            title.setLeading(32);
            doc.add(title);

            doc.add(metaLine("课程：" + nz(meta.courseName()), small, 28));
            doc.add(metaLine("学生：" + nz(meta.student()) + "（" + nz(meta.studentNo()) + "）", small, 6));
            doc.add(metaLine("指导教师：" + nz(meta.advisor()), small, 6));
            doc.add(metaLine("研究方向：" + nz(meta.field()), small, 6));
            doc.add(metaLine("全文字数："
                    + sections.stream().mapToInt(Views.SectionRow::wordCount).sum()
                    + "　导出时间：" + LocalDateTime.now()
                    .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")), small, 6));

            // 目录
            doc.newPage();
            Paragraph tocTitle = new Paragraph("目　录", new Font(headFont, 16, Font.BOLD));
            tocTitle.setAlignment(Paragraph.ALIGN_CENTER);
            tocTitle.setSpacingAfter(18);
            doc.add(tocTitle);

            Font tocFont = new Font(bodyFont, fs, Font.NORMAL);
            for (Views.SectionRow s : headings(sections)) {
                if (s.level() > 3) {
                    continue;
                }
                Paragraph p = new Paragraph();
                p.setFirstLineIndent(0);
                p.setLeading(fs * 1.9f);
                p.setIndentationLeft((s.level() - 1) * 14f);
                p.add(new Chunk(headingText(s), tocFont));
                p.add(new Chunk(new DottedLineSeparator()));
                p.add(new Chunk(String.valueOf(pageOf.getOrDefault(s.sectionId(), 0)), tocFont));
                doc.add(p);
            }

            // 正文
            doc.newPage();
            Font h1 = new Font(headFont, fs + 4, Font.BOLD);
            Font h2 = new Font(headFont, fs + 2, Font.BOLD);
            Font h3 = new Font(headFont, fs + 1, Font.BOLD);
            for (Views.SectionRow s : sections) {
                if (s.sectionType() == 4) {
                    continue;
                }
                pageOf.put(s.sectionId(), writer.getPageNumber());
                int level = Math.max(1, Math.min(3, s.level()));
                Paragraph hp = new Paragraph(headingText(s),
                        level == 1 ? h1 : level == 2 ? h2 : h3);
                hp.setSpacingBefore(level == 1 ? 14 : 10);
                hp.setSpacingAfter(6);
                hp.setLeading(fs * 1.8f);
                doc.add(hp);

                String content = s.content();
                if (content == null || content.isBlank()) {
                    continue;
                }
                for (String line : content.split("\\r?\\n")) {
                    if (line.isBlank()) {
                        continue;
                    }
                    Paragraph p = new Paragraph(line.trim(), body);
                    p.setLeading(leading);
                    p.setFirstLineIndent(fs * 2);
                    p.setAlignment(Paragraph.ALIGN_JUSTIFIED);
                    p.setSpacingAfter(0);
                    doc.add(p);
                }
            }

            // 参考文献
            doc.newPage();
            Paragraph refTitle = new Paragraph("参考文献", h1);
            refTitle.setSpacingAfter(10);
            doc.add(refTitle);
            Font refFont = new Font(bodyFont, fs - 1.5f, Font.NORMAL);
            for (Views.RefRow r : refs) {
                Paragraph p = new Paragraph(
                        "[" + r.refNo() + "] " + nz(r.rawText()), refFont);
                p.setLeading((fs - 1.5f) * 1.6f);
                p.setIndentationLeft(24);
                p.setFirstLineIndent(-24);
                p.setSpacingAfter(4);
                doc.add(p);
            }
            if (refs.isEmpty()) {
                doc.add(new Paragraph("（未著录）", refFont));
            }

            doc.close();
        } catch (Exception e) {
            throw new IllegalStateException("导出 PDF 失败：" + e.getMessage(), e);
        }
    }

    private static List<Views.SectionRow> headings(List<Views.SectionRow> sections) {
        List<Views.SectionRow> list = new ArrayList<>();
        for (Views.SectionRow s : sections) {
            if (s.sectionType() != 4) {
                list.add(s);
            }
        }
        return list;
    }

    private static Paragraph metaLine(String text, Font font, float spacing) {
        Paragraph p = new Paragraph(text, font);
        p.setAlignment(Paragraph.ALIGN_CENTER);
        p.setSpacingBefore(spacing);
        p.setSpacingAfter(0);
        return p;
    }

    /** 标题文本：章节标题里可能已带编号，避免出现“1 1 引言”。 */
    private static String headingText(Views.SectionRow s) {
        String no = s.sectionNo() == null ? "" : s.sectionNo().trim();
        String h = nz(s.heading()).trim();
        if (no.isEmpty()) {
            return h;
        }
        return h.startsWith(no + " ") ? h : no + " " + h;
    }

    private static float cm(double v) {
        return (float) v * 28.3465f;
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }

    private BaseFont loadFont(String[] candidates) {
        for (String name : candidates) {
            try {
                return name.endsWith("Light")
                        ? BaseFont.createFont(name, "UniGB-UCS2-H", BaseFont.NOT_EMBEDDED)
                        : BaseFont.createFont(name, BaseFont.IDENTITY_H, BaseFont.EMBEDDED);
            } catch (Exception ignored) {
                // 换下一个候选
            }
        }
        throw new IllegalStateException("导出 PDF 失败：未找到可用的中文字体");
    }

    /** 页脚页码：居中的“第 N 页”。 */
    private static class FooterEvent extends PdfPageEventHelper {
        private final Font font;

        FooterEvent(BaseFont bf, float size) {
            this.font = new Font(bf, size, Font.NORMAL, GRAY);
        }

        @Override
        public void onEndPage(PdfWriter writer, Document document) {
            PdfContentByte cb = writer.getDirectContent();
            String text = "第 " + writer.getPageNumber() + " 页";
            ColumnText.showTextAligned(cb, com.lowagie.text.Element.ALIGN_CENTER,
                    new com.lowagie.text.Phrase(text, font),
                    (document.left() + document.right()) / 2, document.bottom() - 12, 0);
        }
    }
}
