"""Windows 本地启动器。默认仅运行一次性演示库。日常数据库必须显式指定 --existing。"""
import argparse,base64,json,os,secrets,shutil,socket,subprocess as sp,sys,time,urllib.request as http,webbrowser
from pathlib import Path
from getpass import getpass

ROOT=Path(__file__).resolve().parent
os.chdir(ROOT)
def check_port(port):
    with socket.socket() as s:
        try:s.bind(('127.0.0.1',port))
        except OSError:raise SystemExit(f'本机 {port} 已被占用，请先关闭对应实例，或选择其他端口。')
def token(): return 'Pc!9'+secrets.token_hex(7)
def docker(*args,stdin=None,env=None):
    p=sp.run(['docker',*args],input=stdin.encode('utf-8') if stdin else None,capture_output=True,env=env)
    if p.returncode:
        # 隐藏可能带初始化密码的数据库错误行
        if stdin and 'password' in stdin.lower():raise RuntimeError('数据库账号初始化失败')
        raise RuntimeError(p.stderr.decode('utf-8','replace')[-600:])
    return p.stdout.decode('utf-8','replace').strip()
def dbsql(sql,db='writing_db'):
    return docker('exec','-i','-u','omm',name,'bash','-lc',
        'gsql -h 127.0.0.1 -p 5432 -U omm -W "$GS_PASSWORD" -d '+db+' -t -A -v ON_ERROR_STOP=1',stdin=sql)
def read(file):return Path(file).read_text(encoding="utf-8-sig")
def spawn(cmd,log,env):
    with open(log,'wb') as fp:
        p=sp.Popen(cmd,stdout=fp,stderr=sp.STDOUT,env=env,creationflags=getattr(sp,'CREATE_NO_WINDOW',0))
    procs.append(p)
    return p
def wait(proc,port,seconds):
    for _ in range(seconds):
        if proc.poll() is not None:return False
        try:
            with socket.create_connection(('127.0.0.1',port),timeout=.5):return True
        except OSError:time.sleep(1)
    return False
def api(path,method='GET',body=None,actor=None):
    auth=base64.b64encode(((actor or user)+':'+creds[actor or user]).encode()).decode()
    req=http.Request(base+'/api/'+path,method=method,data=None if body is None else json.dumps(body).encode(),
        headers={'Authorization':'Basic '+auth,'Content-Type':'application/json'})
    with http.urlopen(req,timeout=240) as r:return json.load(r)
def java_args(mod):
    jar=ROOT/mod/'target'/(mod+'-0.1.0.jar')
    if not jar.exists():raise RuntimeError('缺少 JAR，请先构建 '+mod)
    return ['java','-jar',str(jar)]

parser=argparse.ArgumentParser()
parser.add_argument('--existing',action='store_true',help='使用已升级的 writing_db，不初始化，不清空')
parser.add_argument('--cloud',action='store_true',help='启用百炼 DeepSeek，联网调用会产生费用')
parser.add_argument('--team',action='store_true',help='打开双学生协作演示，在不同浏览器登录')
parser.add_argument('--verify-users',action='store_true',help='一次性库运行浏览器用户管理测试，需 Node、Playwright 与 Edge')
parser.add_argument('--accounts',action='store_true',help='打开 Web 账户中心')
parser.add_argument('--web',action='store_true')
parser.add_argument('--benchmark',action='store_true',help='仅在一次性演示库对比两版 BM25')
parser.add_argument('--verify',action='store_true',help='演示验证后退出')
parser.add_argument('--api-port',type=int,default=18086)
parser.add_argument('--db-port',type=int)
parser.add_argument('--model-port',type=int,default=18006)
parser.add_argument('--model-dir',default=os.getenv('PAPER_MODEL_DIR','models/bge-m3'))
parser.add_argument('--no-model',action='store_true')
parser.add_argument('--user',default=os.getenv('PAPER_USER','local-admin'))
args=parser.parse_args()
if args.verify_users:
    if args.existing or args.cloud or args.benchmark or args.team:parser.error('仅在独立演示库离线验证账号')
    args.no_model=True
    args.user='local-admin'
if args.accounts:args.web=True
if args.team:
    if args.existing or args.verify or args.benchmark:parser.error('双人演示只能单独启动临时库')
    args.web=True
    args.user='demo01'
