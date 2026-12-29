package com.campus.paper.web;

import com.campus.paper.dto.Views;
import com.campus.paper.service.AiService;
import com.campus.paper.service.CitationService;
import com.campus.paper.service.CollabService;
import com.campus.paper.service.DocxExportService;
import com.campus.paper.service.DupCheckService;
import com.campus.paper.service.ExportService;
import com.campus.paper.service.FormatCheckService;
import com.campus.paper.service.OutlineService;
import com.campus.paper.service.PdfExportService;
import com.campus.paper.service.ProfileService;
import com.campus.paper.service.ReferenceService;
import com.campus.paper.service.StructureService;
import com.campus.paper.service.TopicService;
import com.campus.paper.service.VersionService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api")
public class PaperController {

    @org.springframework.beans.factory.annotation.Autowired
    private com.campus.paper.service.IndexMaintenance maintenance;

    @PostMapping("/admin/repair-vectors")
    public Map<String,Integer> repairVectors() { return maintenance.repairVectors(); }

    private final TopicService topicService;
    private final DupCheckService dupCheckService;
    private final CitationService citationService;
    private final FormatCheckService formatCheckService;
    private final StructureService structureService;
    private final ExportService exportService;
    private final AiService aiService;
    private final OutlineService outlineService;
    private final ReferenceService referenceService;
    private final CollabService collabService;
    private final VersionService versionService;
    private final ProfileService profileService;
    private final DocxExportService docxExportService;
    private final PdfExportService pdfExportService;
    private final com.campus.paper.dao.WritingDao writingDao;

    public PaperController(TopicService topicService, DupCheckService dupCheckService,
                           CitationService citationService, FormatCheckService formatCheckService,
                           StructureService structureService, ExportService exportService,
                           AiService aiService, OutlineService outlineService,
                           ReferenceService referenceService, CollabService collabService,
                           VersionService versionService, ProfileService profileService,
                           DocxExportService docxExportService, PdfExportService pdfExportService,
                           com.campus.paper.dao.WritingDao writingDao) {
        this.topicService = topicService;
        this.dupCheckService = dupCheckService;
        this.citationService = citationService;
        this.formatCheckService = formatCheckService;
        this.structureService = structureService;
        this.exportService = exportService;
        this.aiService = aiService;
        this.outlineService = outlineService;
        this.referenceService = referenceService;
        this.collabService = collabService;
        this.versionService = versionService;
        this.profileService = profileService;
        this.docxExportService = docxExportService;
        this.pdfExportService = pdfExportService;
        this.writingDao = writingDao;
    }

    @GetMapping("/health")
    public Map<String, Object> health() {
        return Map.of("status", "ok", "service", "paper-coach");
    }

    @GetMapping("/topics")
    public List<Views.TopicCard> topics() {
        var current=Access.actor();
        return topicService.list().stream().filter(t -> current.role()!=1 || t.studentNo().equals(current.no())).toList();
    }

    @GetMapping("/topics/{id}")
    public Views.TopicDetail detail(@PathVariable("id") long id) {
        return topicService.detail(id);
    }

    @PostMapping("/topics")
    public Map<String, Object> createTopic(@RequestBody Views.TopicForm form) {
        Access.owner(form.studentId());
        return Map.of("topicId", topicService.create(form));
    }

    @PutMapping("/topics/{id}")
    public Map<String, Object> updateTopic(@PathVariable("id") long id,
                                           @RequestBody Views.TopicForm form) {
        Access.owner(form.studentId());
        topicService.update(id, form);
        return Map.of("topicId", id);
    }

    @DeleteMapping("/topics/{id}")
    public Map<String, Object> deleteTopic(@PathVariable("id") long id) {
        topicService.delete(id);
        return Map.of("deleted", id);
    }

    @GetMapping("/topics/{id}/template")
    public Views.FormatTemplate template(@PathVariable("id") long id) {
        return topicService.template(id);
    }

    @PutMapping("/topics/{id}/template")
    public Views.FormatTemplate saveTemplate(@PathVariable("id") long id,
                                             @RequestBody Views.TemplateForm form) {
        return topicService.saveTemplate(id, form);
    }

    @PutMapping("/sections/{id}")
    public Views.SectionRow saveSection(@PathVariable("id") long id,
                                        @RequestParam(value = "embed", defaultValue = "true")
                                        boolean embed,
                                        @RequestBody Map<String, String> body) {
        if(!body.containsKey("revision") || body.get("content")==null) throw new IllegalArgumentException("缺少正文或版本号，请刷新");
        return topicService.saveSection(id,body.get("content"),embed,Long.parseLong(body.get("revision")),Access.actor().id(),false);
    }

