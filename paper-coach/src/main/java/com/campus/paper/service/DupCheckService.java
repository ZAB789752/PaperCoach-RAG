package com.campus.paper.service;

import com.campus.paper.dao.WritingDao;
import com.campus.paper.dto.Views;
import com.campus.paper.embedding.EmbeddingClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 查重自查。
 *
 * 对目标报告的每个正文段落：
 *   1) 向量召回：HNSW 索引取跨报告近邻，L2 距离换算余弦；
 *   2) 关键词召回：倒排词频表计算 BM25，完全相同的正文只保留一个代表；
 *   3) RRF 融合两路排名，取前 K 个候选；
 *   4) 融合文字覆盖率和语义分划分风险，按本篇位置合并文字重合区间。
 */
@Service
public class DupCheckService {

    private static final int CANDIDATE_K = 20;
    private static final int RRF_K = 60;
    private static final int MAX_HITS_PER_SECTION = 3;

    /** 模型结构词表：这些词不同说明技术对象不同，不能只因句式相同判为内容重复。 */
    private static final List<String> STRUCTURE_TERMS = List.of(
            "编码层", "解码层", "残差块", "卷积块", "注意力层", "分类头", "编码器", "解码器",
            "分类器", "骨干网络", "卷积层", "池化层", "全连接层", "嵌入层", "特征图", "词元",
            "多层感知机", "激活函数", "损失函数", "优化器", "学习率", "数据层", "业务层",
            "表示层", "服务层", "接口层", "存储层", "索引层", "模型层");

    /** 操作词表：只参与句式骨架替换，不单独作为实体冲突依据。 */
    private static final List<String> ACTION_TERMS = List.of(
            "微调", "冻结", "替换", "训练", "参数更新", "预训练", "池化", "映射", "截断",
            "缩放", "拼接", "对齐", "更新", "推理", "部署");

    private final WritingDao dao;
    private final EmbeddingClient embeddingClient;
    private final TextKit textKit;
    private final double high;
    private final double low;
    private final int topK;

    public DupCheckService(WritingDao dao, EmbeddingClient embeddingClient, TextKit textKit,
                           @Value("${check.dup.high:0.88}") double high,
                           @Value("${check.dup.medium:0.80}") double low,
                           @Value("${check.dup.top-k:5}") int topK) {
        this.dao = dao;
        this.embeddingClient = embeddingClient;
        this.textKit = textKit;
        this.high = high;
        this.low = low;
        this.topK = topK;
    }

