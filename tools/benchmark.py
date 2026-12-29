"""隔离库运行。所有样本只写会话临时表，结束回滚。需 pg8000 与本地 BGE-M3。"""
import json, os, re, time, statistics, math, sys
from pathlib import Path
from urllib.request import urlopen,Request
import pg8000
sys.stdout.reconfigure(encoding='utf-8')
out=Path(os.environ.get("BENCH_OUT","results"))
out.mkdir(exist_ok=True,parents=True)
root=Path(__file__).resolve().parents[1]
src=next((root/"paper-coach/src/main/java").rglob("WritingDao.java")).read_text(encoding="utf-8")
sql=(root/'tools/keyword_v1.sql').read_text(encoding='utf-8').replace('?','%s')
from cases import docs, noise, queries, tokens
cache={}
def vector(t):
 if t not in cache:
    req=Request(os.getenv('CHECK_EMBEDDING_URL','http://127.0.0.1:8000/embed'),json.dumps(dict(text=t)).encode(),headers={'Content-Type':'application/json'})
    r=json.load(urlopen(req,timeout=60))
    assert r['backend']=='bge-m3' and len(r['embedding'])==1024
    cache[t]='['+','.join('%.8f'%x for x in r['embedding'])+']'
 return cache[t]
db=pg8000.connect(host="127.0.0.1",port=int(os.getenv("PAPER_DB_PORT","15432")),user="app_user",database="writing_db",password=os.environ["PAPER_DB_PASSWORD"],timeout=120)
c=db.cursor()
def run(q,a=()):
 c.execute(q,a)
 return c.fetchall() if c.description else []
def timed(q,a):
 t=time.perf_counter(); v=run(q,a)
 return [r[0] for r in v],(time.perf_counter()-t)*1000
results=[];detail=[]
try:
 for q in ['create temporary table topic(topic_id bigint,title text)','insert into topic values(1,\'基准\')',
 'create temporary table section(section_id bigint primary key,topic_id bigint,section_no text,heading text,content text,search_text text,term_count int,word_count int)',
 'create temporary table section_term(section_id bigint,term varchar(256),tf int,primary key(section_id,term))',
 'create temporary table section_embedding(section_id bigint primary key, embedding vector(1024))',
 'create temporary table corpus(i int, body text,st text,v vector(1024), n int)',
 'create index bench_term on section_term(term)',"create index bench_gin on section using gin(to_tsvector('simple',search_text))"]:
    run(q)
 assert run('select count(*) from section')[0][0]==0
 for i,text in enumerate(docs+noise,1):
    ts=tokens(text)
    run('insert into corpus values(%s,%s,%s,cast(%s as vector),%s)',(i,text,' '.join(ts),vector(text),len(ts)))
 for _,_,text in queries:vector(text)
 last=0
 for n in (100,500,1000,5000):
    print("scale",n,flush=True)
    run(f"""insert into section select k,1,k::text,'',body,st,n,n+1 from generate_series({last+1},{n}) g(k)
           join corpus on i=case when k<=8 then k else 9+mod(k-9,{len(noise)}) end""")
    run(f"""insert into section_embedding select k,v from generate_series({last+1},{n}) g(k)
           join corpus on i=case when k<=8 then k else 9+mod(k-9,{len(noise)}) end""")
    run(f"""insert into section_term select section_id,term,count(*) from
             (select section_id,unnest(string_to_array(search_text,' ')) as term from section where section_id>{last}) x group by section_id,term""")
    for t in ['section','section_term','section_embedding']:run('analyze '+t)
    last=n
    assert run('select count(*) from section')[0][0]==n
    for target,kind,query in queries:
        ts=list(dict.fromkeys(tokens(query)))
        v=vector(query)
        args=(','.join(ts),0,20,v,v)
        if target==1 and kind=='复制':
            plan=run('EXPLAIN ANALYZE '+sql,args)
            (out/f'plan_{n}.txt').write_text('\n'.join(r[0] for r in plan),encoding='utf-8')
        b,bt=timed(sql,args)
        t,tt=timed("""select section_id from section where to_tsvector('simple',search_text) @@ to_tsquery('simple',%s)
                 order by ts_rank(to_tsvector('simple',search_text),to_tsquery('simple',%s)) desc,section_id limit 20""",(' | '.join(ts),)*2)
        a,at=timed("select section_id from section_embedding order by embedding <-> cast(%s as vector),section_id limit 20",(v,))
        f=time.perf_counter(); scores={}
        for seq in [b,a]:
            for rank,k in enumerate(seq,1): scores[k]=scores.get(k,0)+1/(60+rank)
        hybrid=sorted(scores,key=lambda k:(-scores[k],k))
        ht=bt+at+1000*(time.perf_counter()-f)
        for label,seq,ms in [('ts_rank',t,tt),('BM25',b,bt),('BGE-M3',a,at),('RRF',hybrid,ht)]:
            rank=seq.index(target)+1 if target in seq else 0
            detail.append(dict(n=n,kind=kind,label=label,target=target,query=query,rank=rank,top5=seq[:5],ms=round(ms,3)))
    for label in ('ts_rank','BM25','BGE-M3','RRF'):
        z=[r for r in detail if r['n']==n and r['label']==label]
        pos=[r for r in z if r['target']]
        tp=sum(r['target'] in r['top5'] for r in pos)
        den=sum(len(r['top5']) for r in z)
        times=sorted(r['ms'] for r in z)
        results.append(dict(n=n,method=label,recall5=round(tp/len(pos),4),mrr10=round(sum(1/r['rank'] for r in pos if 0<r['rank']<=10)/len(pos),4),
              precision5=round(tp/max(1,den),4),f1=round(2*tp/(len(pos)+den),4),mean=round(statistics.mean(times),2),p95=times[math.ceil(.95*len(times))-1]))
    for key,rows in [('summary',results),('detail',detail)]:
        (out/(key+'.json')).write_text(json.dumps(rows,ensure_ascii=False,indent=2),encoding='utf-8')
finally:
 db.rollback()
 db.close()
