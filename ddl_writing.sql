\c writing_db
set search_path = public;
\set ON_ERROR_STOP on
BEGIN;



-- ============================================================
-- 18 课程论文与报告写作协作管理系统  数据库结构
-- openGauss 6.0.5 / 兼容 PostgreSQL 协议
-- 说明：向量列统一 1024 维（bge-m3），应用层做 L2 归一化，
--       索引使用 vector_l2_ops，单位向量下与余弦排序等价。
-- ============================================================

-- 1. 用户表（学生 / 教师 / 管理员）
create table public.sys_user (
    user_id    bigserial    primary key,
    student_no varchar(20)  not null unique,
    name       varchar(50)  not null,
    role       smallint     not null default 1 check (role in (1,2,3)),
    class_name varchar(50),
    email      varchar(100),
    password_hash varchar(160),
    created_at timestamp    not null default current_timestamp
);
comment on table public.sys_user is '用户表：学生、指导教师、管理员共用';
comment on column public.sys_user.role is '1学生 2教师 3管理员';

comment on column public.sys_user.password_hash is '自注册账号的带盐口令校验值。空值仅供预设账号外部认证';
-- 2. 选题表
create table public.topic (
    topic_id      bigserial    primary key,
    student_id    bigint       not null references public.sys_user(user_id),
    title         varchar(200) not null,
    field         varchar(50),
    course_name   varchar(100) not null default '综合课程设计II',
    advisor       varchar(50),
    target_words  integer      not null default 6000 check (target_words > 0),
    current_version integer    not null default 1,
    status        smallint     not null default 0 check (status between 0 and 4),
    format_template text,
    created_at    timestamp    not null default current_timestamp,
    updated_at    timestamp    not null default current_timestamp
);
comment on table public.topic is '论文/报告选题，一名学生一篇';
comment on column public.topic.status is '0选题 1大纲 2写作 3查重 4定稿';
comment on column public.topic.format_template is '格式模板参数JSON：行距、正文字号、页脚页码、上/左页边距';

-- 3. 大纲表（保留历史版本）
create table public.outline (
    outline_id bigserial primary key,
    topic_id   bigint    not null references public.topic(topic_id) on delete cascade,
    version_no integer   not null check (version_no > 0),
    content    text      not null,
    approved   smallint  not null default 0 check (approved in (0,1)),
    created_at timestamp not null default current_timestamp,
    constraint uk_outline_version unique (topic_id, version_no)
);
comment on table public.outline is '大纲：同一选题可保存多版，教师审定后 approved=1';

-- 4. 章节/段落表
create table public.section (
    section_id   bigserial    primary key,
    topic_id     bigint       not null references public.topic(topic_id) on delete cascade,
    parent_id    bigint       references public.section(section_id) on delete cascade,
    section_no   varchar(20)  not null,
    heading      varchar(200) not null,
    level        smallint     not null default 1 check (level between 1 and 3),
    content      text,
    word_count   integer      not null default 0,
    order_no     integer      not null default 0,
    section_type smallint     not null default 2 check (section_type between 1 and 6),
    status       smallint     not null default 1 check (status in (1,2)),
    search_text  text,
    revision bigint not null default 0,
    term_count integer not null default 0,
    created_at   timestamp    not null default current_timestamp,
    updated_at   timestamp    not null default current_timestamp
);
comment on table public.section is '章节即最小写作单元，查重与引用校验均以段落为粒度';
comment on column public.section.section_type is '1摘要 2正文 3结论 4参考文献 5致谢 6附录';
comment on column public.section.search_text is '应用层二元切分后的词串，供关键词召回';

-- 5. 段落向量表
create table public.section_embedding (
    section_id bigint       primary key references public.section(section_id) on delete cascade,
    model_name varchar(50)  not null,
    dim        smallint     not null check (dim = 1024),
    embedding  vector(1024) not null,
    updated_at timestamp    not null default current_timestamp
);
comment on table public.section_embedding is '段落向量（1:1），HNSW 索引走 vector_l2_ops';

-- 6. 参考文献表
create table public.reference (
    ref_id     bigserial    primary key,
    topic_id   bigint       not null references public.topic(topic_id) on delete cascade,
    ref_no     integer      not null check (ref_no > 0),
    ref_type   char(1)      not null default 'J' check (ref_type in ('M','J','C','D','W','P')),
    authors    varchar(200) not null,
    title      varchar(300) not null,
    source     varchar(200) not null,
    pub_year   integer,
    volume     varchar(30),
    pages      varchar(40),
    doi        varchar(100),
    url        varchar(300),
    raw_text   varchar(500) not null,
    is_foreign smallint     not null default 0 check (is_foreign in (0,1)),
    format_ok  smallint     not null default 0 check (format_ok in (0,1)),
    constraint uk_ref_no unique (topic_id, ref_no)
);
comment on table public.reference is '参考文献著录项，raw_text 保留原始著录串用于格式检查';
comment on column public.reference.ref_type is 'M专著 J期刊 C会议 D学位 P专利 W网络';

