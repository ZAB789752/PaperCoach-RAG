package com.campus.paper.service;

import com.campus.paper.dao.WritingDao;
import com.campus.paper.dto.Views;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;

/**
 * 格式模板参数读写。
 *
 * 模板参数只有一份，格式检查、Word 导出、PDF 导出都读它，
 * 保证“检查用的标准”和“导出的结果”不会各说各话。
 */
@Service
public class TemplateService {

    private final WritingDao dao;
    private final ObjectMapper om = new ObjectMapper();

    public TemplateService(WritingDao dao) {
        this.dao = dao;
    }

    public Views.FormatTemplate get(long topicId) {
        String json = dao.formatTemplate(topicId);
        if (json == null || json.isBlank()) {
            return Views.FormatTemplate.DEFAULT;
        }
        try {
            return om.readValue(json, Views.FormatTemplate.class);
        } catch (Exception e) {
            return Views.FormatTemplate.DEFAULT;
        }
    }

    public Views.FormatTemplate save(long topicId, Views.TemplateForm form) {
        Views.FormatTemplate old = get(topicId);
        double ls = form.lineSpacing() == null ? old.lineSpacing() : form.lineSpacing();
        int fs = form.bodyFontSize() == null ? old.bodyFontSize() : form.bodyFontSize();
        boolean pn = form.pageNumber() == null ? old.pageNumber() : form.pageNumber();
        double mt = form.marginTop() == null ? old.marginTop() : form.marginTop();
        double ml = form.marginLeft() == null ? old.marginLeft() : form.marginLeft();
        if (ls < 1.0 || ls > 3.0) {
            throw new IllegalArgumentException("行距需在 1.0–3.0 倍之间");
        }
        if (fs < 9 || fs > 16) {
            throw new IllegalArgumentException("正文字号需在 9–16 磅之间");
        }
        if (mt < 1.0 || mt > 5.0 || ml < 1.0 || ml > 5.0) {
            throw new IllegalArgumentException("页边距需在 1.0–5.0 厘米之间");
        }
        Views.FormatTemplate t = new Views.FormatTemplate(
                Math.round(ls * 100) / 100.0, fs, pn,
                Math.round(mt * 100) / 100.0, Math.round(ml * 100) / 100.0);
        try {
            dao.updateFormatTemplate(topicId, om.writeValueAsString(t));
        } catch (Exception e) {
            throw new IllegalStateException("保存模板参数失败：" + e.getMessage(), e);
        }
        return t;
    }
}
