import java.util.*;

class Evaluation {
    static void check(boolean ok) {
        if(!ok) throw new AssertionError();
    }
    public static void main(String[] args) {
        var docs=List.of("夜间灌溉减少用水量","温室记录气温","风速影响蒸发","光照改变花期");
        var queries=List.of("灌溉用水","温室气温","蒸发","花期");
        int top1=0, top3=0, sparse=0;
        for(int i=0;i<queries.size();i++) {
            var hits=PaperCoach.retrieve(queries.get(i),String.join("\n",docs));
            int target=i+1;
            if(hits.getFirst().id()==target) top1++;
            if(hits.stream().anyMatch(h->h.id()==target)) top3++;
            if(PaperCoach.hybrid(queries.get(i),docs,null,null).getFirst()==target) sparse++;
        }
        System.out.printf("Overlap Hit@1 %d/4, Hit@3 %d/4, BM25 Hit@1 %d/4%n",top1,top3,sparse);
        check(top1==4 && top3==4 && sparse==4);
        var fused=PaperCoach.hybrid("花期",docs,new double[]{1,0},
            new double[][]{{1,0},{0,1},{-1,0},{.9,.1}});
        check(fused.getFirst()==4);
        check(PaperCoach.cosine(new double[]{1,0},new double[]{0,1})<.35);
        var hits=PaperCoach.retrieve("灌溉",docs.getFirst());
        check(PaperCoach.verify(hits,"支持\n夜间灌溉\n原文直接说明").contains("#1"));
        check(PaperCoach.verify(hits,"支持\n每日节水五吨\n没有依据").equals("证据不足"));
        check(PaperCoach.retrieve("花期","水".repeat(799)+"花期").getFirst().id()==2);
        System.out.println("RRF, cosine, quote and chunk checks passed");
    }
}