if args.cloud and args.benchmark:parser.error('检索基准不需要云服务')
cloud=args.cloud or (args.existing and os.getenv('AI_MODE')=='api')
cloud_key=os.environ.pop('DASHSCOPE_API_KEY','') if cloud else ''
os.environ.pop('DASHSCOPE_API_KEY',None)
if cloud and not cloud_key.strip():parser.error('请在本机配置 DASHSCOPE_API_KEY 后重新启动')
if cloud:print('百炼云模型已启用。仅提交获授权内容，调用会计费。')
else:print('当前为离线示例，未调用云模型。')
if args.verify and args.user!='local-admin':parser.error('验证模式请用 local-admin')
if (args.verify or args.benchmark) and args.existing:parser.error('验证只适用演示库')
base='http://127.0.0.1:'+str(args.api_port)
port=args.db_port or (15432 if args.existing else 25436)
check_port(args.api_port)
if not args.existing:check_port(port)
if not shutil.which('java'):raise SystemExit('需要 Java 21，请配置 PATH。')
name='pc-demo-'+secrets.token_hex(5)
procs=[];created=False
logs=ROOT/'logs';logs.mkdir(exist_ok=True)
user=args.user
try:
    if args.existing:
        dbpass=os.getenv('PAPER_DB_PASSWORD') or getpass('app_user 的数据库口令（不回显）: ')
        accounts=os.getenv('PAPER_ACCOUNTS')
        if not accounts:raise SystemExit('需事先配置 PAPER_ACCOUNTS，详见 README.md。')
        creds=dict(p.split('=',1) for p in accounts.split(';'))
        pwd=creds[user]
    else:
        dbpass=token()
        creds={k:token() for k in ('local-admin','demo01','demo02','teacher01')}
        accounts=';'.join(k+'='+v for k,v in creds.items())
        pwd=creds[user]
        print('正在初始化独立演示库。退出后该库随容器清除，勿录入正式论文。')
        if not shutil.which('docker'):raise SystemExit('需要 Docker Desktop 和 opengauss:6.0.5 本地镜像。')
        docker('image','inspect','--format','{{.Id}}',os.getenv('PAPER_DB_IMAGE','opengauss:6.0.5'))
        docker('run','--name',name,'--rm','--shm-size=1g','--cap-add=SYS_RESOURCE','--cap-add=SYS_NICE',
               '--cap-add=IPC_LOCK','--cap-add=SYS_PTRACE','-d','-e','GAUSSLOG=/var/lib/opengauss/log',
               '-e','GS_PASSWORD','-e','GS_NODENAME=gaussqa','-p',f'127.0.0.1:{port}:5432',os.getenv('PAPER_DB_IMAGE','opengauss:6.0.5'),
               env={**os.environ,'GS_PASSWORD':token()})
        created=True
        for _ in range(100):
            time.sleep(2)
            try:
                if dbsql('select 1;','postgres')=='1':
                    with socket.create_connection(('127.0.0.1',port),timeout=1):pass
                    time.sleep(3)
                    if dbsql('select 1;','postgres')=='1':break
            except (RuntimeError,OSError):pass
        else:raise RuntimeError('演示库未就绪，请检查 Docker 和可用内存。')
        # 镜像初始化会重启服务，先分别检查两个对象。仅用于本次新建的演示容器。
        for attempt in range(10):
            try:
                if dbsql("select count(*) from pg_database where datname='writing_db';",'postgres')=='0':
                    dbsql("create database writing_db;",'postgres')
                if dbsql("select count(*) from pg_roles where rolname='app_user';",'postgres')=='0':
                    dbsql("create user app_user with password '"+dbpass+"';",'postgres')
                if dbsql('select 1;')=='1':break
            except RuntimeError:
                if attempt==9:raise
                time.sleep(2)
        else: raise RuntimeError('演示库账户未就绪')
        schema_result=dbsql(read('ddl_writing.sql').split('\n',1)[1])
        dbsql(read('demo.sql'))
    if args.benchmark:
        sp.run([sys.executable,'-u','tools/compare.py'],check=True,
               env={**os.environ,'PAPER_DB_PASSWORD':dbpass,'PAPER_DB_PORT':str(port)})
        raise SystemExit(0)
    model=Path(args.model_dir)
    check_port(args.model_port)
    available=False
    if not args.no_model and model.is_dir():
        print('加载本地 BGE-M3 权重…')
        p=spawn([sys.executable,'-u','serve_embedding.py','--port',str(args.model_port),'--model-dir',str(model)],
                logs/'model.log',{**os.environ,'HF_HUB_OFFLINE':'1','OMP_NUM_THREADS':'4','PYTHONIOENCODING':'utf8'})
        available=wait(p,args.model_port,150)
    if not available:print('未加载 BGE-M3。新正文仍支持关键词与文字查重，语义相关功能受限。')
    env={**os.environ,'PAPER_DB_PASSWORD':dbpass,'SPRING_DATASOURCE_URL':f'jdbc:postgresql://127.0.0.1:{port}/writing_db',
         'SERVER_PORT':str(args.api_port),'CHECK_EMBEDDING_URL':f'http://127.0.0.1:{args.model_port}/embed',
         'PAPER_ACCOUNTS':accounts,'AI_MODE':'api' if cloud else 'mock','AI_PROVIDER':'bailian','AI_MODEL':os.getenv('AI_MODEL','deepseek-v4.1-flash-1214'),
         'AI_BASE_URL':'https://dashscope.aliyuncs.com/compatible-mode/v1','DASHSCOPE_API_KEY':cloud_key}
    p=spawn(java_args('paper-coach'),logs/'server.log',env)
    if not wait(p,args.api_port,80):raise RuntimeError('后端未能启动，请查看 logs/server.log')
    if args.verify_users:
        from tools.account_check import exercise
        exercise(base,creds,dbsql,ROOT,schema_result)
        raise SystemExit(0)
    rows=api('topics')
    if not args.existing and user=='local-admin':
        print('检索词项',api('admin/rebuild-terms','POST'))
        if available:print('向量补算',api('admin/repair-vectors','POST'))
        r=api('topics/1/dup-check','POST')
        print('演示查重',r['modeNote'],r['dupWords'],'字',r['hitCount'],'对')
        if r['dupWords']!=51 or r['hitCount']!=2:raise RuntimeError('演示查重统计不符合预期')
        if args.verify:
            if not __debug__:raise SystemExit('验证需要启用 Python 断言')
            from urllib.error import HTTPError
            # 只对退出即回收的演示库进行写入测试
            check=api('topics/1/dup-check?high=0.9123&low=0.731','POST')
            current=api('topics/1',actor='demo01')
            latest=current['latestCheck']
            assert latest['checkId']==check['checkId'] and latest['thresholdHigh']==0.9123 and latest['thresholdLow']==0.731
            assert '参检 93 字' in latest['modeNote'] and '历史' not in latest['modeNote']
            assert latest['dupWords']==51 and len(latest['hits'])==2
            assert all(not h['matchedSectionText'] and not h['evidence']['targetText'] for h in latest['hits'])
            spans=[(x['first'],x['last']) for h in latest['hits'] for x in h['evidence']['spans']]
            assert sorted(spans)==[(1,31),(33,52)],spans
            print('阈值回读、学生侧脱敏及两处重合位置通过',sorted(spans))
            sec=current['sections'][0]
            args2={'revision':str(sec['revision']),'content':sec['content']+'。修改记录。'}
            path='sections/'+str(sec['sectionId'])+'?embed=false'
            api(path,'PUT',args2,'demo01')
            assert '历史结果' in api('topics/1',actor='demo01')['latestCheck']['modeNote']
            try:api(path,'PUT',args2,'demo01')
            except HTTPError as e:assert e.code==409
            else:raise AssertionError('版本冲突未拒绝')
            print('历史报告提示与并发冲突 409 通过')
            from tools.verify_v3 import verify
            verify(api,dbsql,cloud,ROOT)
    print('可访问选题数',len(rows))
    if args.verify:print('PASS')
    elif args.web:
        if not args.existing:print('本次演示账号',user,'一次性口令',pwd)
        if args.team:print('请另开隐私窗口访问',base,'受邀账号 demo02 一次性口令',creds['demo02'])
        webbrowser.open(base+('/accounts.html' if args.accounts else ''))
        input('演示完成后按回车关闭服务。')
    else:
        sp.run(java_args('paper-coach-desktop'),env={**os.environ,'PAPER_API':base,'PAPER_USER':user,'PAPER_PASSWORD':pwd},check=True)
finally:
    for p in reversed(procs):
        if p.poll() is None:
            p.terminate()
            try:p.wait(12)
            except sp.TimeoutExpired:p.kill()
    if created:
        try:docker('stop','-t','8',name)
        except RuntimeError:print('请检查演示容器是否仍在运行',name)

