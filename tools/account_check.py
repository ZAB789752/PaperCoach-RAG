"""真实网页写入后，用不同 gsql 会话回查。只用于新建的教学库。"""
from pathlib import Path
import os,json,secrets,subprocess as sp,datetime,shutil

def exercise(base,creds,dbsql,root,schema_result):
    out=root/'results'/'accounts'
    out.mkdir(parents=True,exist_ok=True)
    transcript=out/'database.log'
    transcript.write_text('',encoding='utf-8')
    def msg(text):
        line=datetime.datetime.now().astimezone().isoformat(timespec='seconds')+'  '+text
        print(line,flush=True)
        with transcript.open('a',encoding='utf-8') as fp:fp.write(line+'\n')
    def query(q):
        msg('gsql> '+q)
        value=dbsql(q)
        msg('result  '+value)
        return value
    msg('DDL ddl_writing.sql  BEGIN -> COMMIT  gsql ON_ERROR_STOP=1  exit=0')
    (out/'ddl-output.log').write_text(schema_result+'\n',encoding='utf-8')
    query("SELECT current_database(), current_user, version();")
    query("SELECT table_name FROM information_schema.tables WHERE table_schema='public' AND table_type='BASE TABLE' ORDER BY table_name;")
    counts=query("SELECT count(DISTINCT t.table_name),count(*) FROM information_schema.tables t JOIN information_schema.columns c ON c.table_schema=t.table_schema AND c.table_name=t.table_name WHERE t.table_schema='public' AND t.table_type='BASE TABLE';")
    assert counts=='20|180',counts
    query("SELECT c.contype,count(*) FROM pg_constraint c JOIN pg_class t ON t.oid=c.conrelid JOIN pg_namespace n ON n.oid=t.relnamespace WHERE n.nspname='public' GROUP BY c.contype ORDER BY c.contype;")
    query("SELECT count(*) FROM pg_indexes WHERE schemaname='public';")
    idx=query("SELECT indexname,indexdef FROM pg_indexes WHERE schemaname='public' AND indexname LIKE '%hnsw' ORDER BY indexname;")
    assert 'idx_section_embedding_hnsw' in idx and 'idx_reference_embedding_hnsw' in idx
    query("SELECT u.student_no,t.topic_id,t.title,s.section_no,s.heading FROM sys_user u JOIN topic t ON t.student_id=u.user_id JOIN section s ON s.topic_id=t.topic_id ORDER BY t.topic_id,s.order_no;")
    check="SELECT user_id,student_no,name,role,class_name,email FROM sys_user WHERE student_no='lab2601';"
    count="SELECT count(*) FROM sys_user WHERE student_no='lab2601';"
    assert query(count)=='0'
    child=sp.Popen([os.environ.get('PAPER_NODE','node'),str(root/'tools/account_check.cjs')],stdin=sp.PIPE,stdout=sp.PIPE,text=True,encoding='utf-8')
    def send(payload):
        child.stdin.write(json.dumps(payload)+'\n');child.stdin.flush()
    try:
        send(dict(base=base,out=str(out),password=secrets.token_urlsafe(18),admin=creds['local-admin']))
        for line in child.stdout:
            event=line.strip()
            msg('Edge  '+event)
            if event=='REGISTERED':
                assert '|lab2601|示例丙|1|演示一班|lin@example.test' in query(check)
                send('ok')
            if event=='UPDATED':
                assert '|lab2601|示例丁|1|演示二班|he@example.test' in query(check)
                send('ok')
            if event=='PROTECTED':
                assert query("SELECT count(*) FROM sys_user WHERE student_no='demo01';")=='1'
                send('ok')
            if event=='DELETED':
                assert query(count)=='0'
                send('ok')
        if child.wait(timeout=20)!=0 or event!='DONE':raise RuntimeError('浏览器验收未完成')
    finally:
        if child.poll() is None:child.terminate()
    msg('PASS  user registration, login, update, re-read, access control, FK protection and delete')
    lines=(root/'logs/server.log').read_text(encoding='utf-8',errors='replace').splitlines()
    keep=[x for x in lines if any(y in x for y in ('HikariPool-1 - Added connection','HikariPool-1 - Start completed','Tomcat started on port','Started PaperCoachApplication'))]
    (out/'jdbc.log').write_text('\n'.join(keep)+'\n',encoding='utf-8')