    public Views.DupReport check(long topicId, Double highArg, Double lowArg) {
        double h = highArg == null ? high : highArg;
        double l = lowArg == null ? low : lowArg;
        if (!Double.isFinite(l) || !Double.isFinite(h) || l<0 || h>1 || l >= h) {
            throw new IllegalArgumentException("中风险阈值必须小于高风险阈值");
        }

        long start = System.currentTimeMillis();
        var snapshot=dao.sections(topicId);
        List<Views.SectionRow> sections = snapshot.stream()
                .filter(s -> s.content() != null && s.wordCount() >= 10)
                .toList();
        if (sections.isEmpty()) {
            throw new IllegalArgumentException("该选题还没有可检查的正文段落");
        }

        Map<Long, float[]> vectors = dao.embeddings(topicId);
        Map<String, float[]> sentenceCache = new HashMap<>();
        List<Views.DupHitRow> hits = new ArrayList<>();
        Map<Long, Integer> duplicatedPerSection = new LinkedHashMap<>();
        double maxSim = 0.0;
        int totalWords = 0;

        var referenceIds=dao.refIds(topicId);
        var refs = referenceIds.keySet();
        boolean offline=false;
        int missing=0;
        for (Views.SectionRow s : sections) {
            var overlap = new TextOverlap(s.content());
            totalWords += overlap.size();
            float[] vec = vectors.get(s.sectionId());
            if (vec == null && !offline) {
                try { vec = embeddingClient.embed(s.heading()+"\n"+s.content()); }
                catch (RuntimeException unavailable) { offline=true; }
            }
            if(vec==null) missing++;
            String literal=vec==null?null:textKit.vectorLiteral(vec);
            List<WritingDao.Candidate> byVector=literal==null?List.of():dao.vectorTop(topicId,literal,CANDIDATE_K);
            String terms=textKit.termsCsv(s.content(),192);
            List<WritingDao.Candidate> byKeyword=terms.isBlank()?List.of():dao.keywordTop(topicId,terms,literal,CANDIDATE_K);

            Map<Long, Double> fused = new LinkedHashMap<>();
            Map<Long, WritingDao.Candidate> candidates = new LinkedHashMap<>();
            fuse(fused, candidates, byKeyword);
            fuse(fused, candidates, byVector);
            // 向量路也可能带回同一正文的副本，按融合名次保留第一个。
            var seenBodies=new java.util.HashSet<String>();
            List<Long> ranked = fused.entrySet().stream()
                    .sorted(Map.Entry.<Long, Double>comparingByValue().reversed().thenComparing(Map.Entry::getKey))
                    .filter(entry->seenBodies.add(candidates.get(entry.getKey()).content()))
                    .limit(topK).map(Map.Entry::getKey).toList();
            int added=0;
            for (Long id:ranked) {
                var c=candidates.get(id);
                var bits=overlap.compare(c.content());
                boolean semantic=c.similarity()!=null;
                if(!semantic) missing++;
                double sim=semantic?c.similarity():0;
                if(bits.isEmpty() && (!semantic || sim<l)) continue;
                String snippet=textKit.clip(overlap.excerpt(bits),80);
                String citation=overlap.citation(bits,refs);
                var pairs=semantic && !offline ? sentencePairs(s.content(),c.content(),sim,sentenceCache)
                        : List.<Views.SentencePair>of();
                var groups=semantic && !offline ? clauseGroups(s.content(),c.content(),sim,sentenceCache)
                        : List.<Views.ClauseGroup>of();
                double fraction=(double)bits.cardinality()/Math.max(1,overlap.size());
                double block=pairs.stream().mapToDouble(Views.SentencePair::total).max().orElse(0);
                boolean strong=fraction>=0.30 || (sim>=h && (block>=0.80 || !bits.isEmpty() || sim>=0.95));
                int risk=strong?1:2;
                String reason=String.format(java.util.Locale.ROOT,
                        "本段覆盖 %.1f%%，%s，%s。%s",100*fraction,
                        semantic?String.format(java.util.Locale.ROOT,"语义 %.3f",sim):"无向量",
                        pairs.isEmpty()?"无分句分数":String.format(java.util.Locale.ROOT,"最高分句 %.3f",block),
                        strong?"优先复核":"建议复核");
                var evidence=new Views.Evidence(bits.cardinality(),citation,semantic,round(c.bm25()),
                        textKit.clip(c.terms(),90),reason,rank(byKeyword,id),rank(byVector,id),
                        textKit.clip(s.content(),800),textKit.clip(c.content(),800),overlap.spans(bits));
                hits.add(new Views.DupHitRow(s.sectionId(),s.sectionNo(),s.heading(),id,c.topicTitle(),
                        c.sectionNo(),c.heading(),round(sim),risk,snippet,evidence.sourceText(),
                        evidence.targetText(),pairs,groups,evidence));
                overlap.include(bits);
                maxSim=Math.max(maxSim,sim);
                if(++added>=MAX_HITS_PER_SECTION) break;
            }
            duplicatedPerSection.put(s.sectionId(),overlap.count());
        }
        int dupWords=duplicatedPerSection.values().stream().mapToInt(Integer::intValue).sum();
        double dupRate=totalWords==0?0:round((double)dupWords/totalWords);
        long cost=System.currentTimeMillis()-start;
        String note=missing>0?"部分缺向量，含纯文字比对":"双路检索";
        hits.sort(Comparator.comparingInt(Views.DupHitRow::riskLevel)
                .thenComparing(Comparator.comparingDouble(Views.DupHitRow::similarity).reversed()));
        var context=WritingDao.CheckContext.of(note,h,l,totalWords,snapshot,referenceIds);
        long checkId=dao.saveReport(topicId,h,sections.size(),dupWords,dupRate,round(maxSim),cost,hits,context.encode());
        return new Views.DupReport(checkId,topicId,2,h,l,sections.size(),hits.size(),dupWords,
                dupRate,round(maxSim),cost,true,hits,context.label(false));
    }

    private static int rank(List<WritingDao.Candidate> rows,long id) {
        for(int i=0;i<rows.size();i++) if(rows.get(i).sectionId()==id) return i+1;
        return 0;
    }

    private static void fuse(Map<Long, Double> fused, Map<Long, WritingDao.Candidate> candidates,
                             List<WritingDao.Candidate> list) {
        for (int i = 0; i < list.size(); i++) {
            WritingDao.Candidate c = list.get(i);
            fused.merge(c.sectionId(), 1.0 / (RRF_K + i + 1), Double::sum);
            candidates.putIfAbsent(c.sectionId(), c);
        }
    }

