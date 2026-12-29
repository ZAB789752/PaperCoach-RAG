package com.campus.paper.service;

import org.springframework.stereotype.Component;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 文本处理工具：字数统计、中文二元切分、向量字面量、最长公共子串。
 *
 * 中文没有空格，openGauss 的 simple 分词器会把整段当成一个 token，
 * 因此检索词串与 tsquery 都由本类做二元切分后生成。
 */
@Component
public class TextKit {

    private static final Pattern CJK = Pattern.compile("[\\p{IsHan}]");
    private static final Pattern TOKEN = Pattern.compile("[\\p{IsHan}]+|[A-Za-z0-9_]+");
    private static final Pattern LATIN_WORD = Pattern.compile("[A-Za-z0-9_]+");

    /** 中文字符按字计，英文数字按词计，不含标点与空白。 */
    public int wordCount(String text) {
        if (text == null || text.isBlank()) {
            return 0;
        }
        int cjk = 0;
        Matcher m = CJK.matcher(text);
        while (m.find()) {
            cjk++;
        }
        int latin = 0;
        Matcher w = LATIN_WORD.matcher(text);
        while (w.find()) {
            latin++;
        }
        return cjk + latin;
    }

    /**
     * 生成写入 section.search_text 的词串（空格分隔，保留重复以体现词频）。
     */
    public String searchText(String text) {
        if (text == null || text.isBlank()) {
            return "";
        }
        // 短段完整保留。超长段按全文等距取样，避免只索引开头的 4000 项。
        int n=0;
        Matcher m=TOKEN.matcher(text);
        while (m.find()) {
            String seg=m.group();
            if (seg.charAt(0)<128) n+=seg.length()<=256 ? 1:0;
            else n+=Math.max(1,seg.codePointCount(0,seg.length())-1);
        }
        int limit=Math.min(n,4000), seen=0, selected=0;
        var out=new java.util.StringJoiner(" ");
        m.reset();
        while (m.find() && selected<limit) {
            String seg=m.group();
            boolean latin=seg.charAt(0)<128;
            if(latin && seg.length()>256) continue;
            int width=latin ? 1 : Math.max(1,seg.codePointCount(0,seg.length())-1);
            int start=0;
            for(int i=0;i<width && selected<limit;i++,seen++) {
                if(seen==(long)selected*(n-1)/Math.max(1,limit-1)) {
                    out.add(latin ? seg.toLowerCase(java.util.Locale.ROOT) :
                        width==1 ? seg : seg.substring(start,seg.offsetByCodePoints(start,2)));
                    selected++;
                }
                if(!latin) start=seg.offsetByCodePoints(start,1);
            }
        }
        return out.toString();
    }

    /** 均匀覆盖全文，再由 SQL 按文档频率选取有效查询词。 */
    public String termsCsv(String text, int limit) {
        if (limit<=0) return "";
        String str=searchText(text);
        if (str.isBlank()) return "";
        String[] all=new LinkedHashSet<>(java.util.Arrays.asList(str.split(" "))).toArray(String[]::new);
        if (all.length<=limit) return String.join(",",all);
        var selected=new java.util.StringJoiner(",");
        for(int i=0;i<limit;i++) selected.add(all[i*(all.length-1)/Math.max(1,limit-1)]);
        return selected.toString();
    }

    public String vectorLiteral(float[] v) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < v.length; i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(String.format(java.util.Locale.ROOT, "%.8f", v[i]));
        }
        return sb.append(']').toString();
    }

    /** 解析 openGauss 返回的向量文本：[0.1,0.2,...] */
    public float[] parseVector(String s) {
        String body = s.trim();
        if (body.startsWith("[")) {
            body = body.substring(1);
        }
        if (body.endsWith("]")) {
            body = body.substring(0, body.length() - 1);
        }
        String[] parts = body.split(",");
        float[] v = new float[parts.length];
        for (int i = 0; i < parts.length; i++) {
            v[i] = Float.parseFloat(parts[i].trim());
        }
        return v;
    }

    /** 单位向量的余弦相似度。 */
    public double cosine(float[] a, float[] b) {
        int n = Math.min(a.length, b.length);
        double s = 0.0;
        for (int i = 0; i < n; i++) {
            s += (double) a[i] * b[i];
        }
        return s;
    }

    /**
     * 最长公共子串（连续），用于给出重复片段摘录。
     * 段落长度在数百字量级，动态规划足够。
     */
    public String longestCommonSubstring(String a, String b) {
        if (a == null || b == null || a.isEmpty() || b.isEmpty()) {
            return "";
        }
        int n = a.length();
        int m = b.length();
        int[] prev = new int[m + 1];
        int[] cur = new int[m + 1];
        int best = 0;
        int end = 0;
        for (int i = 1; i <= n; i++) {
            char ca = a.charAt(i - 1);
            for (int j = 1; j <= m; j++) {
                if (ca == b.charAt(j - 1)) {
                    cur[j] = prev[j - 1] + 1;
                    if (cur[j] > best) {
                        best = cur[j];
                        end = i;
                    }
                } else {
                    cur[j] = 0;
                }
            }
            int[] t = prev;
            prev = cur;
            cur = t;
            java.util.Arrays.fill(cur, 0);
        }
        return a.substring(end - best, end);
    }

    /** 截断到指定长度，用于前端展示。 */
    public String clip(String s, int max) {
        if (s == null) {
            return "";
        }
        if(s.length()<=max) return s;
        if(max>0 && Character.isHighSurrogate(s.charAt(max-1))) max--;
        return s.substring(0,max)+"…";
    }
}