    @PostMapping("/topics/{id}/dup-check")
    public Views.DupReport dupCheck(@PathVariable("id") long id,
                                    @RequestParam(value = "high", required = false) Double high,
                                    @RequestParam(value = "low", required = false) Double low) {
        return dupCheckService.check(id, high, low);
    }

    @PostMapping("/topics/{id}/citation-check")
    public Views.CitationReport citationCheck(@PathVariable("id") long id) {
        return citationService.verify(id);
    }

    @PostMapping("/topics/{id}/format-check")
    public Map<String, Object> formatCheck(@PathVariable("id") long id) {
        List<Views.IssueRow> issues = formatCheckService.check(id);
        return Map.of("count", issues.size(), "issues", issues);
    }

    @GetMapping("/topics/{id}/structure")
    public Map<String, Object> structure(@PathVariable("id") long id) {
        List<Views.IssueRow> issues = structureService.diagnose(id);
        return Map.of("count", issues.size(), "issues", issues);
    }

    // ---------------- 提纲 ----------------

    @GetMapping("/topics/{id}/outline")
    public List<Views.OutlineNode> outline(@PathVariable("id") long id) {
        return outlineService.tree(id);
    }

    @PostMapping("/topics/{id}/outline")
    public Map<String, Object> addOutline(@PathVariable("id") long id,
                                          @RequestBody OutlineAdd body) {
        long nodeId = outlineService.add(id, body.parentId(), body.title(), body.note());
        return Map.of("nodeId", nodeId);
    }

    @PutMapping("/outline/{nodeId}")
    public Map<String, Object> renameOutline(@PathVariable("nodeId") long nodeId,
                                             @RequestBody OutlineAdd body) {
        outlineService.rename(nodeId, body.title(), body.note());
        return Map.of("nodeId", nodeId);
    }

    @DeleteMapping("/outline/{nodeId}")
    public Map<String, Object> deleteOutline(@PathVariable("nodeId") long nodeId) {
        outlineService.delete(nodeId);
        return Map.of("nodeId", nodeId);
    }

    @PostMapping("/topics/{id}/outline/move")
    public Map<String, Object> moveOutline(@PathVariable("id") long id,
                                           @RequestBody OutlineMove body) {
        outlineService.move(id, body.nodeId(), body.parentId(), body.index());
        return Map.of("ok", true);
    }

    @PostMapping("/topics/{id}/outline/apply")
    public Views.OutlineApply applyOutline(@PathVariable("id") long id) {
        return outlineService.apply(id);
    }

    @PostMapping("/topics/{id}/outline/version")
    public Views.OutlineVersion saveOutlineVersion(@PathVariable("id") long id) {
        return outlineService.saveVersion(id);
    }

    // ---------------- 参考文献 ----------------

    @GetMapping("/topics/{id}/references")
    public List<Views.RefRow> references(@PathVariable("id") long id) {
        return referenceService.list(id);
    }

    @PostMapping("/topics/{id}/references")
    public Views.RefRow addReference(@PathVariable("id") long id,
                                     @RequestBody RefBody body) {
        return referenceService.create(id, body.toInput());
    }

    @PutMapping("/references/{refId}")
    public Views.RefRow updateReference(@PathVariable("refId") long refId,
                                        @RequestBody RefBody body) {
        return referenceService.update(refId, body.toInput());
    }

    @DeleteMapping("/references/{refId}")
    public Map<String, Object> deleteReference(@PathVariable("refId") long refId) {
        referenceService.delete(refId);
        return Map.of("refId", refId);
    }

    @PostMapping("/topics/{id}/references/format")
    public Map<String, Object> formatReferences(@PathVariable("id") long id) {
        return Map.of("count", referenceService.formatAll(id));
    }

    @PostMapping("/topics/{id}/references/renumber")
    public Map<String, Object> renumberReferences(@PathVariable("id") long id) {
        return Map.of("count", referenceService.renumber(id));
    }

    // ---------------- 导师反馈 / 评论 / 分工 ----------------

    @GetMapping("/topics/{id}/feedback")
    public List<Views.FeedbackRow> feedbacks(@PathVariable("id") long id) {
        return collabService.feedbacks(id);
    }

    @PostMapping("/topics/{id}/feedback")
    public Views.FeedbackRow addFeedback(@PathVariable("id") long id,
                                         @RequestBody FeedbackBody body) {
        return collabService.addFeedback(id, body.sectionId(), Access.author(body.teacherId()),
                body.content(), body.severity());
    }

