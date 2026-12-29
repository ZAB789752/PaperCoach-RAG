const {chromium}=require('playwright'),assert=require('node:assert/strict'),path=require('node:path');
const input=require('node:readline').createInterface({input:process.stdin,terminal:false})[Symbol.asyncIterator]();
const receive=async()=>JSON.parse((await input.next()).value);
const stop=async key=>{console.log(key);assert.equal(await receive(),'ok')};
(async()=>{
const {base,out,password,admin}=await receive();
const browser=await chromium.launch({channel:'msedge',headless:true});
try{
 const page=await browser.newPage({viewport:{width:1180,height:790},deviceScaleFactor:1.35});
 page.setDefaultTimeout(14000);
 page.on('dialog',d=>d.accept());
 page.on('response',r=>{if(r.url().includes('/api/'))console.log(r.request().method()+' '+new URL(r.url()).pathname+' HTTP '+r.status())});
 const fill=async values=>{for(const [k,v] of Object.entries(values))await page.fill('#'+k,v)};
 const shot=name=>page.screenshot({path:path.join(out,name+'.png'),fullPage:true});
 const request=async (action,uri,status)=>{
   let [r]=await Promise.all([page.waitForResponse(r=>new URL(r.url()).pathname===uri),action()]);
   assert.equal(r.status(),status);
   if(status<300)assert.doesNotMatch(await r.text(),/password_hash|passwordHash|pbkdf2-sha256/);
 };
 const click=key=>page.click('#'+key);
 const login=async (account,pass,status)=>{
    await fill({account,pass});await request(()=>click('submit'),'/api/account/me',status);
 };
 await page.goto(base+'/accounts.html');
 await click('registerMode');
 await fill({account:'lab2601',pass:password,regname:'示例丙',regclass:'演示一班',regemail:'lin@example.test'});
 await request(()=>click('submit'),'/api/account/register',201);
 await page.getByText('注册成功',{exact:false}).waitFor();await stop('REGISTERED');
 await click('registerMode');await fill({pass:password});
 await request(()=>click('submit'),'/api/account/register',409);
 await click('loginMode');await login('lab2601',password,200);
 await page.waitForSelector('#profile:visible');await shot('01-registered');
 const code=await page.evaluate(async()=> (await fetch('/api/admin/accounts',{headers:{Authorization:authorization},credentials:'omit'})).status);
 assert.equal(code,403);
 await fill({name:'示例丁',className:'演示二班',email:'he@example.test'});
 await request(()=>page.click('#edit button.primary'),'/api/account/me',200);
 await page.getByText('修改已保存',{exact:false}).waitFor();
 await request(()=>click('refreshMe'),'/api/account/me',200);
 await page.getByText('已从数据库重新读取个人资料',{exact:false}).waitFor();
 assert.equal(await page.inputValue('#name'),'示例丁');
 await shot('02-updated');await stop('UPDATED');
 await click('logout');await page.waitForSelector('#auth:visible');await login('local-admin',admin,200);
 await page.waitForSelector('#admin:visible');
 const remove=async (key,status)=>{
 const tr=page.locator('#users tr').filter({hasText:key});
 const id=await tr.locator('td').first().textContent();
 await request(()=>tr.getByText('删除').click(),'/api/admin/accounts/'+id,status);
 };
 await remove('demo01',409);await page.getByText('已保留账号',{exact:false}).waitFor();
 await shot('03-protected');await stop('PROTECTED');
 await remove('lab2601',200);
 await page.getByText('已删除学生',{exact:false}).waitFor();await shot('04-deleted');await stop('DELETED');
 await click('logout');await page.waitForSelector('#auth:visible');
 await login('lab2601',password,401);
 console.log('DONE');
}finally{await browser.close();process.stdin.destroy()}
})().catch(err=>{console.error(err.name,err.message.split('\n')[0].slice(0,110));process.exitCode=1;process.stdin.destroy()});

