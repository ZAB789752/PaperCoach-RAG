package com.campus.paper.service;

import com.campus.paper.dao.WritingDao;
import com.campus.paper.dto.Views;
import com.campus.paper.embedding.EmbeddingClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class TopicService {

    private final WritingDao dao;
    private final EmbeddingClient embeddingClient;
    private final TextKit textKit;
    private final TemplateService templateService;
    private final VersionService versions;
    private final double high;
    private final double low;

    public TopicService(WritingDao dao, EmbeddingClient embeddingClient, TextKit textKit,
                        TemplateService templateService,VersionService versions,
                        @Value("${check.dup.high:0.88}") double high,
                        @Value("${check.dup.medium:0.80}") double low) {
        this.dao = dao;
        this.embeddingClient = embeddingClient;
        this.textKit = textKit;
        this.templateService = templateService;
        this.versions=versions;
        this.high = high;
        this.low = low;
    }

    public List<Views.TopicCard> list() {
        return dao.topics();
    }

    /**
     * 新增选题。新选题默认带开题/初稿/定稿三个里程碑，
     * 避免刚建完就进入一个没有任何进度结构的空页面。
     */
    @Transactional
    public long create(Views.TopicForm form) {
        String title = requireTitle(form.title());
        long studentId = form.studentId() == null ? 0L : form.studentId();
        if (studentId <= 0) {
            throw new IllegalArgumentException("请选择学生");
        }
        int status = checkStatus(form.status());
        int words = checkWords(form.targetWords());
        String field = requireField(form.field());
        String course = blank(form.courseName()) ? "综合课程设计II" : form.courseName().trim();
        long id = dao.insertTopic(studentId, title, field, course,
                trim(form.advisor()), words, status);

        java.time.LocalDate today = java.time.LocalDate.now();
        dao.insertMilestone(id, "开题", today.plusDays(7));
        dao.insertMilestone(id, "初稿", today.plusDays(21));
        dao.insertMilestone(id, "定稿", today.plusDays(42));
        return id;
    }

    @Transactional
    public void update(long topicId, Views.TopicForm form) {
        WritingDao.TopicMeta meta = dao.topic(topicId);
        String title = requireTitle(form.title());
        long studentId = form.studentId() == null ? 0L : form.studentId();
        if (studentId <= 0) {
            throw new IllegalArgumentException("请选择学生");
        }
        int status = checkStatus(form.status());
        int words = checkWords(form.targetWords());
        String field = requireField(form.field());
        String course = blank(form.courseName()) ? meta.courseName() : form.courseName().trim();
        dao.updateTopic(topicId, studentId, title, field, course,
                trim(form.advisor()), words, status);
    }

    @Transactional
    public void delete(long topicId) {
        dao.topic(topicId);
        dao.deleteTopic(topicId);
    }

    private static String requireTitle(String title) {
        if (blank(title)) {
            throw new IllegalArgumentException("题目不能为空");
        }
        String t = title.trim();
        if (t.length() > 200) {
            throw new IllegalArgumentException("题目不能超过 200 字");
        }
        return t;
    }

    /** 研究方向是选题的必填信息，不能为空。 */
    private static String requireField(String field) {
        if (blank(field)) {
            throw new IllegalArgumentException("研究方向不能为空");
        }
        String f = field.trim();
        if (f.length() > 50) {
            throw new IllegalArgumentException("研究方向不能超过 50 字");
        }
        return f;
    }

    private static int checkStatus(Integer status) {
        int s = status == null ? 0 : status;
        if (s < 0 || s > 4) {
            throw new IllegalArgumentException("进度状态需在 0–4 之间");
        }
        return s;
    }

    private static int checkWords(Integer words) {
        int w = words == null ? 6000 : words;
        if (w < 1000 || w > 50000) {
            throw new IllegalArgumentException("目标字数需在 1000–50000 之间");
        }
        return w;
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }

    private static String trim(String s) {
        return blank(s) ? null : s.trim();
    }

    public Views.TopicDetail detail(long topicId) {
        WritingDao.TopicMeta meta = dao.topic(topicId);
        List<Views.SectionRow> sections = dao.sections(topicId);
        List<Views.RefRow> refs = dao.refs(topicId);
        int words = sections.stream().mapToInt(Views.SectionRow::wordCount).sum();
        int secCnt = (int) sections.stream()
                .filter(s -> s.content() != null && !s.content().isBlank()).count();
        return new Views.TopicDetail(meta.topicId(), meta.title(), meta.student(), meta.studentNo(),
                meta.field(), meta.advisor(), meta.courseName(), meta.targetWords(), meta.status(),
                meta.outline(), words, secCnt, refs.size(), sections, refs, dao.citations(topicId),
                dao.versions(topicId), dao.milestones(topicId), dao.writingLogs(topicId),
                dao.latestCheck(topicId, high, low), templateService.get(topicId));
    }

    public Views.FormatTemplate template(long topicId) {
        dao.topic(topicId);
        return templateService.get(topicId);
    }

    public Views.FormatTemplate saveTemplate(long topicId, Views.TemplateForm form) {
        dao.topic(topicId);
        Views.FormatTemplate t = templateService.save(topicId, form);
        dao.touchTopic(topicId);
        return t;
    }

    @Transactional
    public Views.SectionRow saveSection(long sectionId,String content,boolean embed,long revision,long actor,boolean assigned) {
        long topicId=dao.topicIdOfSection(sectionId);
        dao.lockTopic(topicId);
        if(assigned) dao.requireAssigned(sectionId,actor);
        Views.SectionRow old = dao.section(sectionId);
        String text = content == null ? "" : content;
        boolean changed=!java.util.Objects.toString(old.content(),"").equals(text);
        if(old.revision()!=revision) throw new org.springframework.dao.OptimisticLockingFailureException("请刷新正文");
        if(changed && dao.nextVersionNo(topicId)==1) {
            versions.saveAs(topicId,"首次修改前的基线",0);
        }
        int wc = textKit.wordCount(text);
        if(changed) dao.updateSection(sectionId, text, wc, textKit.searchText(old.heading() + " " + text),revision);
        if (embed && !text.isBlank()) {
            float[] vec;
            try { vec=embeddingClient.embed(old.heading()+"\n"+text); }
            catch(RuntimeException unavailable) { vec=null; }
            if(vec!=null) dao.upsertEmbedding(sectionId, "bge-m3", textKit.vectorLiteral(vec));
        }
        if(changed) {
            versions.saveAs(topicId, (assigned?"协作保存":"自动保存")+" · 第 "+old.sectionNo()+" 节",actor);
            dao.touchTopic(topicId);
        }
        return dao.section(sectionId);
    }
}
