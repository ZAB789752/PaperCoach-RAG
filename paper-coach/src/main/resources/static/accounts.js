'use strict';
const by=id=>document.getElementById(id);
let authorization='',registration=false;
function flash(s,error=false){
  by('notice').hidden=false;by('notice').textContent=s;by('notice').classList.toggle('bad',error);
}
async function request(path,method='GET',data){
  const headers={'Content-Type':'application/json'};
  if(authorization)headers.Authorization=authorization;
  const r=await fetch('/api/'+path,{method,headers,credentials:'omit',cache:'no-store',body:data?JSON.stringify(data):undefined});
  const obj=await r.json().catch(()=>({}));
  if(!r.ok)throw Error(r.status===401?'账号或密码不正确':r.status===403?'当前账号无权执行此操作':obj.error||'请求未完成');
  return obj;
}
function mode(on){
  registration=on;by('extra').hidden=!on;
  by('registerMode').setAttribute('aria-pressed',String(on));by('loginMode').setAttribute('aria-pressed',String(!on));
  by('pass').minLength=on?12:1;by('pass').autocomplete=on?'new-password':'current-password';
  for(const field of by('extra').querySelectorAll('input'))field.required=on;
  by('submit').textContent=on?'提交注册':'登录';
  by('hint').textContent=on?'学号 4–20 位，密码 12–128 个字符。':'本页的登录凭据在刷新时清除。';
}
by('registerMode').onclick=()=>mode(true);
by('loginMode').onclick=()=>mode(false);
const role=['','学生','教师','管理员'];
function profile(p){
  by('identity').textContent='学号 / 工号　'+p.studentNo+'　　用户 ID　'+p.userId;
  for(const k of ['name','className','email'])by(k).value=p[k]||'';
}
function fields(prefix=''){
  const val=k=>by(prefix+k).value.trim();
  return {name:val('name'),className:val(prefix?'class':'className'),email:val('email')};
}
async function list(){
  const rows=await request('admin/accounts');by('users').replaceChildren();
  for(const row of rows){
    const tr=by('users').insertRow();
    for(const text of [row.userId,row.studentNo,row.name,role[row.role],row.className,row.email])
      tr.insertCell().textContent=text||'—';
    const action=tr.insertCell();
    if(row.role!==1){action.textContent='受保护';continue}
    const del=document.createElement('button');del.className='danger';del.textContent='删除';
    del.onclick=async()=>{
      if(!confirm('确认删除学生 '+row.studentNo+'？此操作无法撤销。'))return;
      try{await request('admin/accounts/'+row.userId,'DELETE');await list();flash('已删除学生 '+row.studentNo+'，列表已重新查询。')}
      catch(e){flash(e.message,true)}
    };
    action.append(del);
  }
}
by('auth').onsubmit=async e=>{
  e.preventDefault();by('submit').disabled=true;
  const no=by('account').value.trim(),password=by('pass').value;
  authorization='';
  try{
    if(registration){
      const p=await request('account/register','POST',{studentNo:no,password,...fields('reg')});
      by('pass').value='';mode(false);flash('注册成功，用户 ID '+p.userId+'。请登录核对资料。');return;
    }
    authorization='Basic '+btoa(String.fromCharCode(...new TextEncoder().encode(no+':'+password)));
    const p=await request('account/me');
    if(p.role===3)await list();else profile(p);
    by('entry').hidden=true;by('auth').reset();by('logout').hidden=false;
    by('badge').textContent=role[p.role]+'　'+p.studentNo;
    by('title').textContent=p.role===3?'管理账户':'我的账户';
    by('info').textContent='身份已验证，角色来自服务端。';
    by('admin').hidden=p.role!==3;by('profile').hidden=p.role===3;
    flash('登录成功，已读取账户数据。');
  }catch(e){authorization='';flash(e.message,true)}finally{by('submit').disabled=false}
};
by('edit').onsubmit=async e=>{
  e.preventDefault();
  try{profile(await request('account/me','PUT',fields()));flash('修改已保存。可点击“从数据库重读”复核。')}
  catch(e){flash(e.message,true)}
};
by('refreshMe').onclick=async()=>{try{profile(await request('account/me'));flash('已从数据库重新读取个人资料。')}catch(e){flash(e.message,true)}};
by('refresh').onclick=()=>list().catch(e=>flash(e.message,true));
by('logout').onclick=()=>{authorization='';location.replace('/accounts.html')};