    /**
     * 按逗号/分号/句号等切块。
     * 切分规则必须与前端 splitChunks 完全一致，否则块级匹配的索引会对不上。
     */
    private static List<String> sentences(String text) {
        List<String> out = new ArrayList<>();
        if (text == null) {
            return out;
        }
        for (String part : text.split("(?<=[。；！？!?，,、])")) {
            String s = part.trim();
            if (!s.isEmpty() && out.size() < 30) {
                out.add(s);
            }
        }
        return out;
    }

    /**
     * 块级语义对照：本段每个分句去找对方段落中最接近的一块。
     *
     * 计算前先做一次零成本预筛：分句若在对方段落里能逐字找到，
     * 相似度直接记 1.0，不再调用向量服务。这样大量“原样照搬”的块
     * 就被关键词命中提前处理掉，只把真正需要语义判断的块送去编码，
     * 与“先关键词捞一批、再语义细算”的思路一致。
     */
    private List<Views.SentencePair> sentencePairs(String mine, String theirs, double sectionSim,
                                                   Map<String, float[]> cache) {
        if (sectionSim >= 0.95) {
            return List.of();
        }
        List<String> a = sentences(mine);
        List<String> b = sentences(theirs);
        if (a.isEmpty() || b.isEmpty()) {
            return List.of();
        }
        List<String> bn = new ArrayList<>();
        for (String s : b) {
            bn.add(norm(s));
        }
        List<Views.SentencePair> pairs = new ArrayList<>();
        try {
            float[][] bv = new float[b.size()][];
            for (int i = 0; i < a.size(); i++) {
                if (a.get(i).length() < 4) {
                    continue;
                }
                int hit = indexOfChunk(bn, a.get(i));
                if (hit >= 0) {
                    pairs.add(scorePair(i, hit, a.get(i), b.get(hit), 1.0));
                    continue;
                }
                float[] av = vector(a.get(i), cache);
                double best = -1;
                int bestIdx = -1;
                for (int j = 0; j < b.size(); j++) {
                    if (b.get(j).length() < 4) {
                        continue;
                    }
                    if (bv[j] == null) {
                        bv[j] = vector(b.get(j), cache);
                    }
                    double sim = cosine(av, bv[j]);
                    if (sim > best) {
                        best = sim;
                        bestIdx = j;
                    }
                }
                pairs.add(scorePair(i, bestIdx, a.get(i),
                        bestIdx >= 0 && bestIdx < b.size() ? b.get(bestIdx) : "", Math.max(best, 0)));
            }
        } catch (RuntimeException e) {
            // 嵌入服务不可用时不影响查重主流程，只是没有黄色标注
            return List.of();
        }
        return pairs;
    }

    /**
     * 分项评分：句式骨架 0.35 / 技术实体 0.45 / 字符距离 0.20。
     *
     * 光看模板容易把“只微调最后一个编码层与分类头”和“只微调最后一个残差块与分类头”
     * 判成高度相似，但两者技术对象完全不同。这里把实体单独拎出来算：
     * 两边都有独有结构词就视为“句式撞车”，实体分再打三折，综合分随之明显下降。
     * 只有单侧出现结构词时无法判定冲突，若向量分达到 0.70，改用语义分兜底。
     */
    static Views.SentencePair scorePair(int i, int j, String mine, String other, double vec) {
        String na = norm(mine);
        String nb = norm(other);
        int maxLen = Math.max(1, Math.max(na.length(), nb.length()));
        double charSim = 1 - levenshtein(na, nb) / (double) maxLen;
        double skeletonSim = lcsRatio(skeleton(mine), skeleton(other));

        List<String> sa = structureTerms(mine);
        List<String> sb = structureTerms(other);
        boolean hasEntity = !sa.isEmpty() || !sb.isEmpty();

        List<String> shared = new ArrayList<>();
        List<String> onlyA = new ArrayList<>();
        List<String> onlyB = new ArrayList<>();
        double entitySim;
        double total;
        String verdict;
        if (hasEntity) {
            for (String t : sa) {
                if (sb.contains(t)) {
                    if (!shared.contains(t)) {
                        shared.add(t);
                    }
                } else {
                    onlyA.add(t);
                }
            }
            for (String t : sb) {
                if (!sa.contains(t)) {
                    onlyB.add(t);
                }
            }
            int union = shared.size() + onlyA.size() + onlyB.size();
            double jac = union == 0 ? 1 : shared.size() / (double) union;
            boolean conflict = !onlyA.isEmpty() && !onlyB.isEmpty();
            boolean oneSided = onlyA.isEmpty() != onlyB.isEmpty();
            if (oneSided && vec >= 0.70) {
                // 只有一侧出现结构词时无法确认技术对象冲突：
                // 同义称谓（如卷积层/卷积神经网络）会落在另一侧词表之外，
                // 此时若整句语义分足够高，按语义兜底，避免被当成实体缺失压成低分。
                entitySim = 0.5;
                total = Math.max(vec, 0.35 * skeletonSim + 0.45 * entitySim + 0.20 * charSim);
                verdict = "paraphrase";
            } else {
                entitySim = conflict ? jac * 0.3 : jac;
                total = 0.35 * skeletonSim + 0.45 * entitySim + 0.20 * charSim;
                verdict = conflict ? "template" : "paraphrase";
            }
        } else {
            // 没有技术实体的句子（叙述性表达）仍以语义分为准
            entitySim = 0;
            total = vec;
            verdict = "paraphrase";
        }
        return new Views.SentencePair(i, j, round(vec), hasEntity, round(skeletonSim),
                round(entitySim), round(charSim), round(total), verdict,
                shared, onlyA, onlyB);
    }

