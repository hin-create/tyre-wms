/* 轮胎仓库管理系统 —— 前端交互逻辑（原生 JS，无框架） */

const TITLES = {
  dashboard: '仪表盘', tires: '轮胎档案', stock: '库存查询',
  inbound: '入库登记', outbound: '出库登记', logs: '出入库记录'
};

/* ---------------- 基础工具 ---------------- */

async function api(path, params = {}, method = 'GET') {
  let url = path;
  const opt = { method, headers: {} };
  if (method === 'GET') {
    const q = new URLSearchParams(params).toString();
    if (q) url += '?' + q;
  } else {
    opt.headers['Content-Type'] = 'application/json';
    opt.body = JSON.stringify(params);
  }
  const res = await fetch(url, opt);
  const json = await res.json();
  if (json.code !== 200) {
    throw new Error(json.msg || '请求失败');
  }
  return json.data;
}

function esc(s) {
  if (s === null || s === undefined) return '';
  return String(s)
    .replace(/&/g, '&amp;').replace(/</g, '&lt;')
    .replace(/>/g, '&gt;').replace(/"/g, '&quot;');
}

function money(n) {
  return '¥' + Number(n || 0).toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 });
}

let toastTimer = null;
function toast(msg, ok = true) {
  const el = document.getElementById('toast');
  el.textContent = msg;
  el.className = 'toast show ' + (ok ? 'ok' : 'err');
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => { el.className = 'toast'; }, 2200);
}

/* ---------------- 视图切换 ---------------- */

const LOADERS = {
  dashboard: loadDashboard,
  tires: loadTires,
  stock: loadStock,
  inbound: loadInbound,
  outbound: loadOutbound,
  logs: loadLogs
};

document.querySelectorAll('.nav-item').forEach(el => {
  el.addEventListener('click', () => switchView(el.dataset.view));
});

function switchView(view) {
  document.querySelectorAll('.nav-item').forEach(n =>
    n.classList.toggle('active', n.dataset.view === view));
  document.querySelectorAll('.view').forEach(v =>
    v.classList.toggle('active', v.id === 'view-' + view));
  document.getElementById('pageTitle').textContent = TITLES[view] || view;
  if (LOADERS[view]) LOADERS[view]();
  if (view === 'inbound') {
    setTimeout(() => document.getElementById('scanInput').focus(), 50);
  }
}

/* ---------------- 仪表盘 ---------------- */

async function loadDashboard() {
  try {
    const d = await api('/api/dashboard');

    const cards = [
      ['轮胎型号', d.tireCount, '种', ''],
      ['库存总量', d.totalQty, '条', 'good'],
      ['库存总值', money(d.totalValue), '', ''],
      ['低库存预警', d.lowStock, '项', d.lowStock > 0 ? 'warn' : ''],
      ['今日入库', d.todayIn, '条', ''],
      ['今日出库', d.todayOut, '条', '']
    ];
    document.getElementById('statCards').innerHTML = cards.map(c => `
      <div class="stat ${c[3]}">
        <div class="label">${c[0]}</div>
        <div class="value">${c[1]}<span class="unit">${c[2]}</span></div>
      </div>`).join('');

    // 趋势图
    const series = d.series || [];
    const max = Math.max(1, ...series.map(s => Math.max(s.in, s.out)));
    document.getElementById('trendChart').innerHTML = series.map(s => `
      <div class="bar-group">
        <div class="bar-pair">
          <div class="bar in" style="height:${(s.in / max * 100)}%" title="入库 ${s.in} 条"></div>
          <div class="bar out" style="height:${(s.out / max * 100)}%" title="出库 ${s.out} 条"></div>
        </div>
        <div class="bar-label">${s.date}</div>
      </div>`).join('');

    // 低库存
    const lowList = d.lowList || [];
    document.getElementById('lowList').innerHTML = lowList.length
      ? lowList.map(r => `
        <tr>
          <td><span class="badge gray">${esc(r.code)}</span></td>
          <td>${esc(r.brand)}</td>
          <td>${esc(r.spec)}</td>
          <td class="num">${r.quantity}</td>
          <td class="num">${r.safe_stock}</td>
          <td><span class="badge low">需补货</span></td>
        </tr>`).join('')
      : '<tr><td colspan="6" class="empty">暂无低库存预警，库存健康</td></tr>';

    await loadBrandStats();
  } catch (e) {
    toast(e.message, false);
  }
}

