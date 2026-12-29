-- 仅适用本项目空库，若已有用户则整笔回滚。不得作为日常启动脚本。
\set ON_ERROR_STOP on
BEGIN;
-- 空库保护。已录入用户时触发除零并回滚，杜绝把演示选题混入日常库。
SELECT 1 / CASE WHEN EXISTS (SELECT 1 FROM sys_user) THEN 0 ELSE 1 END;
INSERT INTO sys_user(student_no,name,role) VALUES
 ('demo01','示例甲',1),('demo02','示例乙',1),('teacher01','示例导师',2),('admin01','系统管理员',3);
INSERT INTO topic(student_id,title,field,advisor,status)
 SELECT user_id,'校园图书推荐中的语义检索','信息检索','示例导师',2 FROM sys_user WHERE student_no='demo01';
INSERT INTO topic(student_id,title,field,advisor,status)
 SELECT user_id,'基于混合检索的图书发现服务','数据库','示例导师',2 FROM sys_user WHERE student_no='demo02';
INSERT INTO section(topic_id,section_no,heading,content,order_no)
 SELECT topic_id,'1','研究背景','高校图书馆收藏了大量课程参考书。学生输入口语化的问题时，检索系统需要同时理解主题和书名。',1 FROM topic WHERE title='校园图书推荐中的语义检索';
INSERT INTO section(topic_id,section_no,heading,content,order_no)
 SELECT topic_id,'2','检索方案','系统先根据关键词查找候选图书，再按照语义相似度对候选结果进行排序[1]。向量检索能够补充缺少相同关键词的相关文献。',2 FROM topic WHERE title='校园图书推荐中的语义检索';
INSERT INTO section(topic_id,section_no,heading,content,order_no)
 SELECT topic_id,'1','召回与排序','系统先根据关键词查找候选图书，再按照语义相似度对候选结果进行排序。实验分别统计不同查询长度下的响应时间。',1 FROM topic WHERE title='基于混合检索的图书发现服务';
INSERT INTO section(topic_id,section_no,heading,content,order_no)
 SELECT topic_id,'2','实验设计','实验使用题名、作者和主题词构造查询。向量检索能够补充缺少相同关键词的相关文献。',2 FROM topic WHERE title='基于混合检索的图书发现服务';
INSERT INTO reference(topic_id,ref_no,ref_type,authors,title,source,pub_year,raw_text)
 SELECT topic_id,1,'M','示例研究组','合成检索实验手册','演示出版社',2008,'示例研究组. 合成检索实验手册[M]. 演示出版社, 2008.' FROM topic WHERE title='校园图书推荐中的语义检索';
UPDATE section SET word_count=char_length(regexp_replace(content,'[，。 、\[\]]','','g')) WHERE topic_id IN (select topic_id from topic where title in ('校园图书推荐中的语义检索','基于混合检索的图书发现服务'));
COMMIT;