-- 7. 参考文献向量表（引用语义核验用）
create table public.reference_embedding (
    ref_id     bigint       primary key references public.reference(ref_id) on delete cascade,
    model_name varchar(50)  not null,
    dim        smallint     not null default 1024 check (dim = 1024),
    embedding  vector(1024) not null,
    updated_at timestamp    not null default current_timestamp
);
comment on table public.reference_embedding is '文献题录+摘要向量，用于引用句与文献内容的语义一致性判断';

-- 8. 引用标记表
create table public.citation (
    citation_id  bigserial   primary key,
    topic_id     bigint      not null references public.topic(topic_id) on delete cascade,
    section_id   bigint      not null references public.section(section_id) on delete cascade,
    ref_id       bigint      references public.reference(ref_id) on delete set null,
    ref_no       integer     not null,
    marker       varchar(30) not null,
    context_text text,
    char_offset  integer,
    verify_status smallint   not null default 0 check (verify_status between 0 and 3),
    similarity   numeric(6,4),
    issue        varchar(300),
    created_at   timestamp   not null default current_timestamp
);
comment on table public.citation is '正文引用标记，逐句记录上下文供校验与回溯';
comment on column public.citation.verify_status is '0待校验 1通过 2可疑 3无效';

-- 9. 版本表
create table public.version (
    version_id    bigserial   primary key,
    topic_id      bigint      not null references public.topic(topic_id) on delete cascade,
    version_no    integer     not null check (version_no > 0),
    word_count    integer     not null default 0,
    section_cnt   integer     not null default 0,
    reference_cnt integer     not null default 0,
    content_hash  varchar(64) not null,
    change_summary varchar(300),
    created_by    bigint      references public.sys_user(user_id),
    created_at    timestamp   not null default current_timestamp,
    constraint uk_version_no unique (topic_id, version_no)
);
comment on table public.version is '提交快照：字数、段落数、文献数与内容指纹';

-- 10. 评阅意见表
create table public.feedback (
    feedback_id bigserial    primary key,
    topic_id    bigint       not null references public.topic(topic_id) on delete cascade,
    section_id  bigint       references public.section(section_id) on delete cascade,
    teacher_id  bigint       references public.sys_user(user_id),
    content     varchar(1000) not null,
    severity    smallint     not null default 1 check (severity between 1 and 3),
    status      smallint     not null default 0 check (status in (0,1,2)),
    created_at  timestamp    not null default current_timestamp
);
comment on table public.feedback is '教师评阅意见，可挂到段落';
comment on column public.feedback.status is '0待处理 1已采纳 2已忽略';

-- 11. 里程碑表
create table public.milestone (
    milestone_id bigserial   primary key,
    topic_id     bigint      not null references public.topic(topic_id) on delete cascade,
    name         varchar(50) not null,
    due_date     date        not null,
    status       smallint    not null default 0 check (status in (0,1,2)),
    finished_at  timestamp,
    remark       varchar(200)
);
comment on table public.milestone is '写作里程碑：开题、初稿、查重、定稿';
comment on column public.milestone.status is '0未开始 1进行中 2已完成';

-- 12. 查重任务表
create table public.dup_check (
    check_id       bigserial  primary key,
    topic_id       bigint     not null references public.topic(topic_id) on delete cascade,
    strategy       smallint   not null default 2 check (strategy in (1,2,3)),
    threshold      numeric(4,3) not null default 0.850,
    section_cnt    integer    not null default 0,
    hit_cnt        integer    not null default 0,
    dup_words      integer    not null default 0,
    dup_rate       numeric(6,4),
    max_similarity numeric(6,4),
    cost_ms        integer,
    mode_note text,
    sentence_aware boolean    not null default false,
    created_at     timestamp  not null default current_timestamp
);
comment on table public.dup_check is '查重自查任务，一次检查一条汇总记录';
comment on column public.dup_check.strategy is '1纯向量 2向量+关键词RRF 3全文比对';
comment on column public.dup_check.sentence_aware is '是否由当前版本生成（含句式与实体分析），false 为旧版记录';