async function loadBrandStats() {
  try {
    const list = await api('/api/stats/brand');
    const max = Math.max(1, ...list.map(r => Number(r.qty) || 0));
    document.getElementById('brandList').innerHTML = list.length
      ? list.map(r => `
        <div class="brand-row">
          <div class="brand-top">
            <b>${esc(r.brand || '未分类')}</b>
            <span>${r.qty} 条 · ${money(r.amount)}</span>
          </div>
          <div class="brand-bar"><i style="width:${(r.qty / max * 100)}%"></i></div>
        </div>`).join('')
      : '<div class="empty">暂无库存数据</div>';
  } catch (e) { /* 静默 */ }
}

/* ---------------- 轮胎档案 ---------------- */

let tireCache = [];

async function loadTires() {
  try {
    const kw = document.getElementById('tireKw').value.trim();
    tireCache = await api('/api/tires', { keyword: kw });
    document.getElementById('tireList').innerHTML = tireCache.length
      ? tireCache.map(t => `
        <tr>
          <td><b>${esc(t.code)}</b></td>
          <td>${esc(t.barcode || t.code)}</td>
          <td>${esc(t.brand)}</td>
          <td>${esc(t.spec)}</td>
          <td>${esc(t.model)}</td>
          <td>${esc(t.unit)}</td>
          <td class="num">${money(t.price)}</td>
          <td class="num">${t.safe_stock}</td>
          <td class="num">${t.quantity}</td>
          <td>${esc(t.location)}</td>
          <td>${esc(t.remark)}</td>
          <td>
            <a class="link" onclick="openTireModal(${t.id})">编辑</a>
            <a class="link" onclick="openLabelModal(${t.id})">标签</a>
            <a class="link danger" onclick="deleteTire(${t.id})">删除</a>
          </td>
        </tr>`).join('')
      : '<tr><td colspan="12" class="empty">没有符合条件的轮胎</td></tr>';
  } catch (e) { toast(e.message, false); }
}

function openTireModal(id) {
  const t = id ? tireCache.find(x => x.id === id) : null;
  document.getElementById('dialogTitle').textContent = id ? '编辑轮胎' : '新增轮胎';
  document.getElementById('fId').value = t ? t.id : '';
  document.getElementById('fCode').value = t ? (t.code || '') : '';
  document.getElementById('fBarcode').value = t ? (t.barcode || '') : '';
  document.getElementById('fBrand').value = t ? (t.brand || '') : '';
  document.getElementById('fSpec').value = t ? (t.spec || '') : '';
  document.getElementById('fModel').value = t ? (t.model || '') : '';
  document.getElementById('fUnit').value = t ? (t.unit || '条') : '条';
  document.getElementById('fPrice').value = t ? t.price : 0;
  document.getElementById('fSafe').value = t ? t.safe_stock : 0;
  document.getElementById('fLoc').value = t ? (t.location || '') : '';
  document.getElementById('fRemark').value = t ? (t.remark || '') : '';
  document.getElementById('tireMask').classList.add('show');
}

function closeTireModal() {
  document.getElementById('tireMask').classList.remove('show');
}

async function saveTire() {
  const data = {
    id: document.getElementById('fId').value,
    code: document.getElementById('fCode').value.trim(),
    barcode: document.getElementById('fBarcode').value.trim(),
    brand: document.getElementById('fBrand').value.trim(),
    spec: document.getElementById('fSpec').value.trim(),
    model: document.getElementById('fModel').value.trim(),
    unit: document.getElementById('fUnit').value.trim() || '条',
    price: document.getElementById('fPrice').value || 0,
    safeStock: document.getElementById('fSafe').value || 0,
    location: document.getElementById('fLoc').value.trim(),
    remark: document.getElementById('fRemark').value.trim()
  };
  if (!data.code) { toast('编号不能为空', false); return; }
  try {
    await api('/api/tire/save', data, 'POST');
    closeTireModal();
    toast('保存成功');
    loadTires();
  } catch (e) {
    toast(e.message, false);
  }
}

