package com.campus.paper.service;

import com.campus.paper.dao.WritingDao;
import com.campus.paper.dto.Views;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 树形提纲：章节 / 小节 / 要点。
 *
 * 层级与编号不单独存储“路径”，而是由 parent_id 与同级 order_no 推导，
 * 每次移动后整棵树统一重排（level、order_no、node_no），避免拖动后编号错乱。
 */
@Service
public class OutlineService {

    /** 提纲最多四层，超过后正文层级难以用 Word 标题样式表达。 */
    private static final int MAX_LEVEL = 4;

    private final WritingDao dao;

    public OutlineService(WritingDao dao) {
        this.dao = dao;
    }

    public List<Views.OutlineNode> tree(long topicId) {
        return build(load(topicId));
    }

    @Transactional
    public long add(long topicId, Long parentId, String title, String note) {
        String t = requireTitle(title);
        List<WritingDao.OutlineNodeRow> rows = load(topicId);
        WritingDao.OutlineNodeRow parent = parentId == null ? null : find(rows, parentId);
        if (parentId != null && parent == null) {
            throw new IllegalArgumentException("父节点不存在");
        }
        int level = parent == null ? 1 : parent.level() + 1;
        if (level > MAX_LEVEL) {
            throw new IllegalArgumentException("提纲最多支持 " + MAX_LEVEL + " 层");
        }
        int order = 0;
        for (WritingDao.OutlineNodeRow r : rows) {
            if (sameParent(r.parentId(), parentId)) {
                order = Math.max(order, r.orderNo() + 1);
            }
        }
        long id = dao.insertOutlineNode(topicId, parentId, t, trimNote(note), level, order, "?");
        renumber(topicId);
        dao.advanceTopicStatus(topicId, 1);
        dao.touchTopic(topicId);
        return id;
    }

    @Transactional
    public void rename(long nodeId, String title, String note) {
        dao.updateOutlineNode(nodeId, requireTitle(title), trimNote(note));
    }

    @Transactional
    public void delete(long nodeId) {
        dao.deleteOutlineNode(nodeId);
    }

    /**
     * 移动节点：parentId 为空表示移到根，index 为同级目标位置。
     * 先做环检测，再整树重排，保证不会出现自己成为自己祖先。
     */
    @Transactional
    public void move(long topicId, long nodeId, Long parentId, int index) {
        List<WritingDao.OutlineNodeRow> rows = load(topicId);
        if (find(rows, nodeId) == null) {
            throw new IllegalArgumentException("节点不存在");
        }
        if (parentId != null) {
            if (parentId == nodeId) {
                throw new IllegalArgumentException("不能把节点移动到自身之下");
            }
            if (isDescendant(rows, parentId, nodeId)) {
                throw new IllegalArgumentException("不能把节点移动到自己的子节点之下");
            }
        }

        List<Node> nodes = toNodes(rows);
        Map<Long, List<Node>> children = group(nodes);
        Node target = nodes.stream().filter(n -> n.id == nodeId).findFirst().orElseThrow();
        List<Node> oldSiblings = children.get(target.parentId);
        if (oldSiblings != null) {
            oldSiblings.remove(target);
        }
        List<Node> siblings = children.computeIfAbsent(parentId, k -> new ArrayList<>());
        int pos = Math.max(0, Math.min(index, siblings.size()));
        siblings.add(pos, target);

        List<WritingDao.OutlineNodeRow> updated = new ArrayList<>();
        renumber(children, children.get(null), null, 1, "", updated);
        dao.batchUpdateOutlineNodes(updated);
    }

    /** 用提纲覆盖章节结构：缺失的章节新建，已关联的章节更新标题、层级与顺序。 */
    @Transactional
    public Views.OutlineApply apply(long topicId) {
        List<WritingDao.OutlineNodeRow> rows = load(topicId);
        if (rows.isEmpty()) {
            throw new IllegalArgumentException("提纲为空，无法生成章节");
        }
        List<Node> nodes = toNodes(rows);
        Map<Long, List<Node>> children = group(nodes);
        List<Node> preorder = new ArrayList<>();
        flatten(children, children.get(null), preorder);

        Map<Long, Views.SectionRow> existing = new HashMap<>();
        for (Views.SectionRow s : dao.sections(topicId)) {
            existing.put(s.sectionId(), s);
        }

        Map<Long, Long> nodeToSection = new HashMap<>();
        Set<Long> used = new HashSet<>();
        List<Long> ordered = new ArrayList<>();
        int created = 0;
        int updated = 0;
        int order = 1;
        for (Node n : preorder) {
            Long parentSection = n.parentId == null ? null : nodeToSection.get(n.parentId);
            Views.SectionRow cur = n.sectionId == null ? null : existing.get(n.sectionId);
            String heading = headingFor(n);
            if (cur != null) {
                dao.updateSectionOutline(cur.sectionId(), n.nodeNo, heading, n.level, order);
                ordered.add(cur.sectionId());
                used.add(cur.sectionId());
                nodeToSection.put(n.id, cur.sectionId());
                updated++;
            } else {
                long sid = dao.insertSection(topicId, parentSection, n.nodeNo, heading, n.level,
                        order, typeOf(n.title));
                dao.linkOutlineSection(n.id, sid);
                ordered.add(sid);
                used.add(sid);
                nodeToSection.put(n.id, sid);
                created++;
            }
            order++;
        }
        for (Views.SectionRow s : existing.values()) {
            if (!used.contains(s.sectionId())) {
                ordered.add(s.sectionId());
            }
        }
        dao.reorderSections(topicId, ordered);
        dao.advanceTopicStatus(topicId, 2);
        dao.touchTopic(topicId);
        return new Views.OutlineApply(created, updated, ordered.size());
    }