-- 13. 查重命中表
create table public.dup_hit (
    hit_id            bigserial  primary key,
    check_id          bigint     not null references public.dup_check(check_id) on delete cascade,
    section_id        bigint     not null references public.section(section_id) on delete cascade,
    matched_section_id bigint    not null references public.section(section_id) on delete cascade,
    similarity        numeric(6,4) not null,
    risk_level        smallint   not null default 1 check (risk_level in (1,2)),
    snippet           varchar(300),
    pair_json         text,
    group_json        text,
    evidence text,
    constraint uk_dup_pair unique (check_id, section_id, matched_section_id)
);
comment on table public.dup_hit is '疑似重复段落对，risk_level 1高 2中';
comment on column public.dup_hit.snippet is '重复片段摘录，便于前端高亮';
comment on column public.dup_hit.pair_json is '块级分项评分与实体对照（JSON），刷新页面后仍可还原标注';
comment on column public.dup_hit.group_json is '句组相似度（JSON），用于整句级别的标黄确认';

-- 14. 格式检查问题表
create table public.format_issue (
    issue_id   bigserial   primary key,
    topic_id   bigint      not null references public.topic(topic_id) on delete cascade,
    section_id bigint      references public.section(section_id) on delete cascade,
    rule_code  varchar(30) not null,
    severity   smallint    not null default 1 check (severity between 1 and 3),
    message    varchar(300) not null,
    fixed      smallint    not null default 0 check (fixed in (0,1)),
    created_at timestamp   not null default current_timestamp
);
comment on table public.format_issue is '格式规范检查结果，rule_code 对应规则表';

-- 15. 写作日志表（写作数据画像）
create table public.writing_log (
    log_id           bigserial primary key,
    topic_id         bigint    not null references public.topic(topic_id) on delete cascade,
    log_date         date      not null,
    words_added      integer   not null default 0,
    minutes          integer   not null default 0,
    sections_touched integer   not null default 0,
    constraint uk_writing_log unique (topic_id, log_date)
);
comment on table public.writing_log is '按天记录写作量，用于写作画像与进度预测';

-- ==================== 协作与版本扩展 ====================

-- 树形提纲：摘要/参考文献等不编号部分 node_no 为空
create table public.outline_node (
    node_id    bigserial    primary key,
    topic_id   bigint       not null references public.topic(topic_id) on delete cascade,
    parent_id  bigint       references public.outline_node(node_id) on delete cascade,
    node_no    varchar(20),
    title      varchar(200) not null,
    level      smallint     not null default 1 check (level between 1 and 4),
    order_no   integer      not null default 0,
    note       varchar(300),
    section_id bigint       references public.section(section_id) on delete set null,
    created_at timestamp    not null default current_timestamp,
    updated_at timestamp    not null default current_timestamp
);
comment on table public.outline_node is '树形提纲节点：parent_id 构成层级，order_no 为同级顺序，node_no 由整树重排生成';

-- 版本快照正文：回滚与差异对比的数据来源
create table public.version_section (
    version_id  bigint       not null references public.version(version_id) on delete cascade,
    section_id  bigint       not null,
    section_no  varchar(20),
    heading     varchar(200) not null,
    level       smallint     not null default 1,
    order_no    integer      not null default 0,
    word_count  integer      not null default 0,
    content     text,
    primary key (version_id, section_id)
);
comment on table public.version_section is '版本快照中的章节正文，回滚与差异对比的数据来源';

-- 章节负责人（小组分工）
alter table public.section add column owner_id bigint references public.sys_user(user_id);
comment on column public.section.owner_id is '章节负责人，用于小组分工编辑';

-- 章节评论批注
create table public.section_comment (
    comment_id bigserial     primary key,
    topic_id   bigint        not null references public.topic(topic_id) on delete cascade,
    section_id bigint        not null references public.section(section_id) on delete cascade,
    user_id    bigint        references public.sys_user(user_id),
    content    varchar(1000) not null,
    resolved   smallint      not null default 0 check (resolved in (0,1)),
    created_at timestamp     not null default current_timestamp
);
comment on table public.section_comment is '章节评论批注，resolved=1 表示已处理';