async function deleteTire(id) {
  if (!confirm('确定删除这条轮胎档案吗？')) return;
  try {
    await api('/api/tire/delete', { id }, 'POST');
    toast('已删除');
    loadTires();
  } catch (e) {
    toast(e.message, false);
  }
}

/* ---------------- 库存查询 ---------------- */

async function loadStock() {
  try {
    const data = await api('/api/stock', {
      keyword: document.getElementById('stockKw').value.trim(),
      status: document.getElementById('stockStatus').value
    });
    document.getElementById('stockList').innerHTML = data.length
      ? data.map(r => {
          const low = r.quantity < r.safe_stock;
          return `<tr>
            <td><b>${esc(r.code)}</b></td>
            <td>${esc(r.brand)}</td>
            <td>${esc(r.spec)}</td>
            <td>${esc(r.model)}</td>
            <td class="num"><b>${r.quantity}</b></td>
            <td class="num">${r.safe_stock}</td>
            <td class="num">${money(r.price)}</td>
            <td class="num">${money(r.quantity * r.price)}</td>
            <td>${esc(r.location)}</td>
            <td>${low ? '<span class="badge low">低于安全库存</span>'
                      : '<span class="badge ok">正常</span>'}</td>
          </tr>`;
        }).join('')
      : '<tr><td colspan="10" class="empty">没有符合条件的库存记录</td></tr>';
  } catch (e) { toast(e.message, false); }
}

/* ---------------- 入库 ---------------- */

let tireOptions = [];

async function loadTireOptions() {
  try {
    tireOptions = await api('/api/tires', {});
    const opts = tireOptions.map(t =>
      `<option value="${t.id}">${esc(t.code)} · ${esc(t.brand)} ${esc(t.spec)}（库存 ${t.quantity}）</option>`).join('');
    const s1 = document.getElementById('inTire');
    const s2 = document.getElementById('outTire');
    if (s1.innerHTML !== opts) s1.innerHTML = opts;
    if (s2.innerHTML !== opts) s2.innerHTML = opts;
  } catch (e) { /* 静默 */ }
}

async function loadInbound() {
  await loadTireOptions();
  try {
    const list = await api('/api/inbounds', {});
    document.getElementById('inList').innerHTML = list.length
      ? list.map(r => `
        <tr>
          <td>${esc(r.order_no)}</td>
          <td>${esc(r.brand)} ${esc(r.spec)}</td>
          <td class="num">${r.qty}</td>
          <td>${esc(r.supplier)}</td>
          <td>${esc(r.created_at)}</td>
        </tr>`).join('')
      : '<tr><td colspan="5" class="empty">暂无入库记录</td></tr>';
  } catch (e) { toast(e.message, false); }
}

async function submitInbound() {
  const data = {
    tireId: document.getElementById('inTire').value,
    qty: document.getElementById('inQty').value,
    price: document.getElementById('inPrice').value || 0,
    supplier: document.getElementById('inSupplier').value.trim(),
    operator: document.getElementById('inOp').value.trim(),
    remark: document.getElementById('inRemark').value.trim()
  };
  try {
    const res = await api('/api/inbound/save', data, 'POST');
    toast('入库成功，单号 ' + res.orderNo);
    document.getElementById('inQty').value = 10;
    document.getElementById('inRemark').value = '';
    document.getElementById('scanInput').value = '';
    showScanResult('未匹配轮胎，请扫描或输入条码');
    loadInbound();
  } catch (e) {
    toast(e.message, false);
  }
}

/* ---------------- 出库 ---------------- */

async function loadOutbound() {
  await loadTireOptions();
  try {
    const list = await api('/api/outbounds', {});
    document.getElementById('outList').innerHTML = list.length
      ? list.map(r => `
        <tr>
          <td>${esc(r.order_no)}</td>
          <td>${esc(r.brand)} ${esc(r.spec)}</td>
          <td class="num">${r.qty}</td>
          <td>${esc(r.receiver)}</td>
          <td>${esc(r.created_at)}</td>
        </tr>`).join('')
      : '<tr><td colspan="5" class="empty">暂无出库记录</td></tr>';
  } catch (e) { toast(e.message, false); }
}

