package com.campus.paper.web;

import com.campus.paper.dto.Views;
import org.springframework.core.MethodParameter;
import org.springframework.http.*;
import org.springframework.http.server.*;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;
import java.util.List;

/** 学生可核对自己的重合区间，但不获取其他同学的正文。 */
@RestControllerAdvice
public class ReportPrivacy implements ResponseBodyAdvice<Object> {
    public boolean supports(MethodParameter p,Class<? extends HttpMessageConverter<?>> c){
        return p.getParameterType()==Views.DupReport.class || p.getParameterType()==Views.TopicDetail.class;
    }
    public Object beforeBodyWrite(Object result,MethodParameter p,MediaType m,
                                  Class<? extends HttpMessageConverter<?>> c,ServerHttpRequest req,ServerHttpResponse res) {
        if(Access.actor().role()!=1) return result;
        if(result instanceof Views.DupReport r) return hide(r);
        if(result instanceof Views.TopicDetail d) return new Views.TopicDetail(d.topicId(),d.title(),d.student(),
             d.studentNo(),d.field(),d.advisor(),d.courseName(),d.targetWords(),d.status(),d.outline(),
             d.words(),d.sectionCount(),d.refCount(),d.sections(),d.references(),d.citations(),d.versions(),
             d.milestones(),d.writingLogs(),hide(d.latestCheck()),d.template());
        return result;
    }
    private Views.DupReport hide(Views.DupReport r){
        if(r==null)return null;
        var rows=r.hits().stream().map(h->{
            var e=h.evidence();
            var safe=e==null?null:new Views.Evidence(e.words(),e.citation(),e.vectorAvailable(),e.bm25(),
                    e.terms(),e.reason(),e.keywordRank(),e.vectorRank(),e.sourceText(),"",e.spans());
            return new Views.DupHitRow(h.sectionId(),h.sectionNo(),h.heading(),h.matchedSectionId(),
                    "库内来源 "+h.matchedSectionId(),"","限教师复核",h.similarity(),h.riskLevel(),
                    e==null?"":h.snippet(),h.sectionText(),"",List.of(),List.of(),safe);
        }).toList();
        return new Views.DupReport(r.checkId(),r.topicId(),r.strategy(),r.thresholdHigh(),r.thresholdLow(),
                r.sectionCount(),r.hitCount(),r.dupWords(),r.dupRate(),r.maxSimilarity(),r.costMs(),
                r.sentenceAware(),rows,r.modeNote());
    }
}
