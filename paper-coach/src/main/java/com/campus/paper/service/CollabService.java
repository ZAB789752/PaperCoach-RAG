package com.campus.paper.service;

import com.campus.paper.dao.WritingDao;
import com.campus.paper.dto.Views;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * 协作相关：导师反馈、章节评论批注、章节分工与里程碑状态。
 *
 * 反馈与评论都挂在具体章节上，处理状态只前进不删除，
 * 便于“导师反馈响应率”这类写作画像指标可复算。
 */
@Service
public class CollabService {

    private final WritingDao dao;

    public CollabService(WritingDao dao) {
        this.dao = dao;
    }

    // ---------------- 导师反馈 ----------------

    public List<Views.FeedbackRow> feedbacks(long topicId) {
        return dao.feedbacks(topicId);
    }

    @Transactional
    public Views.FeedbackRow addFeedback(long topicId, Long sectionId, Long teacherId,
                                         String content, Integer severity) {
        String c = require(content, 1000, "反馈内容");
        if (sectionId != null && dao.topicIdOfSection(sectionId) != topicId) {
            throw new IllegalArgumentException("章节不属于该选题");
        }
        int sev = severity == null ? 1 : severity;
        if (sev < 1 || sev > 3) {
            throw new IllegalArgumentException("严重程度只能是 1/2/3");
        }
        Long teacher = teacherId == null ? defaultTeacher() : teacherId;
        long id = dao.insertFeedback(topicId, sectionId, teacher, c, sev);
        dao.touchTopic(topicId);
        return dao.feedback(id);
    }

    @Transactional
    public void setFeedbackStatus(long feedbackId, int status) {
        if (status < 0 || status > 2) {
            throw new IllegalArgumentException("反馈状态只能是 0待处理 / 1已采纳 / 2已忽略");
        }
        dao.updateFeedbackStatus(feedbackId, status);
    }

    @Transactional
    public void deleteFeedback(long feedbackId) {
        dao.deleteFeedback(feedbackId);
    }

    // ---------------- 评论批注 ----------------

    public List<Views.CommentRow> comments(long topicId) {
        return dao.comments(topicId);
    }

    @Transactional
    public Views.CommentRow addComment(long topicId, Long sectionId, Long userId, String content) {
        if (sectionId == null) {
            throw new IllegalArgumentException("请选择要评论的章节");
        }
        if (dao.topicIdOfSection(sectionId) != topicId) {
            throw new IllegalArgumentException("章节不属于该选题");
        }
        String c = require(content, 1000, "评论内容");
        Long user = userId == null ? defaultStudent() : userId;
        long id = dao.insertComment(topicId, sectionId, user, c);
        dao.touchTopic(topicId);
        return dao.comment(id);
    }

    @Transactional
    public void setCommentResolved(long commentId, int resolved) {
        if (resolved != 0 && resolved != 1) {
            throw new IllegalArgumentException("resolved 只能是 0 或 1");
        }
        dao.updateCommentResolved(commentId, resolved);
    }

    @Transactional
    public void deleteComment(long commentId) {
        dao.deleteComment(commentId);
    }

    // ---------------- 分工与里程碑 ----------------

    @Transactional
    public void setOwner(long sectionId, Long ownerId) {
        dao.lockTopic(dao.topicIdOfSection(sectionId));
        if(ownerId!=null && dao.users().stream().noneMatch(u->u.userId()==ownerId && u.role()==1))
            throw new IllegalArgumentException("负责人必须是学生账号");
        dao.updateSectionOwner(sectionId, ownerId);
        dao.touchTopic(dao.topicIdOfSection(sectionId));
    }

    @Transactional
    public Views.CommentRow assignedComment(long sectionId, long actor,String text) {
        long topicId=dao.topicIdOfSection(sectionId);
        dao.lockTopic(topicId);
        dao.requireAssigned(sectionId,actor);
        return addComment(topicId,sectionId,actor,text);
    }

    public List<Views.MemberRow> users() {
        return dao.users();
    }

    @Transactional
    public void setMilestoneStatus(long milestoneId, int status) {
        if (status < 0 || status > 2) {
            throw new IllegalArgumentException("里程碑状态只能是 0/1/2");
        }
        dao.updateMilestoneStatus(milestoneId, status);
    }

    private Long defaultTeacher() {
        for (Views.MemberRow u : dao.users()) {
            if (u.role() == 2) {
                return u.userId();
            }
        }
        return 100L;
    }

    private Long defaultStudent() {
        for (Views.MemberRow u : dao.users()) {
            if (u.role() == 1) {
                return u.userId();
            }
        }
        return 1L;
    }

    private static String require(String s, int max, String label) {
        String v = s == null ? "" : s.trim();
        if (v.isEmpty()) {
            throw new IllegalArgumentException(label + "不能为空");
        }
        return v.length() > max ? v.substring(0, max) : v;
    }
}