async function submitOutbound() {
  const data = {
    tireId: document.getElementById('outTire').value,
    qty: document.getElementById('outQty').value,
    receiver: document.getElementById('outReceiver').value.trim(),
    operator: document.getElementById('outOp').value.trim(),
    remark: document.getElementById('outRemark').value.trim()
  };
  try {
    const res = await api('/api/outbound/save', data, 'POST');
    toast('出库成功，单号 ' + res.orderNo);
    document.getElementById('outQty').value = 1;
    document.getElementById('outRemark').value = '';
    loadOutbound();
  } catch (e) {
    toast(e.message, false);
  }
}

/* ---------------- 出入库记录 ---------------- */

async function loadLogs() {
  try {
    const list = await api('/api/logs', {
      type: document.getElementById('logType').value,
      keyword: document.getElementById('logKw').value.trim()
    });
    document.getElementById('logList').innerHTML = list.length
      ? list.map(r => `
        <tr>
          <td>${esc(r.created_at)}</td>
          <td>${r.type === 'IN' ? '<span class="badge in">入库</span>'
                                : '<span class="badge out">出库</span>'}</td>
          <td>${esc(r.ref_no)}</td>
          <td>${esc(r.brand)} ${esc(r.spec)}</td>
          <td class="num">${r.type === 'IN' ? '+' : '-'}${r.qty}</td>
          <td class="num">${r.balance}</td>
          <td>${esc(r.op_name)}</td>
          <td>${esc(r.note)}</td>
        </tr>`).join('')
      : '<tr><td colspan="8" class="empty">暂无出入库记录</td></tr>';
  } catch (e) { toast(e.message, false); }
}

/* ---------------- 扫码与条码标签 ---------------- */

let currentLabelTire = null;
let scanStream = null;
let scanRaf = null;
let scanLocked = false;

function showScanResult(html, cls) {
  const el = document.getElementById('scanResult');
  el.innerHTML = html;
  el.className = 'scan-result' + (cls ? ' ' + cls : '');
}

async function lookupByCode(code) {
  const value = (code === undefined ? document.getElementById('scanInput').value : code).trim();
  if (!value) { toast('请先扫描或输入条码', false); return; }
  try {
    const t = await api('/api/tire/lookup', { code: value });
    document.getElementById('inTire').value = t.id;
    showScanResult(`<b>${esc(t.code)}</b> · ${esc(t.brand)} ${esc(t.spec)} · 当前库存 <b>${t.quantity}</b> 条，已带入入库单`, 'hit');
    document.getElementById('scanInput').value = '';
    document.getElementById('inQty').focus();
  } catch (e) {
    showScanResult('未匹配：' + esc(e.message), 'miss');
    toast(e.message, false);
  }
}

function openScanModal() {
  document.getElementById('scanMask').classList.add('show');
  const video = document.getElementById('scanVideo');
  const tip = document.getElementById('scanTip');
  tip.textContent = '正在打开摄像头…';
  scanLocked = false;
  if (!navigator.mediaDevices || !navigator.mediaDevices.getUserMedia) {
    tip.textContent = '当前浏览器不支持摄像头扫码，请用扫码枪或手工输入';
    return;
  }
  navigator.mediaDevices.getUserMedia({ video: { facingMode: { ideal: 'environment' } } })
    .then(stream => {
      scanStream = stream;
      video.srcObject = stream;
      return video.play();
    })
    .then(() => {
      tip.textContent = '请将二维码对准摄像头，识别后自动带入';
      scanLoop();
    })
    .catch(err => {
      tip.textContent = '摄像头打开失败：' + (err.message || err.name) +
        '。请检查浏览器站点权限和 Windows 相机隐私设置，或改用扫码枪/手工输入';
    });
}

function scanLoop() {
  const video = document.getElementById('scanVideo');
  const canvas = document.getElementById('scanCanvas');
  if (!document.getElementById('scanMask').classList.contains('show')) return;
  if (video.readyState === video.HAVE_ENOUGH_DATA) {
    const w = video.videoWidth;
    const h = video.videoHeight;
    if (w && h) {
      canvas.width = w;
      canvas.height = h;
      const ctx = canvas.getContext('2d', { willReadFrequently: true });
      ctx.drawImage(video, 0, 0, w, h);
      const img = ctx.getImageData(0, 0, w, h);
      const found = typeof jsQR === 'function'
        ? jsQR(img.data, w, h, { inversionAttempts: 'dontInvert' })
        : null;
      if (found && found.data && !scanLocked) {
        scanLocked = true;
        document.getElementById('scanTip').textContent = '已识别：' + found.data;
        closeScanModal();
        lookupByCode(found.data);
        return;
      }
    }
  }
  scanRaf = requestAnimationFrame(scanLoop);
}