    @PostMapping("/feedback/{feedbackId}/status")
    public Map<String, Object> feedbackStatus(@PathVariable("feedbackId") long feedbackId,
                                              @RequestBody StatusBody body) {
        int status = body.status() == null ? 0 : body.status();
        collabService.setFeedbackStatus(feedbackId, status);
        return Map.of("feedbackId", feedbackId, "status", status);
    }

    @DeleteMapping("/feedback/{feedbackId}")
    public Map<String, Object> deleteFeedback(@PathVariable("feedbackId") long feedbackId) {
        collabService.deleteFeedback(feedbackId);
        return Map.of("feedbackId", feedbackId);
    }

    @GetMapping("/topics/{id}/comments")
    public List<Views.CommentRow> comments(@PathVariable("id") long id) {
        return collabService.comments(id);
    }

    @PostMapping("/topics/{id}/comments")
    public Views.CommentRow addComment(@PathVariable("id") long id,
                                       @RequestBody CommentBody body) {
        return collabService.addComment(id, body.sectionId(), Access.author(body.userId()), body.content());
    }

    @PostMapping("/comments/{commentId}/resolve")
    public Map<String, Object> resolveComment(@PathVariable("commentId") long commentId,
                                              @RequestBody StatusBody body) {
        int resolved = body.resolved() == null ? 1 : body.resolved();
        collabService.setCommentResolved(commentId, resolved);
        return Map.of("commentId", commentId, "resolved", resolved);
    }

    @DeleteMapping("/comments/{commentId}")
    public Map<String, Object> deleteComment(@PathVariable("commentId") long commentId) {
        collabService.deleteComment(commentId);
        return Map.of("commentId", commentId);
    }

    @PutMapping("/sections/{id}/owner")
    public Map<String, Object> sectionOwner(@PathVariable("id") long id,
                                            @RequestBody StatusBody body) {
        collabService.setOwner(id, body.ownerId());
        return Map.of("sectionId", id, "ownerId", body.ownerId() == null ? 0 : body.ownerId());
    }

    @PutMapping("/sections/{id}/assign")
    public Map<String,Object> assign(@PathVariable("id") long id,@RequestBody Map<String,String> body) {
        long target=writingDao.studentByNumber(body.getOrDefault("studentNo","").trim());
        collabService.setOwner(id,target);
        return Map.of("sectionId",id,"ownerId",target);
    }

    @GetMapping("/assigned")
    public List<Views.SectionRow> assigned() {
        return writingDao.assignments(Access.actor().id());
    }

    @PutMapping("/assigned/{id}")
    public Views.SectionRow editAssigned(@PathVariable("id") long id,@RequestBody Map<String,String> body) {
        if(body.get("content")==null) throw new IllegalArgumentException("缺少正文");
        return topicService.saveSection(id,body.get("content"),true,Long.parseLong(body.get("revision")),
                Access.actor().id(),true);
    }

    @PostMapping("/assigned/{id}/comments")
    public Views.CommentRow commentAssigned(@PathVariable("id") long id,@RequestBody Map<String,String> body) {
        return collabService.assignedComment(id,Access.actor().id(),body.get("content"));
    }

    @GetMapping("/users")
    public List<Views.MemberRow> users() {
        var current=Access.actor();
        return collabService.users().stream().filter(u -> current.role()!=1 || u.role()==2 || u.userId()==current.id()).toList();
    }

    @PostMapping("/milestones/{id}/status")
    public Map<String, Object> milestoneStatus(@PathVariable("id") long id,
                                               @RequestBody StatusBody body) {
        int status = body.status() == null ? 0 : body.status();
        collabService.setMilestoneStatus(id, status);
        return Map.of("milestoneId", id, "status", status);
    }

    // ---------------- 版本 ----------------

    @PostMapping("/topics/{id}/version")
    public Views.VersionRow saveVersion(@PathVariable("id") long id,
                                        @RequestBody(required = false) Map<String, String> body) {
        String summary = body == null ? null : body.get("summary");
        return versionService.saveAs(id, summary,Access.actor().id());
    }

    @GetMapping("/topics/{id}/versions/{no}/diff")
    public Views.VersionDiff versionDiff(@PathVariable("id") long id,
                                         @PathVariable("no") int no,
                                         @RequestParam(value = "from", required = false)
                                         Integer from) {
        return versionService.diff(id, no, from);
    }

    @PostMapping("/topics/{id}/versions/{no}/rollback")
    public Views.RollbackResult rollback(@PathVariable("id") long id,
                                         @PathVariable("no") int no) {
        return versionService.rollback(id, no,Access.actor().id());
    }