    /** 抽取句中的模型结构词（按词表顺序去重）。 */
    private static List<String> structureTerms(String text) {
        List<String> out = new ArrayList<>();
        if (text == null) {
            return out;
        }
        for (String t : STRUCTURE_TERMS) {
            if (text.contains(t)) {
                out.add(t);
            }
        }
        return out;
    }

    /** 把结构词与操作词替换成占位符，得到句式骨架。 */
    private static String skeleton(String text) {
        String s = text == null ? "" : text;
        List<String> terms = new ArrayList<>(STRUCTURE_TERMS);
        terms.addAll(ACTION_TERMS);
        terms.sort((x, y) -> y.length() - x.length());
        for (String t : terms) {
            s = s.replace(t, "□");
        }
        return s;
    }

    /** 最长公共子序列占比，用来衡量句式骨架是否一致。 */
    private static double lcsRatio(String a, String b) {
        if (a.isEmpty() || b.isEmpty()) {
            return 0;
        }
        int n = a.length();
        int m = b.length();
        int[] prev = new int[m + 1];
        int[] cur = new int[m + 1];
        for (int i = 1; i <= n; i++) {
            for (int j = 1; j <= m; j++) {
                cur[j] = a.charAt(i - 1) == b.charAt(j - 1)
                        ? prev[j - 1] + 1
                        : Math.max(prev[j], cur[j - 1]);
            }
            int[] t = prev;
            prev = cur;
            cur = t;
            Arrays.fill(cur, 0);
        }
        return prev[m] / (double) Math.max(n, m);
    }

    /** 编辑距离，用于字符级相似度。 */
    private static int levenshtein(String a, String b) {
        int n = a.length();
        int m = b.length();
        int[] prev = new int[m + 1];
        int[] cur = new int[m + 1];
        for (int j = 0; j <= m; j++) {
            prev[j] = j;
        }
        for (int i = 1; i <= n; i++) {
            cur[0] = i;
            for (int j = 1; j <= m; j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                cur[j] = Math.min(Math.min(prev[j] + 1, cur[j - 1] + 1), prev[j - 1] + cost);
            }
            int[] t = prev;
            prev = cur;
            cur = t;
        }
        return prev[m];
    }

    /** 去掉引用编号与空白，用于逐字预筛。 */
    private static String norm(String s) {
        return s.replaceAll("\\[\\s*\\d+\\s*(?:[,，\\-–~]\\s*\\d+\\s*)*\\]", "")
                .replaceAll("\\s+", "");
    }

    /** 该块能否在对方块里逐字找到，返回第一个命中的下标。 */
    private static int indexOfChunk(List<String> normalized, String chunk) {
        String key = norm(chunk);
        if (key.isEmpty()) {
            return -1;
        }
        for (int j = 0; j < normalized.size(); j++) {
            if (normalized.get(j).contains(key)) {
                return j;
            }
        }
        return -1;
    }