function closeScanModal() {
  document.getElementById('scanMask').classList.remove('show');
  if (scanRaf) { cancelAnimationFrame(scanRaf); scanRaf = null; }
  if (scanStream) {
    scanStream.getTracks().forEach(t => t.stop());
    scanStream = null;
  }
}

function openLabelModal(id) {
  const t = tireCache.find(x => x.id === id);
  if (!t) return;
  currentLabelTire = t;
  document.getElementById('labelCopies').value = 1;
  renderLabelPreview();
  document.getElementById('labelMask').classList.add('show');
}

function closeLabelModal() {
  document.getElementById('labelMask').classList.remove('show');
}

function renderLabelPreview() {
  if (!currentLabelTire) return;
  const t = currentLabelTire;
  const raw = parseInt(document.getElementById('labelCopies').value, 10);
  const copies = Math.max(1, Math.min(20, isNaN(raw) ? 1 : raw));
  const content = t.barcode || t.code;
  const type = document.getElementById('labelType').value;
  let imgHtml = '<div style="font-size:11px">条码生成库未加载</div>';
  if (type === 'code128') {
    if (typeof JsBarcode === 'function') {
      const el = document.createElementNS('http://www.w3.org/2000/svg', 'svg');
      JsBarcode(el, content, { format: 'CODE128', displayValue: false, width: 2, height: 60, margin: 4 });
      imgHtml = '<div class="barcode-wrap">' + el.outerHTML + '</div>';
    }
  } else if (typeof qrcode === 'function') {
    const qr = qrcode(0, 'M');
    qr.addData(content);
    qr.make();
    imgHtml = '<div class="qr-wrap">' + qr.createSvgTag(4, 2) + '</div>';
  }
  let html = '';
  for (let i = 0; i < copies; i++) {
    html += `<div class="label-card">${imgHtml}<div class="label-code">${esc(content)}</div>` +
            `<div class="label-sub">${esc(t.brand || '')} ${esc(t.spec || '')} · ${esc(t.location || '')}</div></div>`;
  }
  document.getElementById('labelPreview').innerHTML = html;
  document.getElementById('printArea').innerHTML = html;
}

/* ---------------- 初始化 ---------------- */

document.getElementById('today').textContent = new Date().toLocaleDateString('zh-CN', {
  year: 'numeric', month: '2-digit', day: '2-digit'
});

// 支持通过地址栏 hash 直接打开某个视图，例如 http://localhost:8080/#tires
function openFromHash() {
  const h = (location.hash || '').replace('#', '');
  if (h && LOADERS[h]) {
    switchView(h);
  } else {
    loadDashboard();
  }
}
window.addEventListener('hashchange', openFromHash);
openFromHash();

let kwTimer = null;
document.getElementById('tireKw').addEventListener('input', () => {
  clearTimeout(kwTimer);
  kwTimer = setTimeout(loadTires, 300);
});
document.getElementById('stockKw').addEventListener('input', () => {
  clearTimeout(kwTimer);
  kwTimer = setTimeout(loadStock, 300);
});
document.getElementById('logKw').addEventListener('input', () => {
  clearTimeout(kwTimer);
  kwTimer = setTimeout(loadLogs, 300);
});

document.getElementById('tireMask').addEventListener('click', e => {
  if (e.target.id === 'tireMask') closeTireModal();
});

document.getElementById('scanInput').addEventListener('keydown', e => {
  if (e.key === 'Enter') {
    e.preventDefault();
    lookupByCode();
  }
});
document.getElementById('scanMask').addEventListener('click', e => {
  if (e.target.id === 'scanMask') closeScanModal();
});
document.getElementById('labelMask').addEventListener('click', e => {
  if (e.target.id === 'labelMask') closeLabelModal();
});

