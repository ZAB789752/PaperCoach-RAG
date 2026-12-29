const state = {
  topics: [], current: null, detail: null, users: [],
  outline: null, refs: null, feedbacks: null, comments: null, profile: null,
  dup: null, cite: null, format: null, structure: null, template: null,
  ai: null, aiCite: null, aiHistory: null,
  versionDiff: null, diffFrom: null, diffTo: null,
  tab: 'overview', busy: false, formMode: 'create'
};

const $ = (s) => document.querySelector(s);
const esc = (s) => (s == null ? '' : String(s).replace(/[&<>"']/g, c =>
  ({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c])));

function toast(msg) {
  const t = $('#toast');
  t.textContent = msg;
  t.classList.add('show');
  clearTimeout(t._timer);
  t._timer = setTimeout(() => t.classList.remove('show'), 2200);
}

async function api(path, opts = {}) {
  const res = await fetch(path, Object.assign({
    headers: {'Content-Type': 'application/json'}
  }, opts));
  if (!res.ok) {
    let msg = res.statusText;
    try { msg = (await res.json()).error || msg; } catch (e) {}
    throw new Error(msg);
  }
  return res.json();
}

function statusName(s) {
  return ['选题', '大纲', '写作', '查重', '定稿'][s] || '未知';
}

/** 章节标题本身可能已带编号，去掉重复前缀，避免显示成“1 1 引言”。 */
function secBody(s) {
  const no = (s && s.sectionNo) || '';
  const h = (s && s.heading) || '';
  return no && h.startsWith(no + ' ') ? h.slice(no.length + 1) : h;
}

const MODEL_NAMES = {
  'offline': '离线预置', 'qwen-plus': '通义千问增强版', 'qwen-max': '通义千问旗舰版',
  'qwen-turbo': '通义千问轻量版', 'deepseek-chat': 'DeepSeek 对话模型',
  'deepseek-v3': 'DeepSeek V3', 'deepseek-r1': 'DeepSeek R1',
  'deepseek-v4-pro-0813': 'DeepSeek V4 Pro', 'deepseek-v4-pro': 'DeepSeek V4 Pro',
  'deepseek-v4.1-flash-1214': 'DeepSeek V4.1 轻量版',
  'deepseek-v4.1-flash': 'DeepSeek V4.1 轻量版',
  'deepseek-v4-flash-0731': 'DeepSeek V4 轻量版'
};

/** 把 bailian:qwen-plus 这类模型标识转成中文名称，避免界面上出现英文 ID。 */
function modelName(m) {
  if (!m) return '内置规则';
  if(String(m).startsWith('mock:')) return '离线样例（未联网）';
  const s = String(m);
  const id = s.includes(':') ? s.slice(s.indexOf(':') + 1) : s;
  if (MODEL_NAMES[id]) return MODEL_NAMES[id];
  if (id.startsWith('qwen')) return '通义千问';
  if (id.startsWith('deepseek')) return 'DeepSeek';
  return '智能模型';
}

// ---------------- 基础渲染 ----------------

function renderTopics() {
  $('#topics').innerHTML = state.topics.map(t => `
    <div class="topic ${state.current === t.topicId ? 'active' : ''}" data-id="${t.topicId}">
      <div class="t">${esc(t.title)}</div>
      <div class="m">${esc(t.student)} · ${t.words} 字 · ${statusName(t.status)}</div>
    </div>`).join('');
  const count = $('#topicCount');
  if (count) count.textContent = state.topics.length;
  document.querySelectorAll('.topic').forEach(el => {
    el.onclick = () => loadTopic(Number(el.dataset.id));
  });
}

function renderHead() {
  const d = state.detail;
  if (!d) return;
  $('#paperTitle').textContent = d.title;
  $('#paperMeta').textContent =
    `${d.student}（${d.studentNo}） · ${d.field} · 指导教师 ${d.advisor} · ${d.courseName}`;
  $('#exportDocx').href = `/api/topics/${d.topicId}/export.docx`;
  $('#exportPdf').href = `/api/topics/${d.topicId}/export.pdf`;
  $('#exportMd').href = `/api/topics/${d.topicId}/export`;
}

function renderStats() {
  const d = state.detail;
  if (!d) { $('#stats').innerHTML = ''; return; }
  const pct = Math.min(100, Math.round(d.words / d.targetWords * 100));
  const dup = d.latestCheck;
  const cite = d.citations || [];
  const bad = cite.filter(c => c.verifyStatus === 2 || c.verifyStatus === 3).length;
  $('#stats').innerHTML = `
    <div class="stat"><div class="k">全文字数</div>
      <div class="v">${d.words} <small>/ ${d.targetWords}</small></div>
      <div class="bar"><i style="width:${pct}%"></i></div></div>
    <div class="stat"><div class="k">正文章节</div><div class="v">${d.sectionCount}</div></div>
    <div class="stat"><div class="k">参考文献</div><div class="v">${d.refCount}</div></div>
    <div class="stat"><div class="k">最近查重率</div>
      <div class="v">${dup ? (dup.dupRate * 100).toFixed(1) + '%' : '—'}</div></div>
    <div class="stat"><div class="k">引用问题</div>
      <div class="v">${bad || '—'}</div></div>`;
}

function renderOverview() {
  const d = state.detail;
  if (!d) return;
  const ms = d.milestones || [];
  const logs = d.writingLogs || [];
  const max = Math.max(1, ...logs.map(l => l.wordsAdded));
  const dup = d.latestCheck;
  $('#panel').innerHTML = `
    <div class="grid2">
      <div class="card">
        <h3>写作进度</h3>
        <div class="timeline">
          ${ms.map(m => `
            <div class="ms">
              <div class="dot ${m.status === 2 ? 'done' : m.status === 1 ? 'doing' : ''}"></div>
              <div style="flex:1"><div>${esc(m.name)}</div>
              <div class="small muted">截止 ${esc(m.dueDate)} · ${['未开始','进行中','已完成'][m.status]}${
                m.finishedAt ? ' · 完成于 ' + esc(m.finishedAt) : ''}</div></div>
              <button class="mini" onclick="cycleMilestone(${m.milestoneId}, ${m.status})">切换状态</button>
            </div>`).join('') || '<div class="muted small">暂无里程碑</div>'}
        </div>
        <div class="bars">
          ${logs.map(l => `<div class="b" title="${l.wordsAdded} 字 / ${l.minutes} 分钟">
             <i style="height:${Math.max(6, l.wordsAdded / max * 100)}%"></i>
             <span>${esc(l.logDate)}</span></div>`).join('')}
        </div>
        <div class="small muted" style="margin-top:8px">按天写作量（用于写作画像）</div>
      </div>
      <div class="card">
        <h3>最近一次查重</h3>
        ${dup ? `
          <div class="small muted">${esc(String(dup.checkId))} · 阈值 ${dup.thresholdHigh} / ${dup.thresholdLow}</div>
          <div style="font-size:32px;font-weight:700;margin:10px 0 2px">${(dup.dupRate * 100).toFixed(1)}%</div>
          <div class="small muted">命中 ${dup.hitCount} 处 · 最高相似度 ${dup.maxSimilarity.toFixed(3)} · 耗时 ${dup.costMs} 毫秒</div>
        ` : `<div class="empty">尚未查重，点击上方“查重自查”</div>`}
        <h3 style="margin-top:22px">版本</h3>
        <div class="small muted">当前共 ${(d.versions || []).length} 个快照，最近：${
          d.versions && d.versions[0] ? esc(d.versions[0].changeSummary) : '—'}</div>
        <div style="margin-top:14px"><button class="mini" onclick="switchTab('outline')">去编辑提纲</button>
          <button class="mini" onclick="switchTab('versions')">查看版本差异</button></div>
      </div>
    </div>`;
}

// ---------------- 提纲 ----------------

function outlineRows(nodes, depth) {
  return (nodes || []).map(n => {
    const label = n.nodeNo && n.title.startsWith(n.nodeNo + ' ')
      ? n.title.slice(n.nodeNo.length + 1) : n.title;
    const row = `
      <div class="onode" draggable="true" data-id="${n.nodeId}" style="margin-left:${depth * 20}px"
        ondragstart="dragStart(event)" ondragover="dragOver(event)" ondragend="dragEnd(event)"
        ondrop="dropNode(event)">
        <span class="drag">⋮⋮</span>
        ${n.nodeNo ? `<span class="ono">${esc(n.nodeNo)}</span>` : ''}
        <span class="otitle">${esc(label)}</span>
        ${n.note ? `<span class="small muted">${esc(n.note)}</span>` : ''}
        ${n.sectionId ? '<span class="chip ok">已同步</span>' : '<span class="chip">未同步</span>'}
        <span class="oact">
          <button class="mini" onclick="addOutline(${n.nodeId})">+子</button>
          <button class="mini" onclick="outlineMove(${n.nodeId}, -1)">↑</button>
          <button class="mini" onclick="outlineMove(${n.nodeId}, 1)">↓</button>
          <button class="mini" onclick="outlineIndent(${n.nodeId})">→</button>
          <button class="mini" onclick="outlineOutdent(${n.nodeId})">←</button>
          <button class="mini" onclick="editOutline(${n.nodeId})">改</button>
          <button class="mini danger" onclick="deleteOutline(${n.nodeId})">删</button>
        </span>
      </div>`;
    return row + outlineRows(n.children, depth + 1);
  }).join('');
}

function renderOutline() {
  if (!state.outline) {
    $('#panel').innerHTML = '<div class="card"><div class="empty">正在加载提纲…</div></div>';
    return;
  }
  const count = countNodes(state.outline);
  $('#panel').innerHTML = `
    <div class="card">
      <h3>树形提纲 <span class="chip">${count} 个节点</span>
        <span class="small muted" style="margin-left:8px">拖动行可排序；拖到行中部成为子节点</span></h3>
      <div id="outlineTree">${outlineRows(state.outline, 0) ||
        '<div class="empty">还没有提纲节点，先新增一级节点</div>'}</div>
      <div class="oroot" ondragover="dragOver(event)" ondrop="dropRoot(event)">拖到这里 → 移到第一级末尾</div>
      <div style="margin-top:14px;display:flex;gap:9px;flex-wrap:wrap">
        <button class="primary" onclick="addOutline(null)">新增一级节点</button>
        <button onclick="applyOutline()">生成 / 同步章节</button>
        <button onclick="saveOutlineVersion()">保存提纲版本</button>
        <button onclick="loadOutline()">刷新</button>
      </div>
      <div class="small muted" style="margin-top:10px">
        “生成 / 同步章节”会把提纲写入正文章节结构：新增节点建章节，已有节点更新标题、层级与顺序；
        正文字段不会被清空。
      </div>
    </div>`;
}

function countNodes(nodes) {
  return (nodes || []).reduce((n, x) => n + 1 + countNodes(x.children), 0);
}

function findNode(nodes, id) {
  for (const n of nodes || []) {
    if (n.nodeId === id) return n;
    const r = findNode(n.children, id);
    if (r) return r;
  }
  return null;
}

function findWithParent(nodes, id, parent) {
  for (const n of nodes || []) {
    if (n.nodeId === id) return {node: n, parent: parent || null, siblings: nodes};
    const r = findWithParent(n.children, id, n);
    if (r) return r;
  }
  return null;
}

async function loadOutline() {
  state.outline = await api(`/api/topics/${state.current}/outline`);
  if (state.tab === 'outline') render();
}

async function addOutline(parentId) {
  const title = prompt(parentId ? '子节点标题' : '一级节点标题');
  if (title == null || !title.trim()) return;
  try {
    await api(`/api/topics/${state.current}/outline`, {method: 'POST',
      body: JSON.stringify({parentId, title: title.trim()})});
    await loadOutline();
    toast('节点已添加');
  } catch (e) { toast(e.message); }
}

async function editOutline(nodeId) {
  const n = findNode(state.outline, nodeId);
  if (!n) return;
  const title = prompt('节点标题', n.title);
  if (title == null || !title.trim()) return;
  const note = prompt('节点要点（可留空）', n.note || '');
  try {
    await api(`/api/outline/${nodeId}`, {method: 'PUT',
      body: JSON.stringify({title: title.trim(), note: note || null})});
    await loadOutline();
    toast('已更新');
  } catch (e) { toast(e.message); }
}

async function deleteOutline(nodeId) {
  const n = findNode(state.outline, nodeId);
  if (!n) return;
  if (!confirm(`删除“${n.title}”及其所有子节点？已生成的章节不会被删除。`)) return;
  try {
    await api(`/api/outline/${nodeId}`, {method: 'DELETE'});
    await loadOutline();
    toast('节点已删除');
  } catch (e) { toast(e.message); }
}

async function moveOutline(nodeId, parentId, index) {
  try {
    await api(`/api/topics/${state.current}/outline/move`, {method: 'POST',
      body: JSON.stringify({nodeId, parentId, index})});
    await loadOutline();
  } catch (e) { toast(e.message); }
}

async function outlineMove(nodeId, dir) {
  const info = findWithParent(state.outline, nodeId);
  if (!info) return;
  const list = info.siblings;
  const i = list.indexOf(info.node);
  const j = i + dir;
  if (j < 0 || j >= list.length) return;
  await moveOutline(nodeId, info.node.parentId, j);
}

async function outlineIndent(nodeId) {
  const info = findWithParent(state.outline, nodeId);
  if (!info) return;
  const i = info.siblings.indexOf(info.node);
  if (i === 0) { toast('前面没有同级节点，无法降级'); return; }
  const prev = info.siblings[i - 1];
  await moveOutline(nodeId, prev.nodeId, (prev.children || []).length);
}

async function outlineOutdent(nodeId) {
  const info = findWithParent(state.outline, nodeId);
  if (!info || !info.parent) { toast('已经是第一级'); return; }
  await moveOutline(nodeId, info.parent.parentId, info.parent.orderNo + 1);
}

async function applyOutline() {
  if (!confirm('用当前提纲生成 / 同步正文章节结构？已有正文不会被清空。')) return;
  const btn = event && event.target;
  try {
    const r = await api(`/api/topics/${state.current}/outline/apply`, {method: 'POST'});
    toast(`已同步：新建 ${r.created} 个章节，更新 ${r.updated} 个`);
    state.detail = await api(`/api/topics/${state.current}`);
    await loadOutline();
  } catch (e) { toast(e.message); }
}

async function saveOutlineVersion() {
  try {
    const r = await api(`/api/topics/${state.current}/outline/version`, {method: 'POST'});
    toast(`提纲版本第 ${r.versionNo} 版已保存`);
  } catch (e) { toast(e.message); }
}

// 拖动排序
let dragId = null;

function dragStart(e) {
  const el = e.target.closest('.onode');
  if (!el) return;
  dragId = Number(el.dataset.id);
  e.dataTransfer.effectAllowed = 'move';
}

function dragOver(e) {
  e.preventDefault();
  document.querySelectorAll('.dragover').forEach(x => x.classList.remove('dragover'));
  const el = e.target.closest('.onode') || e.target.closest('.oroot');
  if (el && (!el.dataset.id || Number(el.dataset.id) !== dragId)) el.classList.add('dragover');
}

function dragEnd() {
  document.querySelectorAll('.dragover').forEach(x => x.classList.remove('dragover'));
  dragId = null;
}

async function dropNode(e) {
  e.preventDefault();
  e.stopPropagation();
  const el = e.target.closest('.onode');
  if (!el || dragId == null) return;
  const target = findNode(state.outline, Number(el.dataset.id));
  const info = findWithParent(state.outline, dragId);
  if (!target || !info || target.nodeId === dragId) { dragEnd(); return; }
  const rect = el.getBoundingClientRect();
  const y = e.clientY - rect.top;
  let parentId;
  let index;
  if (y < rect.height * 0.3) {
    parentId = target.parentId;
    index = target.orderNo;
    if (sameId(info.node.parentId, target.parentId) && info.node.orderNo < index) index--;
  } else if (y > rect.height * 0.7) {
    parentId = target.parentId;
    index = target.orderNo + 1;
    if (sameId(info.node.parentId, target.parentId) && info.node.orderNo < index) index--;
  } else {
    parentId = target.nodeId;
    index = (findNode(state.outline, target.nodeId).children || []).length;
  }
  const id = dragId;
  dragEnd();
  await moveOutline(id, parentId, index);
}

async function dropRoot(e) {
  e.preventDefault();
  if (dragId == null) return;
  const id = dragId;
  dragEnd();
  await moveOutline(id, null, (state.outline || []).length);
}

function sameId(a, b) {
  return a == null ? b == null : a === b;
}

// ---------------- 正文 ----------------

function renderText() {
  const d = state.detail;
  const comments = state.comments || [];
  const cCount = (id) => comments.filter(c => c.sectionId === id && c.resolved === 0).length;
  $('#panel').innerHTML = `<div class="card">
    <h3>正文（按章节分段写作，编辑时自动保存）</h3>
    ${(d.sections || []).map(s => {
      const isHead = s.level === 1 && (!s.content || !s.content.trim());
      const isRef = s.sectionType === 4;
      const badge = cCount(s.sectionId);
      return `<div class="sec">
        <div class="h">
          <div style="font-weight:${s.level === 1 ? 700 : 600}">
            <span class="no">${esc(s.sectionNo)}</span>${esc(secBody(s))}
            ${s.ownerName ? `<span class="chip" style="margin-left:8px">${esc(s.ownerName)}</span>` : ''}
            ${badge ? `<span class="chip mid" style="margin-left:6px">${badge} 条待处理评论</span>` : ''}
          </div>
          <div style="display:flex;gap:8px;align-items:center">
            <span class="small muted">${s.wordCount} 字</span>
            ${isRef ? `<span class="small muted">${d.refCount} 条文献</span>`
              : `<button class="mini" onclick="editSection(${s.sectionId})">${isHead ? '写正文' : '编辑'}</button>`}
          </div>
        </div>
        ${(!isHead && !isRef)
          ? `<div class="txt">${esc(s.content || '（空）')}</div>` : ''}
      </div>`;
    }).join('')}
  </div>`;
}

function editSection(sectionId) {
  const s = (state.detail.sections || []).find(x => x.sectionId === sectionId);
  if (!s) return;
  const mask = document.createElement('div');
  mask.className = 'modal';
  mask.innerHTML = `<div class="box editor">
    <h3>${esc(s.sectionNo)} ${esc(secBody(s))}
      <span id="saveState" class="savehint">自动保存已开启</span></h3>
    <div class="body">
      <textarea id="editor"></textarea>
      <div style="margin:10px 0"><button id="polish">智能润色建议</button>
        <span id="polishHint" class="small muted"></span></div>
      <div id="polishBox"></div>
    </div>
    <div class="foot">
      <button id="cancel">关闭</button>
      <button class="primary" id="save">保存并重算向量</button>
    </div></div>`;
  document.body.appendChild(mask);
  const ta = mask.querySelector('#editor');
  const hint = mask.querySelector('#saveState');
  ta.value = s.content || '';
  let lastSaved = ta.value;
  let revision = s.revision, inFlight = null;
  let timer = null;

  async function autosave() {
    if(inFlight) await inFlight;
    if(ta.value===lastSaved)return;
    inFlight=saveDraft();
    try { await inFlight; } finally { inFlight=null; }
  }
  async function saveDraft() {
    if (ta.value === lastSaved) return;
    const snapshot = ta.value;
    try {
      const r = await api(`/api/sections/${sectionId}?embed=false`, {method: 'PUT',
        body: JSON.stringify({content: snapshot,revision})});
      lastSaved = snapshot;
      revision=r.revision; s.revision=revision;
      const local = state.detail.sections.find(x => x.sectionId === sectionId);
      if (local) { local.content = r.content; local.wordCount = r.wordCount; }
      hint.textContent = '已自动保存 ' + new Date().toLocaleTimeString();
    } catch (e) {
      hint.textContent = '自动保存失败：' + e.message;
    }
  }

  ta.oninput = () => {
    hint.textContent = '编辑中…';
    clearTimeout(timer);
    timer = setTimeout(autosave, 1500);
  };
  const heartbeat = setInterval(autosave, 10000);

  async function close(saveFull) {
    clearTimeout(timer);
    clearInterval(heartbeat);
    try {
      await autosave();
      if(lastSaved!==ta.value)throw new Error("正文未保存，请先复制草稿，再刷新合并");
      if (saveFull && ta.value !== '') {
        await api(`/api/sections/${sectionId}?embed=true`, {method: 'PUT',
          body: JSON.stringify({content: ta.value,revision})});
      }
      mask.remove();
      toast(saveFull ? '正文已保存，语义检索取决于模型状态' : '草稿已保存');
      state.detail = await api(`/api/topics/${state.current}`);
      if (state.tab === 'text') render();
      renderStats();
    } catch (e) {
      toast(e.message);
    }
  }

  mask.querySelector('#cancel').onclick = () => close(false);
  mask.querySelector('#save').onclick = () => close(true);

  const polishBox = mask.querySelector('#polishBox');
  const polishHint = mask.querySelector('#polishHint');
  mask.querySelector('#polish').onclick = async (ev) => {
    const btn = ev.target;
    btn.disabled = true;
    polishHint.textContent = '生成中…';
    try {
      const r = await api(`/api/sections/${sectionId}/ai-polish`, {method: 'POST'});
      polishHint.textContent = `${modelName(r.model)} · 耗时 ${r.costMs} 毫秒 · 仅给建议，不自动改写`;
      polishBox.innerHTML = (r.items || []).map((it, i) => `<div class="card"
        style="margin:8px 0;padding:10px">
        <div class="small muted">原文</div><div>${esc(it.original)}</div>
        <div class="small muted" style="margin-top:6px">建议改写</div><div>${esc(it.rewritten)}</div>
        <div class="small muted" style="margin-top:6px">理由：${esc(it.reason)}</div>
        <div style="margin-top:6px"><button class="mini" data-i="${i}">采纳到编辑器</button></div>
      </div>`).join('') || '<div class="empty">模型未给出建议</div>';
      polishBox.querySelectorAll('button[data-i]').forEach(b => {
        b.onclick = () => {
          const it = r.items[Number(b.dataset.i)];
          if (it && it.original) {
            ta.value = ta.value.replace(it.original, it.rewritten);
            hint.textContent = '已替换，等待自动保存';
            ta.dispatchEvent(new Event('input'));
          }
        };
      });
    } catch (e) {
      polishHint.textContent = '';
      toast(e.message);
    } finally {
      btn.disabled = false;
    }
  };
}

// ---------------- 参考文献 ----------------

function renderRefs() {
  const refs = state.refs || [];
  $('#panel').innerHTML = `
    <div class="card">
      <h3>参考文献 <span class="chip">${refs.length} 条</span>
        <span class="small muted" style="margin-left:8px">按 GB/T 7714-2015 顺序编码制</span></h3>
      <div style="display:flex;gap:9px;flex-wrap:wrap;margin-bottom:12px">
        <button class="primary" onclick="openRef(null)">新增文献</button>
        <button onclick="formatRefs()">一键格式化</button>
        <button onclick="renumberRefs()">按引用顺序重排编号</button>
        <button onclick="act('cite')">重新校验引用</button>
      </div>
      <table><thead><tr><th>#</th><th>类型</th><th>题录</th><th>格式</th><th></th></tr></thead>
      <tbody>${refs.map(r => `<tr>
        <td>${r.refNo}</td>
        <td><span class="chip">${esc(r.refType)}</span></td>
        <td><div style="font-weight:600">${esc(r.title)}</div>
          <div class="ref-raw">${esc(r.rawText)}</div></td>
        <td>${r.formatOk === 1 ? '<span class="chip ok">规范</span>' : '<span class="chip mid">待整理</span>'}</td>
        <td style="white-space:nowrap">
          <button class="mini" onclick="openRef(${r.refId})">编辑</button>
          <button class="mini danger" onclick="deleteRef(${r.refId})">删除</button></td>
      </tr>`).join('') || '<tr><td colspan="5" class="muted">还没有文献</td></tr>'}</tbody>
      </table>
      <div class="small muted" style="margin-top:10px">
        重排编号按正文首次引用位置排序，未引用文献排在最后，并同步更新引用表中的编号。
      </div>
    </div>`;
}

function openRef(refId) {
  const ref = refId ? (state.refs || []).find(r => r.refId === refId) : null;
  const mask = document.createElement('div');
  mask.className = 'modal';
  mask.innerHTML = `<div class="box">
    <h3>${ref ? '编辑文献' : '新增文献'}</h3>
    <div class="body">
      <div class="form-grid">
        <label>文献类型
          <select id="fType">
            ${['J','M','C','D','P','W'].map(t => `<option value="${t}" ${ref && ref.refType === t ? 'selected' : ''}>${({
              J:'J 期刊', M:'M 专著', C:'C 会议', D:'D 学位论文', P:'P 专利', W:'W 网络资源'
            })[t]}</option>`).join('')}
          </select></label>
        <label>出版年<input id="fYear" type="number" value="${ref && ref.pubYear ? ref.pubYear : ''}"/></label>
        <label class="full">作者（多作者用逗号分隔）<input id="fAuthors" value="${esc(ref ? ref.authors : '')}"/></label>
        <label class="full">题名<input id="fTitle" value="${esc(ref ? ref.title : '')}"/></label>
        <label class="full">来源（期刊 / 出版社 / 会议名）<input id="fSource" value="${esc(ref ? ref.source : '')}"/></label>
        <label>卷期<input id="fVolume" value="${esc(ref ? (ref.volume || '') : '')}"/></label>
        <label>页码<input id="fPages" value="${esc(ref ? (ref.pages || '') : '')}"/></label>
        <label>DOI<input id="fDoi" value="${esc(ref ? (ref.doi || '') : '')}"/></label>
        <label>URL<input id="fUrl" value="${esc(ref ? (ref.url || '') : '')}"/></label>
        <label class="full">自定义著录串（留空则按 GB/T 7714 自动生成）
          <textarea id="fRaw" rows="2">${esc(ref ? ref.rawText : '')}</textarea></label>
      </div>
    </div>
    <div class="foot"><button id="c">取消</button><button class="primary" id="s">保存</button></div>
  </div>`;
  document.body.appendChild(mask);
  mask.querySelector('#c').onclick = () => mask.remove();
  mask.querySelector('#s').onclick = async () => {
    const yearText = mask.querySelector('#fYear').value.trim();
    const body = {
      refType: mask.querySelector('#fType').value,
      authors: mask.querySelector('#fAuthors').value.trim(),
      title: mask.querySelector('#fTitle').value.trim(),
      source: mask.querySelector('#fSource').value.trim(),
      pubYear: yearText ? Number(yearText) : null,
      volume: mask.querySelector('#fVolume').value.trim() || null,
      pages: mask.querySelector('#fPages').value.trim() || null,
      doi: mask.querySelector('#fDoi').value.trim() || null,
      url: mask.querySelector('#fUrl').value.trim() || null,
      rawText: mask.querySelector('#fRaw').value.trim() || null
    };
    try {
      if (ref) {
        await api(`/api/references/${ref.refId}`, {method: 'PUT', body: JSON.stringify(body)});
      } else {
        await api(`/api/topics/${state.current}/references`, {method: 'POST',
          body: JSON.stringify(body)});
      }
      mask.remove();
      state.detail = await api(`/api/topics/${state.current}`);
      state.refs = state.detail.references;
      if (state.tab === 'refs') render();
      renderStats();
      toast('文献已保存');
    } catch (e) { toast(e.message); }
  };
}

async function deleteRef(refId) {
  if (!confirm('删除这条文献？正文中对应编号会变为无效引用，需要重新校验。')) return;
  try {
    await api(`/api/references/${refId}`, {method: 'DELETE'});
    state.detail = await api(`/api/topics/${state.current}`);
    state.refs = state.detail.references;
    if (state.tab === 'refs') render();
    renderStats();
    toast('已删除');
  } catch (e) { toast(e.message); }
}

async function formatRefs() {
  try {
    const r = await api(`/api/topics/${state.current}/references/format`, {method: 'POST'});
    state.detail = await api(`/api/topics/${state.current}`);
    state.refs = state.detail.references;
    render();
    toast(`已格式化 ${r.count} 条文献`);
  } catch (e) { toast(e.message); }
}

async function renumberRefs() {
  try {
    const r = await api(`/api/topics/${state.current}/references/renumber`, {method: 'POST'});
    state.detail = await api(`/api/topics/${state.current}`);
    state.refs = state.detail.references;
    render();
    toast(`已重排 ${r.count} 条文献编号，请重新校验引用`);
  } catch (e) { toast(e.message); }
}

// ---------------- 反馈 ----------------

function renderFeedback() {
  const list = state.feedbacks || [];
  const sections = (state.detail.sections || []).filter(s => s.sectionType !== 4);
  const teachers = state.users.filter(u => u.role === 2);
  $('#panel').innerHTML = `
    <div class="card">
      <h3>导师反馈 <span class="chip">${list.filter(f => f.status === 0).length} 条待处理</span></h3>
      <div class="form-grid">
        <label>关联章节
          <select id="fbSection"><option value="">全文 / 整体意见</option>
            ${sections.map(s => `<option value="${s.sectionId}">${esc(s.sectionNo)} ${esc(secBody(s))}</option>`).join('')}
          </select></label>
        <label>教师
          <select id="fbTeacher">${teachers.map(t => `<option value="${t.userId}">${esc(t.name)}</option>`).join('')}
          </select></label>
        <label>严重程度
          <select id="fbSev"><option value="1">1 一般</option><option value="2">2 重要</option>
            <option value="3">3 必须修改</option></select></label>
        <label class="full">意见与修改要求<textarea id="fbText" rows="3"></textarea></label>
      </div>
      <div style="margin-top:10px"><button class="primary" onclick="addFeedback()">提交意见</button></div>
    </div>
    <div class="card">
      <h3>意见列表</h3>
      ${list.map(f => `<div class="issue">
        <div class="sev s${f.severity}"></div>
        <div style="flex:1">
          <div><span class="chip ${f.status === 0 ? 'mid' : f.status === 1 ? 'ok' : ''}">${
            ['待处理','已采纳','已忽略'][f.status]}</span>
            ${f.sectionNo ? `<span class="chip" style="margin-left:6px">${esc(f.sectionNo)} ${esc(secBody(f))}</span>` : ''}
            <span class="small muted" style="margin-left:8px">${esc(f.teacher || '')} · ${esc(f.createdAt)}</span></div>
          <div style="margin-top:6px;line-height:1.7">${esc(f.content)}</div>
          <div style="margin-top:8px">
            ${f.status === 0 ? `<button class="mini" onclick="setFeedback(${f.feedbackId}, 1)">标记已处理</button>
              <button class="mini" onclick="setFeedback(${f.feedbackId}, 2)">忽略</button>` : ''}
            <button class="mini danger" onclick="delFeedback(${f.feedbackId})">删除</button>
          </div>
        </div>
      </div>`).join('') || '<div class="empty">暂无导师意见</div>'}
    </div>`;
}

async function addFeedback() {
  const content = $('#fbText').value.trim();
  if (!content) { toast('请填写意见内容'); return; }
  const sectionVal = $('#fbSection').value;
  try {
    await api(`/api/topics/${state.current}/feedback`, {method: 'POST', body: JSON.stringify({
      sectionId: sectionVal ? Number(sectionVal) : null,
      teacherId: Number($('#fbTeacher').value),
      severity: Number($('#fbSev').value),
      content
    })});
    state.feedbacks = await api(`/api/topics/${state.current}/feedback`);
    render();
    toast('意见已提交');
  } catch (e) { toast(e.message); }
}

async function setFeedback(id, status) {
  try {
    await api(`/api/feedback/${id}/status`, {method: 'POST', body: JSON.stringify({status})});
    state.feedbacks = await api(`/api/topics/${state.current}/feedback`);
    render();
    toast('状态已更新');
  } catch (e) { toast(e.message); }
}

async function delFeedback(id) {
  if (!confirm('删除这条导师意见？')) return;
  try {
    await api(`/api/feedback/${id}`, {method: 'DELETE'});
    state.feedbacks = await api(`/api/topics/${state.current}/feedback`);
    render();
  } catch (e) { toast(e.message); }
}

// ---------------- 协作 ----------------

function renderCollab() {
  const sections = (state.detail.sections || []).filter(s => s.sectionType !== 4);
  const comments = state.comments || [];
  const users = state.users;
  const cCount = (id) => comments.filter(c => c.sectionId === id).length;
  $('#panel').innerHTML = `
    <div class="card">
      <h3>章节分工</h3><p class="small muted">按学号指定组员后，对方可以在“分配给我的章节”里编辑和批注。撤销后对方不能继续读写。</p>
      <table><thead><tr><th>章节</th><th>负责人</th><th>字数</th><th>评论</th></tr></thead>
      <tbody>${sections.map(s => `<tr>
        <td><span class="no">${esc(s.sectionNo)}</span> ${esc(secBody(s))}</td>
        <td>${esc(s.ownerName||'未分配')}　<button class="mini" onclick="assignByNumber(${s.sectionId})">按学号分配</button>
        ${s.ownerId?'<button class="mini" onclick="setOwner('+s.sectionId+',null)">撤销</button>':''}</td>
        <td>${s.wordCount}</td>
        <td>${cCount(s.sectionId) || '—'}</td>
      </tr>`).join('') || '<tr><td colspan="4" class="muted">暂无章节</td></tr>'}</tbody></table>
    </div>
    <div class="card">
      <h3>评论批注 <span class="chip">${comments.filter(c => c.resolved === 0).length} 条未处理</span></h3>
      <div class="form-grid">
        <label>章节<select id="cSection">
          ${sections.map(s => `<option value="${s.sectionId}">${esc(s.sectionNo)} ${esc(secBody(s))}</option>`).join('')}
        </select></label>
        <label>评论人<select id="cUser">
          ${users.map(u => `<option value="${u.userId}">${esc(u.name)}</option>`).join('')}
        </select></label>
        <label class="full">评论内容<textarea id="cText" rows="2"></textarea></label>
      </div>
      <div style="margin:10px 0"><button class="primary" onclick="addComment()">发表评论</button></div>
      ${comments.map(c => `<div class="comment ${c.resolved ? 'resolved' : ''}">
        <div class="meta">${esc(c.sectionNo || '')} ${esc(secBody(c))} ·
          ${esc(c.user || '匿名')} · ${esc(c.createdAt)}
          ${c.resolved ? '<span class="chip ok" style="margin-left:6px">已处理</span>' : ''}</div>
        <div style="line-height:1.7">${esc(c.content)}</div>
        <div style="margin-top:6px">
          <button class="mini" onclick="resolveComment(${c.commentId}, ${c.resolved ? 0 : 1})">
            ${c.resolved ? '重新打开' : '标记已处理'}</button>
          <button class="mini danger" onclick="delComment(${c.commentId})">删除</button>
        </div>
      </div>`).join('') || '<div class="empty">还没有评论</div>'}
    </div>`;
}

async function setOwner(sectionId, ownerId) {
  try {
    await api(`/api/sections/${sectionId}/owner`, {method: 'PUT',
      body: JSON.stringify({ownerId})});
    const s = state.detail.sections.find(x => x.sectionId === sectionId);
    const u = state.users.find(x => x.userId === ownerId);
    if (s) { s.ownerId = ownerId; s.ownerName = u ? u.name : null; }
    renderCollab();toast('负责人已更新');
  } catch (e) { toast(e.message); }
}

async function addComment() {
  const text = $('#cText').value.trim();
  if (!text) { toast('请填写评论内容'); return; }
  try {
    await api(`/api/topics/${state.current}/comments`, {method: 'POST', body: JSON.stringify({
      sectionId: Number($('#cSection').value),
      userId: Number($('#cUser').value),
      content: text
    })});
    state.comments = await api(`/api/topics/${state.current}/comments`);
    render();
    toast('评论已发表');
  } catch (e) { toast(e.message); }
}

async function resolveComment(id, resolved) {
  try {
    await api(`/api/comments/${id}/resolve`, {method: 'POST', body: JSON.stringify({resolved})});
    state.comments = await api(`/api/topics/${state.current}/comments`);
    render();
  } catch (e) { toast(e.message); }
}

async function delComment(id) {
  if (!confirm('删除这条评论？')) return;
  try {
    await api(`/api/comments/${id}`, {method: 'DELETE'});
    state.comments = await api(`/api/topics/${state.current}/comments`);
    render();
  } catch (e) { toast(e.message); }
}

// ---------------- 版本 ----------------

function renderVersions() {
  const versions = (state.detail && state.detail.versions) || [];
  const diff = state.versionDiff;
  $('#panel').innerHTML = `
    <div class="card">
      <h3>版本快照</h3>
      <table><thead><tr><th>版本</th><th>字数</th><th>段落</th><th>文献</th><th>说明</th><th>时间</th><th></th></tr></thead>
      <tbody>${versions.map(v => `<tr>
        <td>第 ${v.versionNo} 版</td><td>${v.wordCount}</td><td>${v.sectionCount}</td>
        <td>${v.refCount}</td><td>${esc(v.changeSummary || '')}</td>
        <td class="muted">${esc(v.createdAt)}</td>
        <td style="white-space:nowrap">
          <button class="mini" onclick="showDiff(${v.versionNo}, ${v.versionNo - 1})">差异</button>
          <button class="mini danger" onclick="rollback(${v.versionNo})">回滚</button>
        </td></tr>`).join('') || '<tr><td colspan="7" class="muted">还没有版本快照，点击上方“保存版本”</td></tr>'}</tbody></table>
      <div class="small muted" style="margin-top:10px">
        回滚只恢复正文与章节结构，不恢复参考文献表；回滚后会再生成一个新版本，便于追溯。
      </div>
    </div>
    <div id="diffBox">${renderDiff(diff, versions)}</div>`;
}

function renderDiff(d, versions) {
  if (!d) return '';
  const names = {added: '新增章节', removed: '删除章节', modified: '内容修改'};
  const fromOptions = versions.filter(v => v.versionNo <= d.toVersion)
    .map(v => `<option value="${v.versionNo}" ${v.versionNo === d.fromVersion ? 'selected' : ''}>第 ${v.versionNo} 版</option>`)
    .join('');
  return `<div class="card">
    <h3>差异对比：第 ${d.fromVersion} 版 → 第 ${d.toVersion} 版
      <span class="chip ok" style="margin-left:8px">新增 ${d.addedSections}</span>
      <span class="chip high">删除 ${d.removedSections}</span>
      <span class="chip mid">修改 ${d.changedSections}</span>
      <span class="small muted" style="margin-left:auto">对比基准
        <select onchange="showDiff(${d.toVersion}, Number(this.value))">${fromOptions}</select></span>
    </h3>
    ${d.sections.map(s => `<div style="border-top:1px solid var(--line);padding:12px 0">
      <div><b>${esc(s.sectionNo)} ${esc(secBody(s))}</b>
        <span class="chip ${s.changeType === 'added' ? 'ok' : s.changeType === 'removed' ? 'high' : 'mid'}"
          style="margin-left:8px">${names[s.changeType] || s.changeType}</span>
        <span class="small muted" style="margin-left:8px">${s.oldWords} → ${s.newWords} 字</span></div>
      <div style="margin-top:8px">${(s.lines || []).map(l =>
        `<div class="diff ${l.op}">${esc(l.text)}</div>`).join('')}</div>
    </div>`).join('') || '<div class="empty">两个版本内容一致</div>'}
  </div>`;
}

async function showDiff(to, from) {
  try {
    state.versionDiff = await api(`/api/topics/${state.current}/versions/${to}/diff` +
      (from > 0 ? `?from=${from}` : ''));
    if (state.tab !== 'versions') state.tab = 'versions';
    render();
  } catch (e) { toast(e.message); }
}

async function rollback(no) {
  if (!confirm(`回滚到第 ${no} 版？当前正文会被覆盖，并生成一个新版本记录。`)) return;
  try {
    const r = await api(`/api/topics/${state.current}/versions/${no}/rollback`, {method: 'POST'});
    state.detail = await api(`/api/topics/${state.current}`);
    state.versionDiff = null;
    renderStats();
    render();
    toast(`已恢复 ${r.restored} 个章节，生成第 ${r.createdVersion} 版`);
  } catch (e) { toast(e.message); }
}

// ---------------- 画像 ----------------

function renderProfile() {
  const p = state.profile;
  if (!p) {
    $('#panel').innerHTML = '<div class="card"><div class="empty">正在统计写作画像…</div></div>';
    return;
  }
  const maxLog = Math.max(1, ...p.logs.map(l => l.wordsAdded));
  const pct = Math.min(100, Math.round(p.words / p.targetWords * 100));
  $('#panel').innerHTML = `
    <div class="grid3" style="margin-bottom:14px">
      <div class="kpi"><div class="k">字数进度</div>
        <div class="v">${p.words}<small> / ${p.targetWords}</small></div>
        <div class="bar"><i style="width:${pct}%"></i></div></div>
      <div class="kpi"><div class="k">章节完成</div>
        <div class="v">${p.sectionsWritten}<small> / ${p.sectionsTotal}</small></div></div>
      <div class="kpi"><div class="k">版本快照</div><div class="v">${p.versions}</div></div>
      <div class="kpi"><div class="k">导师反馈响应率</div>
        <div class="v">${p.feedbackRate}<small>%</small></div>
        <div class="small muted">${p.feedbackDone} / ${p.feedbackTotal} 已处理</div></div>
      <div class="kpi"><div class="k">评论处理</div>
        <div class="v">${p.commentsResolved}<small> / ${p.comments}</small></div></div>
      <div class="kpi"><div class="k">智能建议采纳</div>
        <div class="v">${p.aiAdopted}<small> / ${p.aiTotal}</small></div></div>
    </div>
    <div class="grid2">
      <div class="card">
        <h3>按天写作量</h3>
        <div class="bars">${p.logs.map(l => `<div class="b"
          title="${l.wordsAdded} 字 / ${l.minutes} 分钟">
          <i style="height:${Math.max(6, l.wordsAdded / maxLog * 100)}%"></i>
          <span>${esc(l.logDate)}</span></div>`).join('') || '<div class="empty">暂无写作日志</div>'}</div>
        <div class="small muted" style="margin-top:8px">里程碑完成 ${p.milestonesDone} / ${p.milestonesTotal}</div>
      </div>
      <div class="card">
        <h3>版本字数变化</h3>
        ${p.changes.map(c => `<div style="display:flex;justify-content:space-between;
          padding:7px 0;border-bottom:1px dashed var(--line)">
          <span class="small muted">${esc(c.label)}</span>
          <span style="font-weight:600;color:${c.words >= 0 ? 'var(--ok)' : 'var(--high)'}">
            ${c.words >= 0 ? '+' : ''}${c.words} 字</span></div>`).join('') ||
          '<div class="empty">保存两个以上版本后可见</div>'}
      </div>
    </div>
    <div class="grid2">
      <div class="card">
        <h3>小组分工负载</h3>
        ${p.members.map(m => `<div style="display:flex;justify-content:space-between;
          padding:7px 0;border-bottom:1px dashed var(--line)">
          <span>${esc(m.name)}</span>
          <span class="small muted">${m.sections} 个章节 · ${m.words} 字</span></div>`).join('') ||
          '<div class="empty">还没有分配章节负责人</div>'}
      </div>
      <div class="card">
        <h3>待处理导师反馈</h3>
        ${p.pendingFeedback.map(f => `<div style="padding:8px 0;border-bottom:1px dashed var(--line)">
          <div class="small muted">${esc(f.sectionNo || '全文')} · ${esc(f.teacher || '')}</div>
          <div>${esc(f.content)}</div></div>`).join('') || '<div class="empty">没有待处理反馈</div>'}
      </div>
    </div>`;
}

// ---------------- 检查结果 ----------------

/** 查重报告概览：总体指标、章节最高语义相似度、相似来源排行。 */
function renderDupSummary(r, hits) {
  if (!hits || !hits.length) return '';
  const pct = (v) => ((v || 0) * 100).toFixed(1) + '%';
  const chapters = {};
  hits.forEach(h => {
    const no = String(h.sectionNo || '').trim();
    const key = no.split('.')[0] || no || '其他';
    const cur = chapters[key] || {no: key, sim: 0, count: 0};
    cur.sim = Math.max(cur.sim, h.similarity || 0);
    cur.count++;
    chapters[key] = cur;
  });
  const chapterRows = Object.values(chapters).sort((a, b) => a.no.localeCompare(b.no, 'zh'));
  const sources = {};
  hits.forEach(h => {
    const name = h.matchedTopic || '未知来源';
    const cur = sources[name] || {name, sim: 0, count: 0};
    cur.sim = Math.max(cur.sim, h.similarity || 0);
    cur.count++;
    sources[name] = cur;
  });
  const sourceRows = Object.values(sources).sort((a, b) => b.sim - a.sim);
  const peak = Math.max(0.0001, ...chapterRows.map(c => c.sim));
  return `
    <div class="card dup-report">
      <div class="dup-kpis">
        <div><span>文字重复率</span><b>${pct(r.dupRate)}</b></div>
        <div><span>重合字数</span><b>${r.dupWords || 0}</b></div>
        <div><span>命中段落对</span><b>${r.hitCount || 0}</b></div>
        <div><span>检测段落</span><b>${r.sectionCount || 0}</b></div>
        <div><span>检测耗时</span><b>${((r.costMs || 0) / 1000).toFixed(1)}<small> 秒</small></b></div>
      </div>
      <div class="dup-cols">
        <div>
          <h3>章节最高语义相似度</h3>
          ${chapterRows.map(c => `
            <div class="dup-bar">
              <span class="dup-label">${esc(c.no)} 章</span>
              <span class="dup-track"><i style="width:${Math.max(4, (c.sim / peak) * 100).toFixed(1)}%"></i></span>
              <span class="dup-pct">${pct(c.sim)}</span>
            </div>`).join('')}
        </div>
        <div>
          <h3>相似来源排行</h3>
          ${sourceRows.map(s => `
            <div class="dup-src">
              <span class="dup-src-name">${esc(s.name)}</span>
              <span class="small muted">${s.count} 段 · 最高 ${pct(s.sim)}</span>
            </div>`).join('')}
        </div>
      </div>
      <div class="small muted" style="margin-top:10px">
        检测范围为库内报告互查，不等同于互联网或学位论文库查重。</div>
    </div>`;
}

function renderRanges(h) {
  const e=h.evidence;
  const rank=x=>x ? '第 '+Number(x)+' 名':'未入榜';
  const ranges=(e.spans || []).map(x=>
    '<li>第 '+Number(x.first)+'–'+Number(x.last)+' 位 · '+(x.last-x.first+1)+' 字　<mark>'+esc(x.excerpt)+'</mark></li>');
  return '<div class="card"><b>'+esc(h.heading)+' → '+esc(h.matchedHeading)+'</b><p>'+
    esc(e.reason)+' · '+esc(e.citation)+'</p><p>BM25 '+esc(e.bm25)+' · 关键词 '+rank(e.keywordRank)+
    ' · 向量 '+rank(e.vectorRank)+' · 本对重合 '+Number(e.words)+' 字</p><p>匹配词　'+esc(e.terms || '无')+'</p>'+
    (ranges.length?'<b>本段重合位置</b>（汉字按字，英文和数字按词，忽略标点）<ol>'+ranges.join('')+'</ol>':
      '<p>'+esc(h.snippet || '无连续文字重合')+'</p>')+'</div>';
}

function renderDup() {
  const r = state.detail ? state.detail.latestCheck : state.dup;
  if (!r) {
    $('#panel').innerHTML = `<div class="card"><div class="empty">
      尚未查重。点击上方“查重自查”，系统将逐段比对其他报告并给出重复摘录。</div></div>`;
    return;
  }
  state.dup = r;
  const hits = r.hits || [];
  const legacyNotice = r.sentenceAware === false
    ? '<div class="notice">该结果是旧版本生成的，只有逐字比对，没有句式与实体分析。点“查重自查”可生成完整标注。</div>'
    : '';
  $('#panel').innerHTML = `
    <div class="notice">${esc(r.modeNote || "旧版统计，请重新查重")}。连续 10 个计数单元匹配后合并位置，引用只作复核提示。</div>
    ${hits.filter(h=>h.evidence).map(renderRanges).join('')}
    ${legacyNotice}
    ${renderDupSummary(r, hits)}
    ${(() => {
      const items = [];
      hits.forEach(h => {
        const left = renderColumn(h.sectionText, h.matchedSectionText, h.sentencePairs, 'mine', h.snippet, h.clauseGroups);
        const right = renderColumn(h.matchedSectionText, h.sectionText, h.sentencePairs, 'other', h.snippet, h.clauseGroups);
        const rightChunks = splitChunks(h.matchedSectionText);
        const pairOf = {};
        (h.sentencePairs || []).forEach(p => { pairOf[p.mineIndex] = p; });
        groupRedMarks(left.marks, rightChunks).forEach(g => {
          items.push({kind: 'red', h, text: g.text, other: g.other, count: g.count, sim: h.similarity});
        });
        left.marks.filter(m => m.kind === 'sem' || m.kind === 'template').forEach(m => {
          const p = m.pair || {};
          const other = p.otherIndex >= 0 ? (rightChunks[p.otherIndex] || '') : '';
          items.push({kind: m.kind, h, text: m.text, other, count: 0, sim: m.sim || 0, pair: p});
        });
      });
      // 红（必改）→ 黄（选择性改）→ 灰（句式相近但实体不同）
      const rank = {red: 0, sem: 1, template: 2};
      items.sort((a, b) => (a.kind === b.kind ? b.sim - a.sim : rank[a.kind] - rank[b.kind]));
      if (!items.length) {
        return '<div class="card"><div class="empty">未发现逐字相同或语义相近的片段</div></div>';
      }
      const brief = (t, n) => {
        const s = String(t || '');
        return esc(s.slice(0, n)) + (s.length > n ? '…' : '');
      };
      return items.map(it => {
        const red = it.kind === 'red';
        const sem = it.kind === 'sem';
        const p = it.pair || {};
        const shared = p.sharedEntities || [];
        const mineOnly = p.mineOnlyEntities || [];
        const otherOnly = p.otherOnlyEntities || [];
        const chipText = red ? '必改' : (sem ? '选择性改' : '句式相近');
        const chipCls = red ? 'high' : (sem ? 'mid' : '');
        const dotCls = red ? 'lg-red' : (sem ? 'lg-yellow' : 'lg-gray');
        const title = red ? '逐字相同 · 必改'
          : (sem ? '语义相近 · 选择性修改' : '句式模板相近 · 核心技术实体不同');
        const metric = red
          ? '· 连续 ' + it.count + ' 块 · 逐字相同'
          : (sem ? '· 综合 ' + it.sim.toFixed(2) : '· 综合 ' + it.sim.toFixed(2) + ' · 实体不同');
        const myTerms = [...shared, ...mineOnly].join('、');
        return `
        <div class="hit-row">
          <div class="hit-line">
            <div class="hit-main">
              <span class="chip ${chipCls}">${chipText}</span>
              <b>${esc(it.h.sectionNo)} ${esc(secBody(it.h))}</b>
              <div class="hit-quote">${brief(it.text, 80)}</div>
              <div class="small muted">他人《${esc(it.h.matchedTopic)}》· ${esc(it.h.matchedSectionNo)}
                ${metric}</div>
            </div>
            <button class="mini" onclick="toggleDupDetail(this)">详情</button>
          </div>
          <div class="hit-detail" hidden>
            <div class="pair-part">
              <div class="pair-title"><i class="${dotCls}"></i>${title}</div>
              <div class="duo">
                <div class="duo-col">
                  <div class="duo-head">本篇 · ${esc(it.h.sectionNo)} ${esc(secBody(it.h))}</div>
                  <div class="duo-body">${markEntities(it.text, shared, mineOnly)}</div>
                </div>
                <div class="duo-col">
                  <div class="duo-head">他人 · ${esc(it.h.matchedTopic)} · ${esc(it.h.matchedSectionNo)}
                    ${esc(secBody({sectionNo: it.h.matchedSectionNo, heading: it.h.matchedHeading}))}</div>
                  <div class="duo-body">${markEntities(it.other || '（未定位到对应片段）', shared, otherOnly)}</div>
                </div>
              </div>
              ${red ? '' : `<div class="score-line">
                句式 <b>${(p.skeletonSim || 0).toFixed(2)}</b> ·
                技术实体 <b>${(p.entitySim || 0).toFixed(2)}</b> ·
                字符 <b>${(p.charSim || 0).toFixed(2)}</b> ·
                综合 <b>${(p.total || 0).toFixed(2)}</b></div>`}
              ${sem ? '' : (it.kind === 'template' ? `<div class="advice">
                检测到两句共用句式模板，但关键模块不同（${esc(mineOnly.join('、') || '—')} ↔ ${esc(otherOnly.join('、') || '—')}）。
                建议改写表达，技术内容不构成重复；保留你的技术对象（${esc(myTerms || '原文技术对象')}），
                不要改成对方的（${esc(otherOnly.join('、') || '对方技术对象')}）。</div>` : '')}
            </div>
          </div>
        </div>`;
      }).join('');
    })()}`;
}

/** 展开/收起单条查重详情。 */
function toggleDupDetail(btn) {
  const row = btn.closest('.hit-row');
  const detail = row ? row.querySelector('.hit-detail') : null;
  if (!detail) return;
  const open = detail.hasAttribute('hidden');
  if (open) {
    detail.removeAttribute('hidden');
    btn.textContent = '收起';
  } else {
    detail.setAttribute('hidden', '');
    btn.textContent = '详情';
  }
}

/**
 * 把相邻的红色块合并成一段。
 * 连续几块都逐字相同，本质是“一大段照搬”，列为一条更符合阅读习惯；
 * 中间隔着未命中的块说明是分散抄用，保持各自独立。
 */
function groupRedMarks(marks, rightChunks) {
  const reds = marks.filter(m => m.kind === 'red').sort((a, b) => a.index - b.index);
  const groups = [];
  let cur = null;
  reds.forEach(m => {
    if (cur && m.index === cur.end + 1) {
      cur.end = m.index;
      cur.text += m.text;
      cur.parts.push(m);
    } else {
      cur = {start: m.index, end: m.index, text: m.text, parts: [m]};
      groups.push(cur);
    }
  });
  return groups.map(g => {
    const keyOf = (t) => stripCite(t).replace(/^[，。；：、,.;:]+/, '');
    const first = keyOf(g.parts[0].text);
    const last = keyOf(g.parts[g.parts.length - 1].text);
    const rs = rightChunks.findIndex(c => stripCite(c).includes(first));
    const re = rightChunks.findIndex(c => stripCite(c).includes(last));
    let other = '';
    if (rs >= 0 && re >= rs) {
      other = rightChunks.slice(rs, re + 1).join('');
    } else if (rs >= 0) {
      other = rightChunks[rs];
    }
    return {text: g.text, other, count: g.parts.length};
  });
}

/** 实体高亮：共有实体绿色，差异实体橙色，用来直观看“模板相同、实体不同”。 */
function markEntities(text, shared, diff) {
  let html = esc(text || '');
  const diffList = diff || [];
  const all = [...(shared || []), ...diffList].sort((a, b) => b.length - a.length);
  all.forEach(t => {
    const e = esc(t);
    const cls = diffList.includes(t) ? 'ent-diff' : 'ent-shared';
    html = html.split(e).join('<em class="' + cls + '">' + e + '</em>');
  });
  return html;
}

/** 在正文中把重复片段标黄；片段可能带前后标点差异，逐级退化匹配。 */
function markText(text, snippet) {
  const t = esc(text || '');
  const s = esc(snippet || '').trim();
  if (!s) return t;
  const tries = [s, s.replace(/^[^\u4e00-\u9fa5A-Za-z0-9]+/, ''), s.slice(0, 12)];
  for (const c of tries) {
    if (!c) continue;
    const i = t.indexOf(c);
    if (i >= 0) {
      return t.slice(0, i) + '<mark>' + c + '</mark>' + t.slice(i + c.length);
    }
  }
  return t;
}

/**
 * 逐块渲染一栏：红=整块逐字相同，黄=整块语义相近（改写过）。
 *
 * 按逗号/分号/句号切块，与后端块级向量匹配一一对应：
 * 一模一样的块直接标红，改写的块交给语义检索，相似度高才标黄。
 * 换同义词是最常见的降重手段，这类块只标黄，不标红。
 */
function renderColumn(text, otherText, pairs, side, snippet, groups) {
  const chunks = splitChunks(text);
  const otherNorm = stripCite(otherText || '');
  // 保留完整匹配对象：判定需要分项分（句式/实体/字符），不能只看单一语义分
  const pairOf = {};
  (pairs || []).forEach(p => {
    const idx = side === 'mine' ? p.mineIndex : p.otherIndex;
    const prev = pairOf[idx];
    if (!prev || (p.total || 0) > (prev.total || 0)) {
      pairOf[idx] = p;
    }
  });
  // 先判定哪些块逐字相同，再按句统计“句内逐字比例”决定语义门槛：
  // 一句里大半都逐字相同，尾部改写只要中等相似度就该提示；
  // 整句都没有逐字重合时，必须语义很像才标黄，避免同领域短句被误标。
  const isRed = chunks.map(s => {
    const key = stripCite(s).replace(/^[，。；：、,.;:]+/, '');
    return key.length >= 4 && otherNorm.includes(key);
  });
  const sentenceGroups = [];
  let gs = 0;
  chunks.forEach((s, i) => {
    if (/[。；！？!?]$/.test(s) || i === chunks.length - 1) {
      sentenceGroups.push([gs, i]);
      gs = i + 1;
    }
  });
  const groupRedRatio = sentenceGroups.map(([a, b]) => {
    let r = 0;
    let t = 0;
    for (let k = a; k <= b; k++) {
      const key = stripCite(chunks[k]).replace(/^[，。；：、,.;:]+/, '');
      t += key.length;
      if (isRed[k]) r += key.length;
    }
    return t ? r / t : 0;
  });
  const groupOf = new Array(chunks.length).fill(0);
  sentenceGroups.forEach(([a, b], gi) => {
    for (let k = a; k <= b; k++) groupOf[k] = gi;
  });
  // 句级二次确认：整句语义高、且句内每一块都不低时，允许短块完全换词也标黄。
  // 只对多块整句生效，单块句仍走原来的 0.75 门槛，避免同领域无关短句被放进来。
  const groupOk = new Array(chunks.length).fill(false);
  (groups || []).forEach(g => {
    if ((g.end - g.start) < 1 || (g.similarity || 0) < 0.83) return;
    let ok = true;
    for (let k = g.start; k <= g.end && k < chunks.length; k++) {
      const key = stripCite(chunks[k]).replace(/^[，。；：、,.;:]+/, '');
      if (key.length < 4 || isRed[k]) continue;
      const q = pairOf[k];
      if (!q || (q.similarity || 0) < 0.65) { ok = false; break; }
    }
    if (ok) {
      for (let k = g.start; k <= g.end && k < chunks.length; k++) groupOk[k] = true;
    }
  });
  let red = 0;
  let yellow = 0;
  let total = 0;
  const marks = [];
  const html = chunks.map((s, i) => {
    const key = stripCite(s).replace(/^[，。；：、,.;:]+/, '');
    total += key.length;
    if (isRed[i]) {
      red += key.length;
      marks.push({index: i, kind: 'red', text: s});
      return '<mark title="逐字相同 · 必改">' + esc(s) + '</mark>';
    }
    const p = pairOf[i];
    if (!p) {
      return esc(s);
    }
    // 有技术实体时用加权分；没有实体的叙述句仍按“语义分 + 句内逐字比例”判定。
    // 句级二次确认作为补充：整句高度相似且各块都不低时，单块换词也标黄。
    const limit = groupRedRatio[groupOf[i]] >= 0.5 ? SEMANTIC_MIN : 0.75;
    const semOk = p.hasEntity
      ? (p.verdict === 'paraphrase' && p.total >= 0.6)
      : (p.similarity >= limit || (groupOk[i] && (p.similarity || 0) >= 0.65));
    if (key.length >= 4 && semOk) {
      yellow += key.length;
      marks.push({index: i, kind: 'sem', text: s, sim: p.total, pair: p});
      return '<mark class="sem" title="语义相近 ' + p.total.toFixed(2) + ' · 选择性修改">' + esc(s) + '</mark>';
    }
    // 句式撞车但实体不同：单独提示，不当作内容重复
    if (key.length >= 4 && p.verdict === 'template' && p.total >= 0.45) {
      marks.push({index: i, kind: 'template', text: s, sim: p.total, pair: p});
    }
    return esc(s);
  }).join('');
  const body = (red + yellow === 0) ? markText(text, snippet) : html;
  return {
    html: body,
    ratio: total ? red / total : 0,
    semRatio: total ? yellow / total : 0,
    red, yellow, marks
  };
}

/**
 * 块级语义匹配阈值。
 *
 * bge-m3 对 20–30 字的短块给分普遍偏低：同义改写约 0.62–0.75，
 * 弱相关 0.55–0.62，无关多在 0.4 以下。取 0.62 为经验值，
 * 宁可多提示几块，也不把“换了同义词的照搬”放过去。
 */
const SEMANTIC_MIN = 0.62;

/**
 * 按逗号/分号/句号切块，规则与后端 DupCheckService.sentences 保持一致。
 * 块与后端向量匹配的索引一一对应，切法不一致会导致黄标错位。
 */
function splitChunks(raw) {
  const out = [];
  String(raw || '').split(/(?<=[。；！？!?，,、])/).forEach(p => {
    const s = p.trim();
    if (s && out.length < 30) out.push(s);
  });
  return out;
}

/** 去掉引用编号与空白，便于跨编号比较同一句话。 */
function stripCite(s) {
  return String(s || '')
    .replace(/\[\s*\d+\s*(?:[,，\-–~]\s*\d+\s*)*\]/g, '')
    .replace(/\s+/g, '');
}

function renderCite() {
  const r = state.cite;
  if (!r) {
    $('#panel').innerHTML = `<div class="card"><div class="empty">
      尚未校验。点击上方“引用校验”，系统会重解析正文引用标记并逐条核验。</div></div>`;
    return;
  }
  const rows = r.citations || [];
  $('#panel').innerHTML = `
    <div class="card">
      <div style="display:flex;gap:22px;flex-wrap:wrap">
        <div><div class="small muted">引用标记</div><div style="font-size:22px">${r.markerCount}</div></div>
        <div><div class="small muted">通过</div><div style="font-size:22px;color:var(--ok)">${r.validCount}</div></div>
        <div><div class="small muted">可疑</div><div style="font-size:22px;color:var(--mid)">${r.suspectCount}</div></div>
        <div><div class="small muted">无效</div><div style="font-size:22px;color:var(--high)">${r.invalidCount}</div></div>
        <div><div class="small muted">未被引用文献</div><div style="font-size:22px">${r.uncitedCount}</div></div>
        <div class="small muted" style="margin-left:auto">语义阈值 ${r.threshold}</div>
      </div>
    </div>
    <div class="card">
      <h3>引用明细</h3>
      <table><thead><tr><th>段落</th><th>标记</th><th>文献</th><th>相似度</th><th>状态</th><th>问题</th></tr></thead>
      <tbody>${rows.map(c => `
        <tr><td>${esc(c.sectionNo)}</td><td>${esc(c.marker)}</td>
        <td>${esc(c.refTitle || '—')}</td>
        <td>${c.similarity == null ? '—' : c.similarity.toFixed(3)}</td>
        <td>${['待校验','通过','可疑','无效'][c.verifyStatus]}</td>
        <td class="small muted">${esc(c.issue || '')}</td></tr>`).join('')}
      </tbody></table>
    </div>
    ${(r.uncitedRefs || []).length ? `<div class="card"><h3>未被引用的文献</h3>
      ${r.uncitedRefs.map(x => `<div class="issue"><div class="sev s2"></div>
        <div><span class="rule">未被引用</span> · [${x.refNo}] ${esc(x.title)}
        <div class="small muted">${esc(x.rawText)}</div></div></div>`).join('')}</div>` : ''}`;
}

function issueList(data, title) {
  if (!data) return `<div class="card"><div class="empty">尚未检查</div></div>`;
  const list = data.issues || data;
  return `<div class="card"><h3>${title}（${list.length}）</h3>
    ${list.map(i => `<div class="issue">
      <div class="sev s${i.severity}"></div>
      <div><span class="rule">${esc(i.ruleCode)}</span>
        ${i.sectionNo ? `<span class="chip" style="margin-left:8px">${esc(i.sectionNo)}</span>` : ''}
        <div style="margin-top:4px">${esc(i.message)}</div></div>
    </div>`).join('') || '<div class="empty">没有问题</div>'}
  </div>`;
}

function renderFormat() {
  const t = state.template || {
    lineSpacing: 1.5, bodyFontSize: 12, pageNumber: true, marginTop: 2.54, marginLeft: 3.17
  };
  const card = `
    <div class="card">
      <h3>格式模板参数 <span class="small muted" style="font-weight:400">检查与导出共用同一份标准</span></h3>
      <div class="form-grid">
        <label>正文行距（倍）
          <input id="tplLine" type="number" step="0.05" min="1" max="3" value="${t.lineSpacing}"/></label>
        <label>正文字号（磅）
          <input id="tplSize" type="number" min="9" max="16" value="${t.bodyFontSize}"/></label>
        <label>上页边距（厘米）
          <input id="tplTop" type="number" step="0.1" min="1" max="5" value="${t.marginTop}"/></label>
        <label>左页边距（厘米）
          <input id="tplLeft" type="number" step="0.1" min="1" max="5" value="${t.marginLeft}"/></label>
        <label class="tpl-check wide">
          <input id="tplPage" type="checkbox" ${t.pageNumber ? 'checked' : ''}/> 页脚标注页码</label>
      </div>
      <div style="margin-top:14px;display:flex;gap:9px;flex-wrap:wrap">
        <button class="primary" onclick="saveTemplate()">保存模板并重新检查</button>
        <button onclick="resetTemplate()">恢复学校模板</button>
      </div>
      <div class="small muted" style="margin-top:10px">
        学校模板要求 1.5 倍行距、每页标注页码。此处的行距、字号、页边距、页码会同时作用于
        Word 与 PDF 导出，格式检查也按这里判定。
      </div>
    </div>`;
  $('#panel').innerHTML = card + issueList(state.format, '格式规范问题');
}

async function saveTemplate() {
  if (!state.current) return;
  const body = {
    lineSpacing: Number($('#tplLine').value),
    bodyFontSize: Number($('#tplSize').value),
    pageNumber: $('#tplPage').checked,
    marginTop: Number($('#tplTop').value),
    marginLeft: Number($('#tplLeft').value)
  };
  try {
    state.template = await api(`/api/topics/${state.current}/template`,
      {method: 'PUT', body: JSON.stringify(body)});
    state.format = await api(`/api/topics/${state.current}/format-check`, {method: 'POST'});
    state.tab = 'format';
    render();
    toast(`模板已保存，重新检查发现 ${state.format.count} 项`);
  } catch (e) { toast(e.message); }
}

async function resetTemplate() {
  if (!state.current) return;
  try {
    state.template = await api(`/api/topics/${state.current}/template`,
      {method: 'PUT', body: JSON.stringify({
        lineSpacing: 1.5, bodyFontSize: 12, pageNumber: true, marginTop: 2.54, marginLeft: 3.17
      })});
    state.format = await api(`/api/topics/${state.current}/format-check`, {method: 'POST'});
    state.tab = 'format';
    render();
    toast('已恢复学校模板并重新检查');
  } catch (e) { toast(e.message); }
}

// ---------------- 选题管理 ----------------

function openTopicForm(mode) {
  if (mode === 'edit' && !state.detail) {
    toast('请先选择或新建一个选题');
    return;
  }
  state.formMode = mode;
  const d = state.detail || {};
  const editing = mode === 'edit';
  $('#modalTitle').textContent = editing ? '编辑选题' : '新建选题';
  const students = (state.users || []).filter(u => u.role === 1);
  $('#modalBody').innerHTML = `
    <label class="wide">题目 <span class="req">*</span>
      <input id="fTitle" maxlength="200" placeholder="例如：面向大学生的论文写作协作管理系统"
        value="${esc(editing ? d.title : '')}"/></label>
    <label>学生
      <select id="fStudent">${students.map(u => `
        <option value="${u.userId}" ${editing && d.studentNo === u.studentNo ? 'selected' : ''}>
          ${esc(u.name)}（${esc(u.studentNo)}）</option>`).join('')}</select></label>
    <label>课程
      <input id="fCourse" value="${esc(editing ? d.courseName : '综合课程设计II')}"/></label>
    <label>指导教师
      <input id="fAdvisor" value="${esc(editing ? (d.advisor || '') : '')}"
        placeholder="指导教师姓名"/></label>
    <label>研究方向 <span class="req">*</span>
      <input id="fField" value="${esc(editing ? (d.field || '') : '')}"
        placeholder="例如：软件工程"/></label>
    <label>目标字数
      <input id="fWords" type="number" min="1000" max="50000"
        value="${editing ? d.targetWords : 6000}"/></label>
    <label>进度状态
      <select id="fStatus">${['选题', '大纲', '写作', '查重', '定稿'].map((n, i) =>
        `<option value="${i}" ${editing && d.status === i ? 'selected' : ''}>${n}</option>`).join('')}
      </select></label>`;
  $('#modal').classList.add('show');
  clearFormError();
  document.querySelectorAll('#modalBody input, #modalBody select').forEach(el => {
    const clear = () => {
      el.classList.remove('invalid');
      if (!document.querySelector('#modalBody .invalid')) {
        $('#formError').hidden = true;
      }
    };
    el.addEventListener('input', clear);
    el.addEventListener('change', clear);
  });
}

/** 弹窗内联校验提示：出错的字段标红并聚焦，提示条常驻到改正为止。 */
function showFormError(msg, selectors) {
  document.querySelectorAll('#modalBody .invalid')
    .forEach(el => el.classList.remove('invalid'));
  const list = selectors || [];
  list.forEach(sel => {
    const el = $(sel);
    if (el) el.classList.add('invalid');
  });
  const box = $('#formError');
  box.textContent = msg;
  box.hidden = false;
  if (list.length) {
    const first = $(list[0]);
    if (first) first.focus();
  }
  box.scrollIntoView({block: 'nearest'});
}

function clearFormError() {
  const box = $('#formError');
  if (!box) return;
  box.hidden = true;
  box.textContent = '';
  document.querySelectorAll('#modalBody .invalid')
    .forEach(el => el.classList.remove('invalid'));
}

function closeModal() {
  $('#modal').classList.remove('show');
}

async function submitTopicForm() {
  const body = {
    title: $('#fTitle').value.trim(),
    studentId: Number($('#fStudent').value),
    courseName: $('#fCourse').value.trim(),
    advisor: $('#fAdvisor').value.trim(),
    field: $('#fField').value.trim(),
    targetWords: Number($('#fWords').value),
    status: Number($('#fStatus').value)
  };
  if (!body.title) {
    showFormError('题目不能为空，请填写论文/报告题目', ['#fTitle']);
    return;
  }
  if (body.title.length > 200) {
    showFormError('题目不能超过 200 字，当前 ' + body.title.length + ' 字', ['#fTitle']);
    return;
  }
  if (!body.studentId) {
    showFormError('请选择学生，学生列表为空时无法建立选题', ['#fStudent']);
    return;
  }
  if (!body.field) {
    showFormError('研究方向不能为空，请填写例如“软件工程”', ['#fField']);
    return;
  }
  if (!body.targetWords || body.targetWords < 1000 || body.targetWords > 50000) {
    showFormError('目标字数需在 1000–50000 之间', ['#fWords']);
    return;
  }
  try {
    if (state.formMode === 'edit') {
      await api(`/api/topics/${state.current}`, {method: 'PUT', body: JSON.stringify(body)});
      closeModal();
      await refresh();
      toast('选题信息已更新');
    } else {
      const res = await api('/api/topics', {method: 'POST', body: JSON.stringify(body)});
      closeModal();
      await loadTopics();
      await loadTopic(res.topicId);
      toast('选题已创建，已生成开题/初稿/定稿里程碑');
    }
  } catch (e) { showFormError(e.message); }
}

async function deleteCurrentTopic() {
  if (!state.current || !state.detail) {
    toast('请先选择要删除的选题');
    return;
  }
  if (!confirm(`确定删除“${state.detail.title}”吗？该选题的提纲、正文、文献、版本、反馈将一并删除，且不可恢复。`)) {
    return;
  }
  try {
    await api(`/api/topics/${state.current}`, {method: 'DELETE'});
    state.current = null;
    state.detail = null;
    state.template = null;
    await loadTopics();
    if (state.topics.length) {
      await loadTopic(state.topics[0].topicId);
    } else {
      $('#paperTitle').textContent = '还没有选题';
      $('#paperMeta').textContent = '点击左侧“新建选题”开始';
      $('#stats').innerHTML = '';
      $('#panel').innerHTML = '';
    }
    toast('选题已删除');
  } catch (e) { toast(e.message); }
}

function renderStructure() {
  $('#panel').innerHTML = issueList(state.structure, '结构诊断');
}

// ---------------- AI ----------------

/** 模型输出可能带 markdown 代码块，这里只取最外层 JSON 对象。 */
function aiParse(raw) {
  if (!raw) return null;
  let s = String(raw).trim();
  const i = s.indexOf('{');
  const j = s.lastIndexOf('}');
  if (i < 0 || j <= i) return null;
  try { return JSON.parse(s.slice(i, j + 1)); } catch (e) { return null; }
}

const AI_KIND = {SOURCE:'原文核验',STRUCTURE: '结构诊断', POLISH: '段落润色', CITATION: '引用复核'};

function aiText(x) {
  const s = String(x == null ? '' : x).trim();
  return s.length > 120 ? s.slice(0, 120) + '…' : s;
}

function aiItems(v) {
  return Array.isArray(v) ? v.filter(x => x && String(x).trim()) : [];
}

/** 结构诊断正文：评分 + 三类问题，全部用中文标签排版。 */
function aiStructureHtml(score, missing, logic, suggestions) {
  const line = (label, arr, empty) => {
    const items = aiItems(arr);
    return `<div class="ai-line"><em>${label}</em>${items.length
      ? items.map(aiText).map(esc).join('；') : `<span class="muted">${empty}</span>`}</div>`;
  };
  return `<div class="ai-score"><b>${score == null ? '—' : score}</b>
      <span class="muted">/ 100 分</span></div>
    ${line('缺失环节', missing, '未发现明显缺环')}
    ${line('逻辑问题', logic, '未发现逻辑断裂')}
    ${line('修改建议', suggestions, '暂无建议')}`;
}

/** 历史记录里的模型 JSON 转成结构化中文，避免直接暴露字段名。 */
function aiHistoryHtml(kind, raw) {
  const j = aiParse(raw);
  if (!j) return `<div class="ai-body">${esc(String(raw || ''))}</div>`;
  if (j.score !== undefined || j.missing || j.logic) {
    return `<div class="ai-body">${aiStructureHtml(j.score, j.missing, j.logic, j.suggestions)}</div>`;
  }
  if (j.verdict !== undefined) {
    const cls = ['矛盾','不吻合'].includes(j.verdict) ? 'high' : ['存疑','证据不足'].includes(j.verdict) ? 'mid' : 'ok';
    return `<div class="ai-body"><span class="chip ${cls}">${esc(j.verdict)}</span>
      ${kind==='SOURCE'?'<p>['+esc(j.refNo)+'] '+esc(j.locator)+'　版本 '+esc(j.revision)+'</p><p>'+esc(j.claim)+'</p><blockquote>'+esc(j.quote || '无可定位摘录')+'</blockquote>':''}
      <div class="ai-line">${esc(j.reason || '模型未给出理由')}</div></div>`;
  }
  if (Array.isArray(j.suggestions)) {
    const rows = j.suggestions.filter(x => x && (x.original || x.rewritten)).map(x =>
      `<div class="ai-line"><span class="ai-quote">${esc(aiText(x.original))}</span>
       <span class="ai-arrow">改为</span><span class="ai-quote">${esc(aiText(x.rewritten))}</span>
       ${x.reason ? `<div class="small muted" style="margin-top:4px">理由：${esc(aiText(x.reason))}</div>` : ''}</div>`
    ).join('');
    return `<div class="ai-body">${rows || '<span class="muted">模型未给出改写建议</span>'}</div>`;
  }
  return `<div class="ai-body">${esc(String(raw || ''))}</div>`;
}

function renderAi() {
  const a = state.ai;
  const r = state.aiCite;
  const history = state.aiHistory || [];
  $('#panel').innerHTML = `
    <div class="card">
      <h3>智能结构诊断 ${a ? `<span class="chip">${esc(modelName(a.model))}</span>
        <span class="small muted">耗时 ${a.costMs} 毫秒</span>` : ''}</h3>
      ${a ? aiStructureHtml(a.score, a.missing, a.logic, a.suggestions)
        : `<div class="empty">还没有诊断结果。点击下方按钮，由模型判断章节完整性与论证连贯性；
            规则自检看硬约束，智能诊断看语义，两者互补。
            <div style="margin-top:12px"><button class="primary" id="aiRunBtn">开始智能诊断</button></div></div>`}
    </div>
    <div class="card">
      <h3>引用与文献原文核对</h3>
      <p class="small muted">请选择包含 [编号] 的章节。云模式会将引用句、题名与本地选出的至多 3 段原文发送至百炼。只提交获授权内容。离线模式无法作出原文判断。</p>
      <div class="form-grid">
       <label>章节<select id="proofSec">${state.detail.sections.map(x=>'<option value="'+x.sectionId+'">'+esc(x.sectionNo)+' '+esc(x.heading)+'</option>').join('')}</select></label>
       <label>文献<select id="proofRef">${state.detail.references.map(x=>'<option value="'+x.refNo+'">['+x.refNo+'] '+esc(x.title)+'</option>').join('')}</select></label>
       <label>在该节第几次出现<input id="occ" type="number" min="1" value="1"></label>
       <label>原文位置<input id="locator" maxlength="120" placeholder="如第 12 页第 3 段"></label>
      </div>
      <textarea id="sourceBody" rows="5" style="width:100%" maxlength="30000" placeholder="粘贴原文，按段换行。请保留数字和否定词。"></textarea>
      <p><button class="primary" onclick="sourceReview(this)">核验所选引用</button></p><div id="proofResult" role="status"></div>
    </div>
    <div class="card">
      <h3>题录初筛（仅判断主题相关性）</h3>
      <div class="small muted">只把语义相似度落在 0.30–0.60 的引用交给模型判断，
        题录无法证明引文观点，避免全量调用。</div>
      <div style="margin:10px 0"><button class="${r ? '' : 'primary'}" id="aiCiteBtn">开始复核</button></div>
      ${r ? `<div class="small muted">送审 ${r.checked} 条 · 耗时 ${r.costMs} 毫秒</div>
        <table style="margin-top:10px"><thead><tr><th>段落</th><th>标记</th><th>结论</th><th>理由</th></tr></thead>
        <tbody>${(r.items || []).map(v => `<tr><td>${esc(v.sectionNo)}</td><td>[${v.refNo}]</td>
          <td><span class="chip ${v.verdict === '不吻合' ? 'high' : v.verdict === '存疑' ? 'mid' : 'ok'}">
            ${esc(v.verdict)}</span></td><td>${esc(v.reason)}</td></tr>`).join('') ||
          '<tr><td colspan="4" class="muted">没有落在灰区的引用</td></tr>'}</tbody></table>` : ''}
    </div>
    <div class="card">
      <h3>智能建议历史 <span class="chip">${history.length}</span></h3>
      ${history.map(h => `<div class="ai-item">
        <div class="ai-meta">
          <span>${esc(AI_KIND[h.kind] || h.kind)}</span><span>·</span>
          <span>${esc(modelName(h.model))}</span><span>·</span>
          <span>${esc(h.createdAt)}</span>
          ${h.sectionNo ? `<span>·</span><span>${esc(h.sectionNo)}</span>` : ''}
          <span class="chip ${h.status === 1 ? 'ok' : h.status === 2 ? '' : 'mid'}">
            ${['待处理','已采纳','已忽略'][h.status]}</span>
        </div>
        ${aiHistoryHtml(h.kind, h.content)}
        ${h.status === 0 ? `<div style="margin-top:8px">
          <button class="mini" onclick="aiStatus(${h.id}, 1)">采纳</button>
          <button class="mini" onclick="aiStatus(${h.id}, 2)">忽略</button></div>` : ''}
      </div>`).join('') || '<div class="empty">暂无智能建议记录</div>'}
    </div>`;

  const runBtn = $('#aiRunBtn');
  if (runBtn) runBtn.onclick = () => act('ai');

  const btn = $('#aiCiteBtn');
  if (btn) {
    btn.onclick = async () => {
      btn.disabled = true;
      btn.textContent = '复核中…';
      try {
        state.aiCite = await api(`/api/topics/${state.current}/ai-citation`, {method: 'POST'});
        render();
        toast(`复核完成，送审 ${state.aiCite.checked} 条`);
      } catch (e) {
        toast(e.message);
        btn.disabled = false;
        btn.textContent = '开始复核';
      }
    };
  }
}

async function aiStatus(id, status) {
  try {
    await api(`/api/ai-suggestions/${id}/status`, {method: 'POST', body: JSON.stringify({status})});
    state.aiHistory = await api(`/api/topics/${state.current}/ai-suggestions`);
    render();
    toast('已更新建议状态');
  } catch (e) { toast(e.message); }
}

// ---------------- 主线 ----------------

const renderers = {
  overview: renderOverview, outline: renderOutline, text: renderText, refs: renderRefs,
  feedback: renderFeedback, collab: renderCollab, versions: renderVersions,
  profile: renderProfile, dup: renderDup, cite: renderCite, format: renderFormat,
  structure: renderStructure, ai: renderAi
};

function render() {
  renderTopics();
  renderHead();
  renderStats();
  document.querySelectorAll('.tab').forEach(t => {
    t.classList.toggle('active', t.dataset.tab === state.tab);
  });
  (renderers[state.tab] || renderOverview)();
}

async function ensureTab(tab) {
  const id = state.current;
  if (!id) return;
  if (tab === 'outline' && !state.outline) {
    state.outline = await api(`/api/topics/${id}/outline`);
  } else if (tab === 'refs') {
    state.refs = state.detail.references;
  } else if (tab === 'feedback') {
    state.feedbacks = await api(`/api/topics/${id}/feedback`);
  } else if (tab === 'collab') {
    state.comments = await api(`/api/topics/${id}/comments`);
  } else if (tab === 'profile') {
    state.profile = await api(`/api/topics/${id}/profile`);
  } else if (tab === 'ai') {
    state.aiHistory = await api(`/api/topics/${id}/ai-suggestions`);
  } else if (tab === 'text') {
    state.comments = await api(`/api/topics/${id}/comments`);
  }
}

async function switchTab(tab) {
  state.tab = tab;
  try {
    await ensureTab(tab);
    render();
  } catch (e) {
    toast(e.message);
  }
}

async function loadTopics() {
  state.topics = await api('/api/topics');
  renderTopics();
}

async function loadTopic(id) {
  state.current = id;
  state.dup = null;
  state.cite = null;
  state.format = null;
  state.structure = null;
  state.ai = null;
  state.aiCite = null;
  state.outline = null;
  state.refs = null;
  state.feedbacks = null;
  state.comments = null;
  state.profile = null;
  state.aiHistory = null;
  state.versionDiff = null;
  state.detail = await api(`/api/topics/${id}`);
  state.dup = state.detail.latestCheck;
  state.template = state.detail.template;
  await ensureTab(state.tab);
  render();
}

// ---------------- 操作 ----------------

async function act(name) {
  if (!state.current || state.busy) return;
  const id = state.current;
  state.busy = true;
  document.querySelectorAll('.toolbar button').forEach(b => b.disabled = true);
  try {
    if (name === 'dup') {
      toast('正在查重，请稍候…');
      state.dup = await api(`/api/topics/${id}/dup-check`, {method: 'POST'});
      state.tab = 'dup';
      toast(`查重完成，命中 ${state.dup.hitCount} 处`);
      await refresh();
    } else if (name === 'cite') {
      toast('正在核验引用…');
      state.cite = await api(`/api/topics/${id}/citation-check`, {method: 'POST'});
      state.tab = 'cite';
      toast(`校验完成：可疑 ${state.cite.suspectCount} · 无效 ${state.cite.invalidCount}`);
      await refresh();
    } else if (name === 'format') {
      state.format = await api(`/api/topics/${id}/format-check`, {method: 'POST'});
      state.tab = 'format';
      toast(`格式检查完成，共 ${state.format.count} 项`);
    } else if (name === 'struct') {
      state.structure = await api(`/api/topics/${id}/structure`);
      state.tab = 'structure';
      toast(`结构诊断完成，共 ${state.structure.count} 项`);
    } else if (name === 'ai') {
      toast('智能诊断进行中，通常需要 10–30 秒…');
      state.ai = await api(`/api/topics/${id}/ai-structure`, {method: 'POST'});
      state.tab = 'ai';
      state.aiHistory = await api(`/api/topics/${id}/ai-suggestions`);
      toast(`诊断完成，结构评分 ${state.ai.score}`);
      await refresh();
    } else if (name === 'version') {
      const summary = prompt('本次修改说明', '修改了部分段落');
      if (summary === null) return;
      await api(`/api/topics/${id}/version`, {method: 'POST', body: JSON.stringify({summary})});
      toast('版本已保存');
      await refresh();
      state.tab = 'versions';
    }
    render();
  } catch (e) {
    toast(e.message);
  } finally {
    state.busy = false;
    document.querySelectorAll('.toolbar button').forEach(b => b.disabled = false);
  }
}

async function refresh() {
  state.detail = await api(`/api/topics/${state.current}`);
  state.template = state.detail.template;
  state.dup = state.detail.latestCheck;
  render();
}

async function cycleMilestone(id, status) {
  const next = (status + 1) % 3;
  try {
    await api(`/api/milestones/${id}/status`, {method: 'POST', body: JSON.stringify({status: next})});
    state.detail = await api(`/api/topics/${state.current}`);
    if (state.tab === 'overview') render();
    toast(`里程碑状态：${['未开始','进行中','已完成'][next]}`);
  } catch (e) { toast(e.message); }
}

document.querySelectorAll('.toolbar button').forEach(b => {
  b.onclick = () => act(b.dataset.act);
});
document.querySelectorAll('.tab').forEach(t => {
  t.onclick = () => switchTab(t.dataset.tab);
});

(async function boot() {
  try {
    state.users = await api('/api/users');
    await loadTopics();
    if (state.topics.length) {
      await loadTopic(state.topics[0].topicId);
    } else {
      $('#paperTitle').textContent = '还没有选题';
      $('#paperMeta').textContent = '点击左侧“新建选题”开始';
    }
  } catch (e) {
    toast('加载失败：' + e.message);
  }
})();

async function assignByNumber(id) {
  const studentNo=prompt('请输入负责本节的学生学号。演示组员为 demo02。');
  if(!studentNo?.trim())return;
  try {
    await api('/api/sections/'+id+'/assign',{method:'PUT',body:JSON.stringify({studentNo:studentNo.trim()})});
    await refresh();toast('已授予本节编辑与评论权限');
  }catch(e){toast(e.message)}
}
async function sourceReview(btn) {
  const area=$('#proofResult'),topic=state.current;
  const body={sectionId:Number($('#proofSec').value),refNo:Number($('#proofRef').value),
      occurrence:Number($('#occ').value),locator:$('#locator').value.trim(),source:$('#sourceBody').value.trim()};
  if(!body.refNo||!body.sectionId||!body.locator||!body.source||!Number.isInteger(body.occurrence)||body.occurrence<1){
    area.textContent='请核对章节、文献、出现次数、原文位置和内容。';return;
  }
  btn.disabled=true;area.textContent='正在核验引用…';
  try {
    const r=await api('/api/topics/'+topic+'/ai-source',{method:'POST',body:JSON.stringify(body)});
    area.innerHTML='<h3>'+esc(r.verdict)+'　'+esc(modelName(r.model))+'</h3><p>引用句　'+esc(r.claim)+'</p><p>证据　'+esc(r.locator)+'</p><blockquote>'+
      esc(r.quote||'无可定位摘录')+'</blockquote><p>'+esc(r.reason)+'</p><details><summary>查看命中段落</summary><p>'+esc(r.passage)+'</p></details>';
    if(topic===state.current)state.aiHistory=await api('/api/topics/'+topic+'/ai-suggestions');
  }catch(e){area.textContent=e.message}finally{btn.disabled=false}
}
async function assignments(){
  const dialog=$('#taskDialog'),list=$('#taskList'),draft=$('#taskText'),status=$('#taskState');
  try{
    const rows=await api('/api/assigned');
    if(!rows.length){toast('暂无其他同学分配的章节');return}
    list.replaceChildren();
    rows.forEach((s,i)=>list.add(new Option('章节 '+s.sectionNo+'　'+s.heading+'　#'+s.sectionId,i)));
    let index=0;
    const dirty=()=>draft.value!==(rows[index].content||'');
    const show=()=>{draft.value=rows[index].content||'';status.textContent='当前修订号 '+rows[index].revision;$('#taskNote').value=''};
    list.onchange=()=>{if(dirty()&&!confirm('放弃未保存的编辑？')){list.value=index;return}index=Number(list.value);show()};
    function close(e){if(dirty()&&!confirm('放弃未保存的编辑？')){e.preventDefault();return} dialog.close()}
    dialog.oncancel=close;$('#taskClose').onclick=close;
    async function send(note){
      const s=rows[index],msg=$('#taskNote'),snapshot=draft.value;
      if(note&&!msg.value.trim())return;
      const controls=[list,$('#taskSave'),$('#taskSend'),$('#taskClose')];
      controls.forEach(x=>x.disabled=true);status.textContent='正在提交…';
      try{
        const r=await api('/api/assigned/'+s.sectionId+(note?'/comments':''),{method:note?'POST':'PUT',
          body:JSON.stringify(note?{content:msg.value}:{content:snapshot,revision:String(s.revision)})});
        if(note){msg.value='';status.textContent='评论已提交给选题负责人'}
        else{rows[index]=r;status.textContent='已保存修订 '+r.revision+(dirty()?'，有新改动待保存':'')}
      }catch(e){status.textContent=e.message+'　草稿仍在，请先复制再重新打开。'}
      finally{controls.forEach(x=>x.disabled=false)}
    }
    $('#taskSave').onclick=()=>send(false);$('#taskSend').onclick=()=>send(true);show();dialog.showModal();
  }catch(e){toast(e.message)}
}
