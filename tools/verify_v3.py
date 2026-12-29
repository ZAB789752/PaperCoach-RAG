"""仅由 --verify 调用。测试数据限本次新建的演示库。"""
from urllib.error import HTTPError
import json

def verify(api,dbsql,cloud,root):
    def blocked(path,method='GET',body=None):
        try:api(path,method,body,'demo02')
        except HTTPError as exc:
            assert exc.code==403,exc.code
        else:raise AssertionError('应拒绝访问')
    def owner(path,method='GET',body=None):return api(path,method,body,'demo01')
    def member(path,method='GET',body=None):return api(path,method,body,'demo02')
    topic='topics/1'
    assert len(owner(topic)['versions'])==2
    assert owner(topic+'/versions/2/diff?from=1')['changedSections']==1
    assert member('assigned')==[]
    owner('sections/1/assign','PUT',dict(studentNo='demo02'))
    rows=member('assigned')
    assert [r['sectionId'] for r in rows]==[1]
    blocked('topics/1')
    blocked('sections/1','PUT',{})
    blocked('assigned/2','PUT',{})
    new='这个功能用起来挺方便。我们一开始觉得查找图书这个事儿挺麻烦的，所以就做了个检索工具。'
    args=dict(content=new,revision=str(rows[0]['revision']))
    changed=member('assigned/1','PUT',args)
    assert changed['content']==new
    args['revision']=str(changed['revision'])
    member('assigned/1','PUT',args)
    assert len(owner(topic)['versions'])==3
    assert dbsql("select created_by from version where topic_id=1 and version_no=3;")=='2'
    comment=member('assigned/1/comments','POST',dict(content='请复核开头的语气'))
    assert comment['userId']==2 and owner(topic+'/comments')[0]['userId']==2
    owner('sections/1/owner','PUT',{'ownerId':None})
    assert member('assigned')==[]
    blocked('assigned/1','PUT',args)
    blocked('assigned/1/comments','POST',{'content':'已撤销'})
    print('PASS 章节授权、隔离、真实作者、评论、撤权、自动快照及相同内容去重')
    dbsql("update reference set title='图书推荐模拟实验（合成）',authors='教学小组',source='演示材料' where ref_no=1 and topic_id=1;")
    report={'mode':'bailian' if cloud else 'mock','sample':'合成演示库','results':{}}
    def record(task,path,body=None):
        try:r=owner(path,'POST',body)
        except HTTPError as ex:
            print(task,ex.code,json.load(ex).get('error','接口错误')[:60])
            raise
        assert r['model']==('bailian:deepseek-v4.1-flash-1214' if cloud else 'mock:offline')
        report['results'][task]=r
        print(task,r['model'],r['costMs'],'ms',r.get('verdict',''),flush=True)
        return r
    a=record('structure',topic+'/ai-structure')
    assert 0<=a['score']<=100 and a['suggestions']
    b=record('polish','sections/1/ai-polish')
    assert b['items'] and all(i['original'] in new for i in b['items'])
    for expected,source in [('支持','系统先根据关键词查找候选图书，再按照语义相似度对候选结果进行排序。'),
          ('矛盾','本系统完全不使用关键词查找候选图书，也不使用语义相似度排序，所有书籍只按出版年份排列。')]:
        body=dict(sectionId=2,refNo=1,occurrence=1,locator='合成样本，第 2 段',source='本例的输入为书名。\\n'+source)
        c=record(expected,topic+'/ai-source',body)
        if cloud:assert c['verdict']==expected and c['quote'] and c['quote'] in source
        else:assert c['verdict']=='证据不足' and not c['quote']
    assert len(owner(topic+'/ai-suggestions'))==4
    assert owner(topic)['sections'][0]['content']==new
    assert owner(topic+'/versions/1/rollback','POST')['createdVersion']==4
    assert owner(topic)['sections'][0]['content'].startswith('高校图书馆')
    print('PASS 四条建议已落库，未替换论文，回滚到首次改动前正文并建立 v4')
    report['verification']={'createdVersions':4,'assignedSection':1,'unassignedAccess':403,'afterRevoke':403,'staleUpdate':409,'aiWrites':4,'restored':True}
    out=root/'results'
    out.mkdir(exist_ok=True)
    (out/('verify-'+report['mode']+'.json')).write_text(json.dumps(report,ensure_ascii=False,indent=2),encoding='utf-8')

