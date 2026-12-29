package com.campus.paper.service;

import com.campus.paper.dto.Views;
import java.util.*;
import java.util.regex.*;

/** 以原段落的计数单元为坐标。一个汉字或一个连续的英文数字串各算一字。 */
public final class TextOverlap {
    private static final Pattern WORD = Pattern.compile("\\p{IsHan}|[A-Za-z0-9_]+");
    private static final Pattern CITE = Pattern.compile("\\[(\\d{1,9})]");
    static final int WINDOW = 10;
    private final String raw;
    private final List<String> units = new ArrayList<>();
    private final List<Integer> starts = new ArrayList<>(), ends = new ArrayList<>();
    private final BitSet union = new BitSet();

    public TextOverlap(String text) {
        raw = Objects.toString(text, "");
        Matcher m = WORD.matcher(raw);
        while (m.find()) {
            units.add(m.group().toLowerCase(Locale.ROOT));
            starts.add(m.start());
            ends.add(m.end());
        }
    }

    public int size() { return units.size(); }
    public int count() { return union.cardinality(); }

    // List.equals 会核对每个单元，不会把哈希碰撞计作命中。
    public BitSet compare(String other) {
        TextOverlap target = new TextOverlap(other);
        Map<List<String>,Integer> windows = new HashMap<>();
        for (int i=WINDOW; i<=target.size(); i++)
            windows.merge(target.units.subList(i-WINDOW,i),1,Integer::sum);
        BitSet bits = new BitSet();
        // 同一来源的同一窗口只能匹配一次，防止模板或重复字符无限放大。
        for (int i=WINDOW; i<=size(); i++) {
            var key=units.subList(i-WINDOW,i);
            int remaining=windows.getOrDefault(key,0);
            if(remaining>0){
                bits.set(i-WINDOW,i);
                windows.put(key,remaining-1);
            }
        }
        return bits;
    }

    public void include(BitSet bits) { union.or(bits); }

    /** 用计数单元定位，摘录保留原始大小写与中间标点。 */
    public List<Views.MatchSpan> spans(BitSet bits) {
        var result=new ArrayList<Views.MatchSpan>();
        for(int start=bits.nextSetBit(0);start>=0;) {
            int end=bits.nextClearBit(start);
            int from=starts.get(start), to=ends.get(end-1);
            int cut=Math.min(from+100,to);
            if(cut<to && Character.isHighSurrogate(raw.charAt(cut-1))) cut--;
            result.add(new Views.MatchSpan(start+1,end,raw.substring(from,cut)+(cut<to?"…":"")));
            start=bits.nextSetBit(end);
        }
        return List.copyOf(result);
    }

    public String excerpt(BitSet bits) {
        int start=bits.nextSetBit(0);
        if (start<0) return "";
        return raw.substring(starts.get(start), ends.get(bits.nextClearBit(start)-1));
    }

    /** 仅提示覆盖到的句子是否带有可解析的编号，不能据此认定规范引用。 */
    public String citation(BitSet bits, Set<Integer> refs) {
        if (bits.isEmpty()) return "仅语义线索，需核对原文";
        boolean cited=false, invalid=false, missing=false;
        int offset=0, pos=0;
        for (String line:raw.split("(?<=[。！？；;!?\n])")) {
            int end=offset+line.length();
            int from=pos;
            while(pos<size() && starts.get(pos)<end) pos++;
            int hit=bits.nextSetBit(from);
            if(hit>=0 && hit<pos) {
                Matcher m=CITE.matcher(line);
                boolean marked=false;
                while(m.find()) {
                    marked=true;
                    if(refs.contains(Integer.parseInt(m.group(1)))) cited=true;
                    else invalid=true;
                }
                if(!marked) missing=true;
            }
            offset=end;
        }
        if(invalid) return "重合句含无效编号，请修正";
        if(missing) return cited?"部分重合句未标注":"重合句未标注，请核对来源";
        return "重合句已有对应题录，仍需核查引文";
    }
}
