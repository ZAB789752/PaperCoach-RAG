-- 仅适用于已有 V3 版本的副本，空库应改用 ddl_writing.sql。仅执行一次。
\c writing_db
\set ON_ERROR_STOP on
BEGIN;
ALTER TABLE public.sys_user ADD COLUMN password_hash varchar(160);
COMMENT ON COLUMN public.sys_user.password_hash IS '自注册账号的带盐口令校验值。空值仅供预设账号外部认证';
COMMIT;