    /** 把当前树写成缩进文本，存入 outline 表作为历史版本（可被 AI 结构诊断读取）。 */
    @Transactional
    public Views.OutlineVersion saveVersion(long topicId) {
        List<WritingDao.OutlineNodeRow> rows = load(topicId);
        if (rows.isEmpty()) {
            throw new IllegalArgumentException("提纲为空，无法保存版本");
        }
        List<Node> nodes = toNodes(rows);
        Map<Long, List<Node>> children = group(nodes);
        StringBuilder sb = new StringBuilder();
        render(children, children.get(null), 0, sb);
        int no = dao.maxOutlineVersion(topicId) + 1;
        dao.insertOutlineVersion(topicId, no, sb.toString().trim());
        dao.touchTopic(topicId);
        return new Views.OutlineVersion(no, sb.toString().trim());
    }

    // ---------------- 内部 ----------------

    private static final class Node {
        long id;
        Long parentId;
        String nodeNo;
        String title;
        String note;
        int level;
        int orderNo;
        Long sectionId;
    }

    private List<WritingDao.OutlineNodeRow> load(long topicId) {
        if (dao.outlineNodeCount(topicId) == 0) {
            dao.seedOutlineFromSections(topicId);
            applyRenumber(topicId);
        }
        return dao.outlineNodes(topicId);
    }

    private void renumber(long topicId) {
        load(topicId);
        applyRenumber(topicId);
    }

    private void applyRenumber(long topicId) {
        List<Node> nodes = toNodes(dao.outlineNodes(topicId));
        Map<Long, List<Node>> children = group(nodes);
        List<WritingDao.OutlineNodeRow> updated = new ArrayList<>();
        renumber(children, children.get(null), null, 1, "", updated);
        dao.batchUpdateOutlineNodes(updated);
    }

    /**
     * 深度优先重排：正文同级序号从 1 开始，编号形如 1 / 1.1 / 1.1.2。
     * 摘要、参考文献、致谢、附录属于不编号部分，node_no 置空且不占用正文序号。
     */
    private static void renumber(Map<Long, List<Node>> children, List<Node> siblings,
                                 Long parentId, int level, String prefix,
                                 List<WritingDao.OutlineNodeRow> out) {
        if (siblings == null) {
            return;
        }
        int seq = 0;
        int ord = 0;
        for (Node n : siblings) {
            String no;
            int childLevel = level + 1;
            if (level == 1 && unnumbered(n.title)) {
                no = null;
                renumber(children, children.get(n.id), n.id, childLevel, "", out);
            } else {
                seq++;
                no = prefix.isEmpty() ? String.valueOf(seq) : prefix + "." + seq;
                renumber(children, children.get(n.id), n.id, childLevel, no, out);
            }
            out.add(new WritingDao.OutlineNodeRow(n.id, parentId, no, n.title, level, ord++,
                    n.note, n.sectionId));
            n.parentId = parentId;
            n.level = level;
            n.orderNo = ord - 1;
            n.nodeNo = no;
        }
    }

    /** 章节标题按提纲编号重写：标题里多余的旧编号被替换，缺编号的补上。 */
    private static String headingFor(Node n) {
        String t = n.title == null ? "" : n.title.trim();
        String body = t.replaceFirst("^\\d+(?:\\.\\d+)*[\\s、.]*", "");
        if (body.isEmpty()) {
            body = t;
        }
        if (n.nodeNo == null || n.nodeNo.isBlank()) {
            return body;
        }
        return n.nodeNo + " " + body;
    }

    /** 不参与 1..n 编号的部分：摘要/Abstract、参考文献、致谢、附录、目录。 */
    private static boolean unnumbered(String title) {
        String t = title == null ? "" : title.trim();
        return t.startsWith("摘要") || t.toLowerCase().startsWith("abstract")
                || t.startsWith("参考文献") || t.startsWith("致谢")
                || t.startsWith("附录") || t.startsWith("目录");
    }

    private static Map<Long, List<Node>> group(List<Node> nodes) {
        Map<Long, List<Node>> children = new LinkedHashMap<>();
        for (Node n : nodes) {
            children.computeIfAbsent(n.parentId, k -> new ArrayList<>()).add(n);
        }
        for (List<Node> list : children.values()) {
            list.sort((a, b) -> a.orderNo != b.orderNo
                    ? Integer.compare(a.orderNo, b.orderNo) : Long.compare(a.id, b.id));
        }
        return children;
    }

