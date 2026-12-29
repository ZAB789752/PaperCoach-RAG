package com.campus.paper.web;

import java.util.*;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.*;
import org.springframework.jdbc.core.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
public class AccountController {
    private final JdbcTemplate db;
    private final Access access;
    public AccountController(JdbcTemplate db, Access access){this.db=db;this.access=access;}
    public record Form(String studentNo,String name,String className,String email,String password){}
    public record Profile(long userId,String studentNo,String name,int role,String className,String email){}
    private static final String COLUMNS="user_id,student_no,name,role,class_name,email";
    private static final RowMapper<Profile> MAP=(r,i)->new Profile(r.getLong(1),r.getString(2),
            r.getString(3),r.getInt(4),r.getString(5),r.getString(6));

    private static String field(String s,int max){
        s=Objects.toString(s,"").strip();
        if(s.isEmpty() || s.length()>max || s.chars().anyMatch(Character::isISOControl))
            throw new IllegalArgumentException("请核对姓名、班级与邮箱长度");
        return s;
    }
    private static String email(String s){
        String value=field(s,100);
        if(!value.matches("[^@\\s]+@[^@\\s]+\\.[^@\\s]+"))throw new IllegalArgumentException("邮箱格式不正确");
        return value;
    }
    @PostMapping("/account/register")
    public ResponseEntity<?> register(@RequestBody Form f){
        String no=field(f.studentNo(),20);
        if(!no.matches("[A-Za-z0-9_-]{4,20}") || access.reserved(no))
            throw new IllegalArgumentException("使用 4 至 20 位非保留学号");
        try {
            Profile p=db.queryForObject("INSERT INTO sys_user(student_no,name,role,class_name,email,password_hash) "+
                    "VALUES (?,?,1,?,?,?) RETURNING "+COLUMNS,MAP,no,field(f.name(),50),
                    field(f.className(),50),email(f.email()),AccountPassword.create(f.password()));
            return ResponseEntity.status(201).body(p);
        } catch(DataIntegrityViolationException ex) {
            return ResponseEntity.status(409).body(Map.of("error","学号已存在或违反数据约束"));
        }
    }

    @GetMapping("/account/me")
    public Profile me(){
        var actor=Access.actor();
        if(actor.id()==0)return new Profile(0,"local-admin","本机管理员",3,"","");
        return db.queryForObject("SELECT "+COLUMNS+" FROM sys_user WHERE user_id=?",MAP,actor.id());
    }

    @PutMapping("/account/me")
    public Profile update(@RequestBody Form f){
        var actor=Access.actor();
        if(actor.id()==0 || f.password()!=null || (f.studentNo()!=null && !actor.no().equals(f.studentNo())))
            throw new IllegalArgumentException("只能更新本人姓名、班级和邮箱");
        return db.queryForObject("UPDATE sys_user SET name=?,class_name=?,email=? WHERE user_id=? RETURNING "+
                COLUMNS,MAP,field(f.name(),50),field(f.className(),50),email(f.email()),actor.id());
    }

    @GetMapping("/admin/accounts")
    public List<Profile> accounts(){
        if(Access.actor().role()!=3)throw new IllegalArgumentException("需要管理员权限");
        return db.query("SELECT "+COLUMNS+" FROM sys_user ORDER BY user_id",MAP);
    }

    @DeleteMapping("/admin/accounts/{id}")
    public ResponseEntity<?> delete(@PathVariable("id") long id){
        if(Access.actor().role()!=3)return ResponseEntity.status(403).build();
        try {
            int rows=db.update("DELETE FROM sys_user WHERE user_id=? AND role=1",id);
            if(rows!=1) return ResponseEntity.status(404).body(Map.of("error","未找到可删除的学生账号"));
            return ResponseEntity.ok(Map.of("deleted",id));
        }catch(DataIntegrityViolationException ex){
            return ResponseEntity.status(409).body(Map.of("error","该学生仍关联论文或协作记录，已保留账号"));
        }
    }
}