    // ---------------- 写作画像 ----------------

    @GetMapping("/topics/{id}/profile")
    public Views.Profile profile(@PathVariable("id") long id) {
        return profileService.profile(id);
    }

    // ---------------- AI 写作辅助 ----------------

    @PostMapping("/topics/{id}/ai-structure")
    public Views.AiFinding aiStructure(@PathVariable("id") long id) {
        return aiService.diagnoseStructure(id);
    }

    @PostMapping("/sections/{id}/ai-polish")
    public Views.AiPolish aiPolish(@PathVariable("id") long id) {
        return aiService.polish(id);
    }

    @PostMapping("/topics/{id}/ai-citation")
    public Views.AiCitationReview aiCitation(@PathVariable("id") long id,
                                             @RequestParam(value = "low", defaultValue = "0.30") double low,
                                             @RequestParam(value = "high", defaultValue = "0.60") double high) {
        return aiService.reviewCitations(id, low, high);
    }

    @PostMapping("/topics/{id}/ai-source")
    public AiService.SourceCheck checkSource(@PathVariable("id") long id,@RequestBody AiService.SourceRequest body) {
        return aiService.checkSource(id,body);
    }

    @GetMapping("/topics/{id}/ai-suggestions")
    public List<Views.AiSuggestionRow> aiSuggestions(@PathVariable("id") long id) {
        return aiService.history(id);
    }

    @PostMapping("/ai-suggestions/{id}/status")
    public Map<String, Object> aiStatus(@PathVariable("id") long id,
                                        @RequestBody Map<String, Integer> body) {
        int status = body.getOrDefault("status", 0);
        aiService.updateStatus(id, status);
        return Map.of("id", id, "status", status);
    }

    // ---------------- 导出 ----------------

    @GetMapping("/topics/{id}/export")
    public ResponseEntity<byte[]> export(@PathVariable("id") long id) {
        String md = exportService.markdown(id);
        String name = URLEncoder.encode("课程报告_" + id + ".md", StandardCharsets.UTF_8)
                .replace("+", "%20");
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename*=UTF-8''" + name)
                .contentType(new MediaType("text", "markdown", StandardCharsets.UTF_8))
                .body(md.getBytes(StandardCharsets.UTF_8));
    }

    @GetMapping("/topics/{id}/export.docx")
    public ResponseEntity<byte[]> exportDocx(@PathVariable("id") long id) {
        byte[] bytes = docxExportService.docx(id);
        String name = URLEncoder.encode("课程报告_" + id + ".docx", StandardCharsets.UTF_8)
                .replace("+", "%20");
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename*=UTF-8''" + name)
                .contentType(MediaType.parseMediaType(
                        "application/vnd.openxmlformats-officedocument.wordprocessingml.document"))
                .body(bytes);
    }

    @GetMapping("/topics/{id}/export.pdf")
    public ResponseEntity<byte[]> exportPdf(@PathVariable("id") long id) {
        byte[] bytes = pdfExportService.pdf(id);
        String name = URLEncoder.encode("课程报告_" + id + ".pdf", StandardCharsets.UTF_8)
                .replace("+", "%20");
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename*=UTF-8''" + name)
                .contentType(MediaType.APPLICATION_PDF)
                .body(bytes);
    }

    // ---------------- 请求体 ----------------

    public record OutlineAdd(Long parentId, String title, String note) {
    }

    public record OutlineMove(long nodeId, Long parentId, int index) {
    }

    public record RefBody(String refType, String authors, String title, String source,
                          Integer pubYear, String volume, String pages, String doi, String url,
                          String rawText, Integer isForeign) {

        ReferenceService.RefInput toInput() {
            return new ReferenceService.RefInput(refType, authors, title, source, pubYear,
                    volume, pages, doi, url, rawText, isForeign);
        }
    }

    public record FeedbackBody(Long sectionId, Long teacherId, String content, Integer severity) {
    }

    public record CommentBody(Long sectionId, Long userId, String content) {
    }

    public record StatusBody(Integer status, Integer resolved, Long ownerId) {
    }

    /**
     * 重建全部段落的词项倒排明细。
     * BM25 排序依赖 section_term，历史数据（含通过脚本直接导入的章节）需要首次回填一次。
     */
    @org.springframework.web.bind.annotation.PostMapping("/admin/rebuild-terms")
    public java.util.Map<String, Object> rebuildTerms() {
        int[] r = writingDao.rebuildAllTerms();
        java.util.Map<String, Object> m = new java.util.LinkedHashMap<>();
        m.put("sections", r[0]);
        m.put("terms", r[1]);
        return m;
    }
}