    private static List<Node> toNodes(List<WritingDao.OutlineNodeRow> rows) {
        List<Node> nodes = new ArrayList<>();
        for (WritingDao.OutlineNodeRow r : rows) {
            Node n = new Node();
            n.id = r.nodeId();
            n.parentId = r.parentId();
            n.nodeNo = r.nodeNo();
            n.title = r.title();
            n.note = r.note();
            n.level = r.level();
            n.orderNo = r.orderNo();
            n.sectionId = r.sectionId();
            nodes.add(n);
        }
        return nodes;
    }

    private static List<Views.OutlineNode> build(List<WritingDao.OutlineNodeRow> rows) {
        Map<Long, List<WritingDao.OutlineNodeRow>> children = new LinkedHashMap<>();
        Set<Long> ids = new HashSet<>();
        for (WritingDao.OutlineNodeRow r : rows) {
            ids.add(r.nodeId());
        }
        for (WritingDao.OutlineNodeRow r : rows) {
            Long key = r.parentId() != null && ids.contains(r.parentId()) ? r.parentId() : null;
            children.computeIfAbsent(key, k -> new ArrayList<>()).add(r);
        }
        for (List<WritingDao.OutlineNodeRow> list : children.values()) {
            list.sort((a, b) -> a.orderNo() != b.orderNo()
                    ? Integer.compare(a.orderNo(), b.orderNo())
                    : Long.compare(a.nodeId(), b.nodeId()));
        }
        return toView(children, children.get(null));
    }

    private static List<Views.OutlineNode> toView(
            Map<Long, List<WritingDao.OutlineNodeRow>> children,
            List<WritingDao.OutlineNodeRow> rows) {
        List<Views.OutlineNode> out = new ArrayList<>();
        if (rows == null) {
            return out;
        }
        for (WritingDao.OutlineNodeRow r : rows) {
            out.add(new Views.OutlineNode(r.nodeId(), r.parentId(), r.nodeNo(), r.title(),
                    r.level(), r.orderNo(), r.note(), r.sectionId(),
                    toView(children, children.get(r.nodeId()))));
        }
        return out;
    }

    private static void flatten(Map<Long, List<Node>> children, List<Node> siblings,
                                List<Node> out) {
        if (siblings == null) {
            return;
        }
        for (Node n : siblings) {
            out.add(n);
            flatten(children, children.get(n.id), out);
        }
    }

    private static void render(Map<Long, List<Node>> children, List<Node> siblings, int depth,
                               StringBuilder sb) {
        if (siblings == null) {
            return;
        }
        for (Node n : siblings) {
            sb.append("  ".repeat(depth)).append(n.nodeNo).append(' ').append(n.title);
            if (n.note != null && !n.note.isBlank()) {
                sb.append("：").append(n.note);
            }
            sb.append('\n');
            render(children, children.get(n.id), depth + 1, sb);
        }
    }

    private static WritingDao.OutlineNodeRow find(List<WritingDao.OutlineNodeRow> rows, long id) {
        for (WritingDao.OutlineNodeRow r : rows) {
            if (r.nodeId() == id) {
                return r;
            }
        }
        return null;
    }

    private static boolean isDescendant(List<WritingDao.OutlineNodeRow> rows, long maybeChild,
                                        long ancestor) {
        Map<Long, Long> parent = new HashMap<>();
        for (WritingDao.OutlineNodeRow r : rows) {
            parent.put(r.nodeId(), r.parentId());
        }
        Long cur = maybeChild;
        int guard = 0;
        while (cur != null && guard++ < 1000) {
            if (cur == ancestor) {
                return true;
            }
            cur = parent.get(cur);
        }
        return false;
    }

    private static boolean sameParent(Long a, Long b) {
        return a == null ? b == null : a.equals(b);
    }

    private static String requireTitle(String title) {
        String t = title == null ? "" : title.trim();
        if (t.isEmpty()) {
            throw new IllegalArgumentException("提纲标题不能为空");
        }
        if (t.length() > 200) {
            throw new IllegalArgumentException("提纲标题过长");
        }
        return t;
    }

    private static String trimNote(String note) {
        if (note == null) {
            return null;
        }
        String n = note.trim();
        return n.isEmpty() ? null : (n.length() > 300 ? n.substring(0, 300) : n);
    }

    /** 由标题推断章节类型：1摘要 2正文 3结论 4参考文献 5致谢 6附录 */
    private static int typeOf(String title) {
        String t = title == null ? "" : title;
        if (t.contains("参考文献")) {
            return 4;
        }
        if (t.contains("摘要") || t.toLowerCase().contains("abstract")) {
            return 1;
        }
        if (t.contains("结论") || t.contains("总结")) {
            return 3;
        }
        if (t.contains("致谢")) {
            return 5;
        }
        if (t.contains("附录")) {
            return 6;
        }
        return 2;
    }
}