-- ==================== 索引 ====================
create index idx_topic_student    on public.topic (student_id, status);
create index idx_section_topic    on public.section (topic_id, order_no);
create index idx_section_type     on public.section (topic_id, section_type);
create index idx_ref_topic        on public.reference (topic_id);
create index idx_citation_section on public.citation (section_id);
create index idx_citation_ref     on public.citation (ref_id);
create index idx_citation_status  on public.citation (topic_id, verify_status);
create index idx_version_topic    on public.version (topic_id, version_no desc);
create index idx_feedback_topic   on public.feedback (topic_id, status);
create index idx_milestone_topic  on public.milestone (topic_id, due_date);
create index idx_dup_check_topic  on public.dup_check (topic_id, created_at desc);
create index idx_dup_hit_check    on public.dup_hit (check_id, similarity desc);
create index idx_format_topic     on public.format_issue (topic_id, fixed);
create index idx_writing_log      on public.writing_log (topic_id, log_date);
create index idx_outline_topic    on public.outline_node (topic_id, parent_id, order_no);
create index idx_version_section  on public.version_section (version_id, order_no);
create index idx_comment_section  on public.section_comment (section_id, created_at desc);
create index idx_comment_topic    on public.section_comment (topic_id, resolved);

-- 关键词召回索引：search_text 为二元切分后的词串
create index idx_section_fts on public.section
    using gin (to_tsvector('simple', search_text));



-- ==================== 补充：AI 建议表、向量 HNSW 索引与用户子模式 ====================


create table if not exists public.ai_suggestion (
    ai_sug_id  bigserial     primary key,
    topic_id   bigint        not null references public.topic(topic_id) on delete cascade,
    section_id bigint        references public.section(section_id) on delete cascade,
    kind       varchar(16)   not null,
    model      varchar(64),
    content    text,
    status     smallint      not null default 0 check (status in (0,1,2)),
    cost_ms    integer       not null default 0,
    created_at timestamp     not null default pg_systimestamp()
);
comment on table public.ai_suggestion is 'AI写作辅助建议：结构诊断/润色/引用复核，status 0新建 1采纳 2忽略';
create index if not exists idx_ai_sug_topic on public.ai_suggestion (topic_id, kind, created_at desc);

-- 向量近似检索索引（HNSW，L2 距离；单位向量下与余弦排序等价）
create index if not exists idx_section_embedding_hnsw
    on public.section_embedding using hnsw (embedding vector_l2_ops);
create index if not exists idx_reference_embedding_hnsw
    on public.reference_embedding using hnsw (embedding vector_l2_ops);

-- 用户子模式视图
create or replace view public.v_topic_progress as
select t.topic_id,
       t.title,
       u.name as student_name,
       u.student_no,
       t.target_words,
       coalesce(s.words_sum, 0) as words_sum,
       round(coalesce(s.words_sum, 0) * 100.0 / greatest(t.target_words, 1), 2) as finish_percent,
       coalesce(s.section_cnt, 0) as section_cnt,
       (select count(*) from public.reference r where r.topic_id = t.topic_id) as ref_cnt,
       t.status,
       t.updated_at
from public.topic t
join public.sys_user u on u.user_id = t.student_id
left join (select topic_id, sum(word_count) as words_sum, count(*) as section_cnt
           from public.section where section_type = 2 group by topic_id) s on s.topic_id = t.topic_id;

create or replace view public.v_feedback_pending as
select f.feedback_id,
       f.topic_id,
       t.title as topic_title,
       f.section_id,
       sec.heading as section_heading,
       f.teacher_id,
       u.name as teacher_name,
       f.content,
       f.severity,
       f.status,
       f.created_at
from public.feedback f
join public.topic t on t.topic_id = f.topic_id
left join public.section sec on sec.section_id = f.section_id
left join public.sys_user u on u.user_id = f.teacher_id
where f.status = 0;

grant select on public.v_topic_progress, public.v_feedback_pending to app_user;



-- ==================== 补充：BM25 段落词项倒排明细表 ====================
-- openGauss 内置全文排序只有 ts_rank（无 IDF、无长度归一化），
-- 因此单独建立 term + tf 明细表，由应用层在保存正文时同步维护，
-- 查重时在 SQL 内手写 BM25 公式完成排序。


create table if not exists public.section_term (
    section_id bigint      not null references public.section(section_id) on delete cascade,
    term       varchar(256) not null,
    tf         integer     not null default 1 check (tf > 0),
    constraint section_term_pkey primary key (section_id, term)
);
comment on table public.section_term is '段落词项倒排明细：term + tf，支撑自建 BM25 排序（openGauss 无内置 BM25）';
comment on column public.section_term.tf is '该词项在段落检索词串中的出现次数';
create index if not exists idx_section_term_term on public.section_term (term);
grant select, insert, update, delete on public.section_term to app_user;



grant usage on schema public to app_user;
grant select, insert, update, delete on all tables in schema public to app_user;
revoke insert, update, delete on public.v_topic_progress, public.v_feedback_pending from app_user;
grant usage, select on all sequences in schema public to app_user;
COMMIT;

