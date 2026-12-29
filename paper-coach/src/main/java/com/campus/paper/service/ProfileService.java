package com.campus.paper.service;

import com.campus.paper.dao.WritingDao;
import com.campus.paper.dto.Views;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 写作数据画像：进度、修改频率、导师反馈响应、协作分工与 AI 建议采纳率。
 *
 * 指标全部由既有表实时计算，不额外落库，避免画像与真实数据不一致。
 */
@Service
public class ProfileService {

    private final WritingDao dao;

    public ProfileService(WritingDao dao) {
        this.dao = dao;
    }

    public Views.Profile profile(long topicId) {
        WritingDao.TopicMeta meta = dao.topic(topicId);
        List<Views.SectionRow> sections = dao.sections(topicId);
        int words = sections.stream().mapToInt(Views.SectionRow::wordCount).sum();
        int written = (int) sections.stream()
                .filter(s -> s.content() != null && !s.content().isBlank()).count();

        List<Views.VersionRow> versions = dao.versions(topicId);
        List<Views.FeedbackRow> feedbacks = dao.feedbacks(topicId);
        int fbDone = (int) feedbacks.stream().filter(f -> f.status() == 1).count();
        List<Views.CommentRow> comments = dao.comments(topicId);
        int resolved = (int) comments.stream().filter(c -> c.resolved() == 1).count();
        int[] ai = dao.aiStats(topicId);
        List<Views.MilestoneRow> milestones = dao.milestones(topicId);
        int msDone = (int) milestones.stream().filter(m -> m.status() == 2).count();

        List<Views.ChangeStat> changes = changes(versions);
        List<Views.FeedbackRow> pending = feedbacks.stream()
                .filter(f -> f.status() == 0).limit(5).toList();

        return new Views.Profile(topicId, words, meta.targetWords(), written, sections.size(),
                versions.size(), feedbacks.size(), fbDone,
                feedbacks.isEmpty() ? 0.0 : Math.round(fbDone * 1000.0 / feedbacks.size()) / 10.0,
                comments.size(), resolved, ai[0], ai[1], msDone, milestones.size(),
                dao.writingLogs(topicId), changes, dao.memberLoad(topicId), pending);
    }

    /** 版本按时间升序，相邻字数差即该次提交的净增字数，反映修改频率与节奏。 */
    private static List<Views.ChangeStat> changes(List<Views.VersionRow> versions) {
        List<Views.VersionRow> asc = new ArrayList<>(versions);
        Collections.reverse(asc);
        List<Views.ChangeStat> out = new ArrayList<>();
        int prev = 0;
        for (Views.VersionRow v : asc) {
            String label = v.createdAt() != null && v.createdAt().length() >= 10
                    ? v.createdAt().substring(5, 10) : "";
            out.add(new Views.ChangeStat(label, 1, v.wordCount() - prev));
            prev = v.wordCount();
        }
        int from = Math.max(0, out.size() - 8);
        return out.subList(from, out.size());
    }
}