    /**
     * 句组切分：连续的块按句末标点归为一句，返回每句的起止块下标。
     * 块级相似度只说明“两个分句沾边”，必须再看整句是否对得上，
     * 否则同领域但不相干的短句会被误标成改写。
     */
    private static List<int[]> groupRanges(List<String> chunks) {
        List<int[]> out = new ArrayList<>();
        int start = 0;
        for (int i = 0; i < chunks.size(); i++) {
            String c = chunks.get(i).trim();
            if (c.isEmpty()) {
                continue;
            }
            char last = c.charAt(c.length() - 1);
            boolean sentenceEnd = "。；！？!?".indexOf(last) >= 0;
            if (sentenceEnd || i == chunks.size() - 1) {
                out.add(new int[]{start, i});
                start = i + 1;
            }
        }
        return out;
    }

    /** 一组块的平均向量（L2 归一化），用于代表整句语义。 */
    private float[] avgVector(List<String> chunks, int start, int end,
                              Map<String, float[]> cache) {
        float[] sum = null;
        int n = 0;
        for (int i = start; i <= end && i < chunks.size(); i++) {
            String s = chunks.get(i);
            if (s.length() < 4) {
                continue;
            }
            float[] v = vector(s, cache);
            if (v == null) {
                continue;
            }
            if (sum == null) {
                sum = new float[v.length];
            }
            for (int k = 0; k < v.length; k++) {
                sum[k] += v[k];
            }
            n++;
        }
        if (sum == null || n == 0) {
            return null;
        }
        return normalize(sum, n);
    }

    /** 向量求和后取平均并做 L2 归一化。 */
    private static float[] normalize(float[] sum, int n) {
        double norm = 0;
        for (int k = 0; k < sum.length; k++) {
            sum[k] /= n;
            norm += (double) sum[k] * sum[k];
        }
        norm = Math.sqrt(norm);
        if (norm > 0) {
            for (int k = 0; k < sum.length; k++) {
                sum[k] = (float) (sum[k] / norm);
            }
        }
        return sum;
    }

    /** 每个句组与对方最接近一句的相似度（逐字命中的块不参与向量计算）。 */
    private List<Views.ClauseGroup> clauseGroups(String mine, String theirs, double sectionSim,
                                                 Map<String, float[]> cache) {
        if (sectionSim >= 0.95) {
            return List.of();
        }
        List<String> a = sentences(mine);
        List<String> b = sentences(theirs);
        if (a.isEmpty() || b.isEmpty()) {
            return List.of();
        }
        List<String> bn = new ArrayList<>();
        for (String s : b) {
            bn.add(norm(s));
        }
        List<Views.ClauseGroup> out = new ArrayList<>();
        try {
            List<float[]> bVecs = new ArrayList<>();
            for (int[] g : groupRanges(b)) {
                bVecs.add(avgVector(b, g[0], g[1], cache));
            }
            for (int[] g : groupRanges(a)) {
                float[] v = avgVectorExceptVerbatim(a, g[0], g[1], bn, cache);
                double best = 0;
                if (v == null) {
                    // 整句都能逐字找到，说明整句照搬
                    best = 1.0;
                } else {
                    for (float[] bv : bVecs) {
                        if (bv != null) {
                            best = Math.max(best, cosine(v, bv));
                        }
                    }
                }
                out.add(new Views.ClauseGroup(g[0], g[1], round(best)));
            }
        } catch (RuntimeException e) {
            return List.of();
        }
        return out;
    }

    /** 句向量：跳过已逐字命中的块，只对仍需语义判断的块取平均。 */
    private float[] avgVectorExceptVerbatim(List<String> chunks, int start, int end,
                                            List<String> otherNorm, Map<String, float[]> cache) {
        float[] sum = null;
        int n = 0;
        for (int i = start; i <= end && i < chunks.size(); i++) {
            String s = chunks.get(i);
            if (s.length() < 4 || indexOfChunk(otherNorm, s) >= 0) {
                continue;
            }
            float[] v = vector(s, cache);
            if (v == null) {
                continue;
            }
            if (sum == null) {
                sum = new float[v.length];
            }
            for (int k = 0; k < v.length; k++) {
                sum[k] += v[k];
            }
            n++;
        }
        if (sum == null || n == 0) {
            return null;
        }
        return normalize(sum, n);
    }

    private float[] vector(String text, Map<String, float[]> cache) {
        float[] v = cache.get(text);
        if (v == null) {
            v = embeddingClient.embed(text);
            cache.put(text, v);
        }
        return v;
    }

    private static double cosine(float[] a, float[] b) {
        if (a == null || b == null || a.length != b.length) {
            return 0;
        }
        double dot = 0;
        for (int i = 0; i < a.length; i++) {
            dot += (double) a[i] * b[i];
        }
        return dot;
    }

    private static double round(double v) {
        return Math.round(v * 10000.0) / 10000.0;
    }
}
