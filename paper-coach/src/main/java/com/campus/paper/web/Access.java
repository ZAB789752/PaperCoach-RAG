package com.campus.paper.web;

import jakarta.servlet.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.*;
import org.springframework.web.context.request.*;
import java.util.*;
import java.nio.charset.StandardCharsets;

/** 本机部署。口令由进程环境提供，普通账号的身份和角色均从数据库读取。 */
@Component
public class Access implements HandlerInterceptor, WebMvcConfigurer {
    private final JdbcTemplate db;
    private final Map<String,String> accounts=new HashMap<>();
    public record Actor(long id,String no,int role) {}
    public Access(JdbcTemplate db) {
        this.db=db;
        for(String pair:System.getenv().getOrDefault("PAPER_ACCOUNTS","").split(";")){
            String[] parts=pair.split("=",2);
            if(parts.length==2 && !parts[0].isBlank() && parts[1].length()>=12) accounts.put(parts[0],parts[1]);
        }
    }

    public void addInterceptors(InterceptorRegistry r){r.addInterceptor(this).addPathPatterns("/api/**");}

    static Actor actor(){
        return (Actor)((ServletRequestAttributes)RequestContextHolder.currentRequestAttributes())
                .getRequest().getAttribute("actor");
    }

    static Long author(Long requested) { return actor().role()==3 ? requested : actor().id(); }
    static void owner(Long requested){
        if(actor().role()==1 && !Objects.equals(requested,actor().id()))
            throw new IllegalArgumentException("只能使用本人学号");
    }

    private Actor login(String h) {
        if(h==null || !h.startsWith("Basic ")) return null;
        String[] parts;
        try { parts=new String(Base64.getDecoder().decode(h.substring(6)),StandardCharsets.UTF_8).split(":",2); }
        catch(IllegalArgumentException ex) {return null;}
        if(parts.length!=2 || parts[0].length()>20) return null;
        String preset=accounts.get(parts[0]);
        boolean ok=preset!=null && java.security.MessageDigest.isEqual(
                preset.getBytes(StandardCharsets.UTF_8),parts[1].getBytes(StandardCharsets.UTF_8));
        if("local-admin".equals(parts[0])) return ok ? new Actor(0,parts[0],3) : null;
        return db.query("SELECT user_id,student_no,role,password_hash FROM sys_user WHERE student_no=?",
                rs->{
                    if(!rs.next()) return null;
                    String saved=rs.getString(4);
                    if(!(saved==null ? ok : AccountPassword.matches(parts[1],saved)))return null;
                    return new Actor(rs.getLong(1),rs.getString(2),rs.getInt(3));
                },parts[0]);
    }

    boolean reserved(String no) {
        return no.equalsIgnoreCase("local-admin") || accounts.containsKey(no);
    }

    public boolean preHandle(HttpServletRequest req,HttpServletResponse res,Object handler) throws Exception {
        String uri=req.getRequestURI();
        if(uri.equals("/api/health")) return true;
        res.setHeader("Cache-Control","no-store");
        String origin=req.getHeader("Origin");
        if(origin!=null && !origin.equals("http://"+req.getHeader("Host"))) {
            res.sendError(403);return false;
        }
        if(uri.equals("/api/account/register") && req.getMethod().equals("POST")) return true;
        Actor a=login(req.getHeader("Authorization"));
        if(a==null) {
            if(!uri.startsWith("/api/account/") && !uri.startsWith("/api/admin/accounts")) res.setHeader("WWW-Authenticate","Basic realm=\"PaperCoach\", charset=\"UTF-8\"");
            res.sendError(401); return false;
        }
        req.setAttribute("actor",a);
        if(a.role()==3) return true;
        if(!uri.matches("/api/[a-z0-9./-]+") || uri.contains("..") || !permitted(a,uri,req.getMethod())) {
            res.sendError(403); return false;
        }
        return true;
    }

    private boolean permitted(Actor a,String uri,String method){
        boolean read="GET".equals(method);
        if(uri.equals("/api/account/me"))return read || method.equals("PUT");
        if(uri.startsWith("/api/admin/"))return false;
        if(uri.equals("/api/assigned")) return read;
        if(uri.startsWith("/api/assigned/")) {
            if(a.role()!=1 || !(method.equals("PUT") && uri.matches("/api/assigned/[0-9]{1,18}")
                    || method.equals("POST") && uri.matches("/api/assigned/[0-9]{1,18}/comments"))) return false;
            return db.queryForObject("SELECT count(*) FROM section WHERE section_id=? AND owner_id=?",
                    Integer.class,Long.parseLong(uri.split("/")[3]),a.id())==1;
        }
        if(uri.equals("/api/users")) return read;
        if(uri.equals("/api/topics"))return read || a.role()==1 && method.equals("POST");
        if(a.role()==2) return read || uri.matches("/api/topics/[0-9]+/(feedback|comments|dup-check|citation-check|format-check)")
                || uri.matches("/api/(feedback|comments)/[0-9]+(/status|/resolve)?");
        String[] parts=uri.split("/");
        if(parts.length<4 || !parts[3].matches("[0-9]{1,18}"))return false;
        if(uri.matches("/api/topics/[0-9]+/feedback") && !read || method.equals("DELETE") &&
                (parts[2].equals("feedback") || parts[2].equals("comments")))return false;
        String query=switch(parts[2]){
            case "topics" -> "SELECT topic_id FROM topic WHERE topic_id=?";
            case "sections" -> "SELECT topic_id FROM section WHERE section_id=?";
            case "outline" -> "SELECT topic_id FROM outline_node WHERE node_id=?";
            case "references" -> "SELECT topic_id FROM reference WHERE ref_id=?";
            case "comments" -> "SELECT topic_id FROM section_comment WHERE comment_id=?";
            case "feedback" -> "SELECT topic_id FROM feedback WHERE feedback_id=?";
            case "milestones" -> "SELECT topic_id FROM milestone WHERE milestone_id=?";
            case "ai-suggestions" -> "SELECT topic_id FROM ai_suggestion WHERE ai_sug_id=?";
            default -> null;
        };
        return query!=null && db.queryForObject("SELECT count(*) FROM topic WHERE topic_id IN ("+query+
                ") AND student_id=?",Integer.class,Long.parseLong(parts[3]),a.id())==1;
    }
}
