"""运行 run.bat --benchmark。仅连接启动器创建的临时库，临时表随事务回滚。"""
import json, os, math, statistics, time
from pathlib import Path
import pg8000
from cases import docs,noise,queries,tokens
root=Path(__file__).resolve().parents[1]
out=root/'results'
out.mkdir(exist_ok=True)
src=next((root/"paper-coach/src/main/java").rglob("WritingDao.java")).read_text(encoding="utf-8")
sql=[(root/'tools/keyword_v1.sql').read_text(encoding='utf-8'),src.split('String KEYWORD_SQL = """')[1].split('"""')[0]]
sql=[x.replace('?', '%s') for x in sql]
db=pg8000.connect(host="127.0.0.1",port=int(os.environ["PAPER_DB_PORT"]),user="app_user",database="writing_db",password=os.environ["PAPER_DB_PASSWORD"],timeout=120)
c=db.cursor()
def run(q,a=()):
    c.execute(q,a)
    return c.fetchall() if c.description else []
def save(name,value):
    (out/(name+'.json')).write_text(json.dumps(value,ensure_ascii=False,indent=2),encoding='utf-8')
def measure(n,unique):
    case='unique' if unique else 'repeat'
    print(case,n,flush=True)
    for t in ['section_term','section']:run('truncate table '+t)
    suffix="|| ' 批次' || k::text" if unique else ""
    stsuffix="|| ' 批次 ' || k::text" if unique else ""
    run(f"""insert into section select k,1,k::text,'',case when k<=8 then body else body {suffix} end,
        case when k<=8 then st else st {stsuffix} end, n+case when k>8 then {2 if unique else 0} else 0 end,n+1
        from generate_series(1,{n}) g(k) join corpus on i=case when k<=8 then k else 9+mod(k-9,{len(noise)}) end""")
    run("""insert into section_term select section_id,term,count(*) from
             (select section_id,unnest(string_to_array(search_text,' ')) as term from section) x group by section_id,term""")
    for t in ['section','section_term']:run('analyze '+t)
    cnt=run('select count(distinct content) from section')[0][0]
    assert cnt==(n if unique else len(docs)+len(noise)),cnt
    for i,(target,kind,query) in enumerate(queries):
        args=(','.join(dict.fromkeys(tokens(query))),0,20,None,None)
        for version in [i%2,1-i%2]:
            q=sql[version]
            if i==0:
                plan=run('EXPLAIN ANALYZE '+q,args)
                (out/f'{case}_{n}_v{version+1}.txt').write_text('\n'.join(r[0] for r in plan),encoding='utf-8')
            t=time.perf_counter()
            rows=run(q,args)
            ms=round((time.perf_counter()-t)*1000,3)
            ids=[r[0] for r in rows]
            bodies=[r[5] for r in rows]
            if version==1:assert len(set(bodies))==len(ids)
            assert all(r[6] is None and r[7]>0 and r[8] for r in rows)
            detail.append(dict(case=case,n=n,v=version+1,kind=kind,query=query,target=target,rank=ids.index(target)+1 if target in ids else 0,top5=ids[:5],repeated=len(ids[:5])-len(set(bodies[:5])),ms=ms))
    for v in (1,2):
        rows=[r for r in detail if (r['case'],r['n'],r['v'])==(case,n,v)]
        pos=[r for r in rows if r['target']]
        times=sorted(r['ms'] for r in rows)
        def hits(z):return sum(0<r['rank']<=5 for r in z)
        summary.append(dict(case=case,n=n,distinct=cnt,v=v,recall5=hits(pos)/len(pos),mrr10=round(sum(1/r['rank'] for r in pos if 0<r['rank']<=10)/len(pos),5),mean=round(statistics.mean(times),2),p95=times[math.ceil(.95*len(times))-1],repeated=sum(r['repeated'] for r in rows),negative=sum(bool(r['top5']) for r in rows if not r['target']),groups={k:hits([r for r in pos if r['kind']==k]) for k in ['复制','术语','短词','改写']}))
        print(summary[-1],flush=True)
    save('comparison',summary)
    save('queries',detail)
summary=[]; detail=[]
try:
    for q in ["create temporary table topic(topic_id bigint,title text)","insert into topic values(1,'基准')",
        "create temporary table section(section_id bigint primary key,topic_id bigint,section_no text,heading text,content text,search_text text,term_count int,word_count int)",
        "create temporary table section_term(section_id bigint,term varchar(256),tf int,primary key(section_id,term))",
        "create temporary table section_embedding(section_id bigint primary key, embedding vector(1024))",
        "create temporary table corpus(i int, body text,st text,n int)",
        "create index bench_term on section_term(term)"]:
        run(q)
    assert run('select count(*) from section')[0][0]==0
    for i,text in enumerate(docs+noise,1):
        ts=tokens(text)
        run('insert into corpus values(%s,%s,%s,%s)',(i,text,' '.join(ts),len(ts)))
    for n in (100,500,1000,5000):measure(n,False)
    measure(500,True)
    assert len(detail)==360
    print('PASS')
finally:
    db.rollback()
    db.close()
