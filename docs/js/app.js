import { LocalDB } from './db.js';
import {
  QUESTION_TYPES,
  isBank,
  bankExams,
  bankQuestions,
  parseExamText,
  parsePages,
  parseBatchOfficialAnswers,
  extractAnswerKeyEntries,
  mergeAnswerKeyIntoDrafts,
  gradeQuestionLocally,
  buildOfflineMockDrafts,
  fileToResizedCanvas,
  cropCanvasByNormalizedBbox,
  extractDocxTextLocal
} from './parser.js';
import {
  AI_PROVIDERS,
  loadAiSettings,
  saveAiSettings,
  isAiActive,
  isCloudAi,
  effectiveModel,
  maskKey,
  validateApiKey,
  testAiConnection,
  parseExamWithAi,
  extractAnswerKeyWithAi,
  generateMockQuestionsWithAi,
  gradeShortAnswerWithAi
} from './ai.js';

const AUTO_ADVANCE_KEY = 'examlens_auto_advance_v1';

const state = {
  view: 'home', // home | scan | exams | examDetail | takeExam | result | wrong | settings
  exams: [],
  questions: [],
  attempts: [],
  wrongRecords: [],
  aiSettings: loadAiSettings(),
  autoAdvance: localStorage.getItem(AUTO_ADVANCE_KEY) !== 'false',

  // Scan / Import state
  scan: {
    drafts: [],
    rawText: '',
    title: '',
    subject: '一般科目',
    targetAppendExamId: null,
    targetAppendExamTitle: '',
    allowAiInfer: false, // Safer default on web for confidential banks!
    sourceImages: []
  },

  // Exam list sub-tab
  examListTab: 'exams',

  // Detail manager
  managingExamId: null,
  detailTypeFilter: null,

  // Active Exam Session
  session: null,
  timerInterval: null,
  autoAdvanceTimer: null,

  // Result Detail
  resultDetail: null,
  resultOnlyWrong: false,

  // Wrong Book state
  wrong: {
    recentCount: 3,
    excludeMastered: true,
    types: new Set(Object.keys(QUESTION_TYPES)),
    customTitle: '',
    candidateCount: 0,
    mode: 'list', // list | flashcard
    onlyUnmastered: true,
    flashIdx: 0,
    flashReveal: false
  }
};

// ---- Helpers ----
const $ = (sel, root = document) => root.querySelector(sel);
const esc = (s) => String(s ?? '').replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
const fmtTime = (ts) => {
  const d = new Date(ts);
  const pad = (n) => String(n).padStart(2, '0');
  return `${pad(d.getMonth() + 1)}/${pad(d.getDate())} ${pad(d.getHours())}:${pad(d.getMinutes())}`;
};

let toastTimeout = null;
function showToast(msg) {
  const root = $('#toast-root');
  root.innerHTML = `<div class="toast">${esc(msg)}</div>`;
  clearTimeout(toastTimeout);
  toastTimeout = setTimeout(() => { root.innerHTML = ''; }, 3200);
}

function setBusy(text) {
  const root = $('#busy-root');
  if (!text) { root.innerHTML = ''; return; }
  root.innerHTML = `<div class="busy-overlay"><div class="spinner"></div><div>${esc(text)}</div></div>`;
}

function closeModal() {
  $('#modal-root').innerHTML = '';
}

function openModal(html, onMount) {
  const root = $('#modal-root');
  root.innerHTML = `<div class="modal-backdrop" id="modal-bg"><div class="modal-box">${html}</div></div>`;
  $('#modal-bg').addEventListener('click', (e) => {
    if (e.target.id === 'modal-bg') closeModal();
  });
  if (onMount) onMount($('.modal-box', root));
}

async function refreshData() {
  const [exams, questions, attempts, wrongRecords] = await Promise.all([
    LocalDB.getAll('exams'),
    LocalDB.getAll('questions'),
    LocalDB.getAll('attempts'),
    LocalDB.getAll('wrongRecords')
  ]);
  state.exams = exams.sort((a, b) => b.createdAt - a.createdAt);
  state.questions = questions;
  state.attempts = attempts.sort((a, b) => b.finishedAt - a.finishedAt);
  state.wrongRecords = wrongRecords.sort((a, b) => Number(a.mastered) - Number(b.mastered) || b.lastWrongAt - a.lastWrongAt);
  await refreshWrongCandidateCount();
}

async function refreshWrongCandidateCount() {
  const cands = await LocalDB.getRecentWrongCandidates(
    state.wrong.recentCount,
    state.wrong.types,
    state.wrong.excludeMastered, state
  );
  state.wrong.candidateCount = cands.length;
}

function updateTopbarAndNav() {
  const pill = $('#mode-pill');
  if (isCloudAi(state.aiSettings)) {
    pill.className = 'mode-pill ai';
    pill.textContent = '⚠️ 雲端 AI 模式';
  } else if (isAiActive(state.aiSettings)) {
    pill.className = 'mode-pill safe';
    pill.textContent = '🔒 內網 AI 模式';
  } else {
    pill.className = 'mode-pill safe';
    pill.textContent = '🔒 本機安全模式';
  }

  const mainTabs = ['home', 'scan', 'exams', 'wrong'];
  const isMain = mainTabs.includes(state.view);
  $('#bottom-nav').style.display = isMain ? 'grid' : 'none';
  document.querySelectorAll('.nav-item').forEach((btn) => {
    btn.classList.toggle('active', btn.dataset.tab === state.view);
  });
}

function navigate(view) {
  if (state.view === 'takeExam' && view !== 'takeExam') {
    clearInterval(state.timerInterval);
    clearTimeout(state.autoAdvanceTimer);
  }
  state.view = view;
  window.scrollTo(0, 0);
  render();
}

// ---- Lazy External Local-Execution Libraries (PDF.js & Tesseract.js) ----
function loadScript(src) {
  return new Promise((resolve, reject) => {
    if (document.querySelector(`script[src="${src}"]`)) return resolve();
    const s = document.createElement('script');
    s.src = src;
    s.onload = resolve;
    s.onerror = () => reject(new Error(`無法載入模組 ${src}（請確認網路連線）`));
    document.head.appendChild(s);
  });
}

async function renderPdfFileToCanvases(file, maxPages = 10) {
  await loadScript('https://cdn.jsdelivr.net/npm/pdfjs-dist@3.11.174/build/pdf.min.js');
  window.pdfjsLib.GlobalWorkerOptions.workerSrc = 'https://cdn.jsdelivr.net/npm/pdfjs-dist@3.11.174/build/pdf.worker.min.js';
  const buf = await file.arrayBuffer();
  const pdf = await window.pdfjsLib.getDocument({ data: buf }).promise;
  const count = Math.min(pdf.numPages, maxPages);
  const canvases = [];
  for (let i = 1; i <= count; i++) {
    const page = await pdf.getPage(i);
    const vp = page.getViewport({ scale: 2.0 });
    const canvas = document.createElement('canvas');
    canvas.width = Math.round(vp.width);
    canvas.height = Math.round(vp.height);
    const ctx = canvas.getContext('2d');
    ctx.fillStyle = '#ffffff';
    ctx.fillRect(0, 0, canvas.width, canvas.height);
    await page.render({ canvasContext: ctx, viewport: vp }).promise;
    canvases.push(canvas);
  }
  return canvases;
}

async function runLocalBrowserOcr(canvases, onProgress) {
  await loadScript('https://cdn.jsdelivr.net/npm/tesseract.js@5/dist/tesseract.min.js');
  const pageTexts = [];
  for (let i = 0; i < canvases.length; i++) {
    onProgress(`正在瀏覽器本機離線辨識第 ${i + 1} / ${canvases.length} 頁（資料不出裝置）...`);
    const { data } = await window.Tesseract.recognize(canvases[i], 'chi_tra+eng');
    pageTexts.push((data.text || '').trim());
  }
  return pageTexts;
}

// ---- Core Import Processing ----
async function processImportedFiles(files, mode = 'auto') {
  if (!files || !files.length) return;
  const fileArr = Array.from(files);
  const firstName = fileArr[0].name.replace(/\.[^.]+$/, '') || '匯入考卷';

  try {
    setBusy('正在讀取檔案...');
    const canvases = [];
    let rawDocText = '';

    for (const f of fileArr) {
      const lower = f.name.toLowerCase();
      if (f.type.startsWith('image/') || /\.(jpg|jpeg|png|webp)$/.test(lower)) {
        canvases.push(await fileToResizedCanvas(f, 2048));
      } else if (f.type === 'application/pdf' || lower.endsWith('.pdf')) {
        setBusy('正在本機轉換 PDF 頁面...');
        const pdfCanvases = await renderPdfFileToCanvases(f, 10);
        canvases.push(...pdfCanvases);
      } else if (lower.endsWith('.docx')) {
        setBusy('正在本機解析 Word (.docx) 文字...');
        rawDocText += (rawDocText ? '\n\n' : '') + await extractDocxTextLocal(f);
      } else {
        rawDocText += (rawDocText ? '\n\n' : '') + await f.text();
      }
    }

    await processCanvasesAndText(firstName, canvases, rawDocText);
  } catch (err) {
    setBusy('');
    showToast(`匯入失敗：${err.message}`);
  }
}

async function processCanvasesAndText(fallbackTitle, canvases, rawDocText) {
  const fullPageDataUrls = canvases.map((c) => c.toDataURL('image/jpeg', 0.84));
  const aiOn = isAiActive(state.aiSettings);

  try {
    if (aiOn) {
      setBusy(canvases.length > 2 ? `正在透過 AI 分批高精度辨識（共 ${canvases.length} 頁）...` : '正在透過 AI 辨識題目、解答配對與單題裁切...');
      const b64List = fullPageDataUrls.map((u) => u.split(',')[1]);
      try {
        const parsed = await parseExamWithAi(state.aiSettings, b64List, rawDocText, fallbackTitle, state.scan.allowAiInfer);
        if (parsed.questions.length > 0) {
          const withCrops = parsed.questions.map((d) => {
            let cropUrl = null;
            if (d.sourcePageIndex >= 0 && d.sourcePageIndex < canvases.length && d.sourceBbox?.length === 4) {
              cropUrl = cropCanvasByNormalizedBbox(canvases[d.sourcePageIndex], d.sourceBbox);
            }
            const imgs = [];
            if (cropUrl) imgs.push({ isCrop: true, dataUrl: cropUrl });
            fullPageDataUrls.forEach((u) => imgs.push({ isCrop: false, dataUrl: u }));
            return { ...d, sourceImages: imgs, sourceRawText: rawDocText };
          });
          state.scan = {
            ...state.scan,
            drafts: withCrops,
            rawText: rawDocText,
            title: parsed.suggestedTitle,
            subject: parsed.suggestedSubject,
            sourceImages: fullPageDataUrls.map((u) => ({ isCrop: false, dataUrl: u }))
          };
          setBusy('');
          const matchMsg = parsed.matchedAnswerKeyCount > 0 ? `（已自動配對 ${parsed.matchedAnswerKeyCount} 題解答頁答案）` : '';
          showToast(`AI 已辨識出 ${withCrops.length} 題${matchMsg}`);
          navigate('scan');
          return;
        }
      } catch (aiErr) {
        showToast(`AI 呼叫失敗（${aiErr.message}），改用本機離線辨識。`);
      }
    }

    // Local Offline Mode (100% in-browser!)
    let pageTexts = [];
    let fullText = rawDocText;
    if (!fullText && canvases.length > 0) {
      pageTexts = await runLocalBrowserOcr(canvases, (msg) => setBusy(msg));
      fullText = pageTexts.join('\n\n');
    }

    const parsed = pageTexts.length >= 2
      ? parsePages(pageTexts, fallbackTitle)
      : parseExamText(fullText, fallbackTitle);

    const imgs = fullPageDataUrls.map((u) => ({ isCrop: false, dataUrl: u }));
    const drafts = parsed.questions.map((d) => ({ ...d, sourceImages: imgs, sourceRawText: fullText }));
    state.scan = {
      ...state.scan,
      drafts,
      rawText: fullText,
      title: parsed.suggestedTitle,
      subject: parsed.suggestedSubject,
      sourceImages: imgs
    };
    setBusy('');
    const matchMsg = parsed.matchedAnswerKeyCount > 0 ? `，並自動從解答頁配對 ${parsed.matchedAnswerKeyCount} 題答案！` : '';
    showToast(drafts.length ? `已本機辨識出 ${drafts.length} 題${matchMsg}` : '已讀取文字，可檢視原文或手動加題');
    navigate('scan');
  } catch (err) {
    setBusy('');
    showToast(`辨識失敗：${err.message}`);
  }
}

async function scanAnswerSheetImages(files) {
  if (!files || !files.length || !state.scan.drafts.length) return;
  try {
    setBusy('正在辨識解答頁並自動配對題號...');
    const canvases = [];
    for (const f of Array.from(files)) {
      canvases.push(await fileToResizedCanvas(f, 2048));
    }
    let answerMap;
    if (isAiActive(state.aiSettings)) {
      const b64s = canvases.map((c) => c.toDataURL('image/jpeg', 0.88).split(',')[1]);
      answerMap = await extractAnswerKeyWithAi(state.aiSettings, b64s);
    } else {
      const texts = await runLocalBrowserOcr(canvases, (m) => setBusy(m));
      answerMap = extractAnswerKeyEntries(texts.join('\n'));
    }
    setBusy('');
    if (!answerMap.size) {
      showToast('未在解答頁偵測到題號與答案，可改用「批次貼解答」。');
      return;
    }
    const { drafts, matched } = mergeAnswerKeyIntoDrafts(state.scan.drafts, answerMap);
    state.scan.drafts = drafts;
    showToast(`✅ 已從解答頁自動配對 ${matched} 題原卷答案！`);
    render();
  } catch (err) {
    setBusy('');
    showToast(`掃描解答頁失敗：${err.message}`);
  }
}

// ---- Render Dispatcher ----
function render() {
  updateTopbarAndNav();
  const main = $('#app-main');
  switch (state.view) {
    case 'home': renderHome(main); break;
    case 'scan': renderScan(main); break;
    case 'exams': renderExams(main); break;
    case 'examDetail': renderExamDetail(main); break;
    case 'takeExam': renderTakeExam(main); break;
    case 'result': renderResult(main); break;
    case 'wrong': renderWrongBook(main); break;
    case 'settings': renderSettings(main); break;
  }
}

// ---- 1. HOME ----
function renderHome(el) {
  const unmastered = state.wrongRecords.filter((w) => !w.mastered).length;
  el.innerHTML = `
    <div class="hero">
      <div class="row-between">
        <h1>手機刷題不求人</h1>
        <span style="background:rgba(255,255,255,0.2);padding:4px 10px;border-radius:99px;font-size:12px;font-weight:700;">網頁 / iOS PWA 版</span>
      </div>
      <p>拍考卷 → 做模擬考自動批改 → 錯題編成新考卷，iPhone／iPad／電腦免安裝直接用！</p>
      <div class="stat-grid">
        <div class="stat-box"><strong>${bankQuestions(state.exams, state.questions).length} 題</strong><span>題庫題數</span></div>
        <div class="stat-box"><strong>${state.attempts.length} 次</strong><span>已考次數</span></div>
        <div class="stat-box"><strong>${unmastered} 題</strong><span>待複習錯題</span></div>
      </div>
    </div>

    <div class="card ${isCloudAi(state.aiSettings) ? 'warn' : 'safe'}">
      <div style="font-weight:800;font-size:14px;color:${isCloudAi(state.aiSettings) ? '#b45309' : '#059669'};">
        ${isCloudAi(state.aiSettings) ? '⚠️ 目前已啟用雲端 AI 模式（機敏題庫請注意）' : '🔒 純本機儲存安全模式（零後端、零雲端上傳）'}
      </div>
      <div class="small" style="color:var(--text);">
        ${isCloudAi(state.aiSettings)
          ? '題庫僅存在您的瀏覽器本機，但呼叫雲端 AI 辨識／出題時會將該次題目傳送至外部 AI 伺服器；<strong>機敏／內部題庫請至設定切回「純本機離線安全模式」</strong>。'
          : '所有題庫、照片與紀錄 100% 儲存在您裝置的瀏覽器本機（IndexedDB），不經過任何伺服器；iPhone Safari 可點「分享 → 加入主畫面」當 App 使用。'}
      </div>
    </div>

    ${!bankExams(state.exams).length ? `
      <div class="card safe">
        <div style="font-weight:800;font-size:16px;">🎓 第一次使用？先試試範例考卷！</div>
        <div class="muted">一鍵載入包含是非、單選、多選、填充、問答五大題型的範例考卷，馬上體驗自動批改與錯題組卷。</div>
        <button class="btn green" id="btn-sample">▶ 載入範例考卷並立即試考</button>
      </div>
    ` : ''}

    <div class="sec-title">快速開始（三步驟）</div>

    <div class="step-card" id="go-scan">
      <div class="step-icon" style="background:var(--brand-light);color:var(--brand);">📷</div>
      <div style="flex:1;">
        <div class="small" style="color:var(--brand);font-weight:800;">步驟 1</div>
        <div style="font-weight:800;font-size:16px;">拍照或匯入考卷</div>
        <div class="muted">支援拍照／多張圖片（自動配對解答頁）、PDF、Word (.docx)、TXT 與貼上文字</div>
      </div>
      <div>›</div>
    </div>

    <div class="step-card" id="go-exams">
      <div class="step-icon" style="background:var(--purple-bg);color:var(--purple);">📝</div>
      <div style="flex:1;">
        <div class="small" style="color:var(--purple);font-weight:800;">步驟 2</div>
        <div style="font-weight:800;font-size:16px;">題庫加題、模擬考 & 自動批改</div>
        <div class="muted">支援自動跳題、多選題批改、查看單題裁切原圖與即時更正題庫重算分數</div>
      </div>
      <div>›</div>
    </div>

    <div class="step-card" id="go-wrong">
      <div class="step-icon" style="background:var(--red-bg);color:var(--red);">🎯</div>
      <div style="flex:1;">
        <div class="small" style="color:var(--red);font-weight:800;">步驟 3</div>
        <div style="font-weight:800;font-size:16px;">錯題複習 & 錯題組新卷</div>
        <div class="muted">${unmastered > 0 ? `目前有 ${unmastered} 題待複習！可翻卡背題，或自動把近幾次錯題編成新考卷` : '自動收錄答錯題目，支援翻卡背題與一鍵將近幾次錯題編成新考卷'}</div>
      </div>
      <div>›</div>
    </div>

    ${state.attempts.length > 0 ? `
      <div class="row-between" style="margin-top:4px;">
        <div class="sec-title">最近測驗成績</div>
        <button class="btn outline sm" id="go-wrong-quick">近幾次錯題組卷</button>
      </div>
      ${state.attempts.slice(0, 3).map((a) => `
        <div class="card clickable attempt-row" data-id="${a.id}">
          <div class="row">
            <div style="width:52px;height:52px;border-radius:12px;display:flex;align-items:center;justify-content:center;font-weight:800;background:${a.percentage >= 80 ? 'var(--green-bg)' : a.percentage >= 60 ? 'var(--brand-light)' : 'var(--red-bg)'};color:${a.percentage >= 80 ? 'var(--green)' : a.percentage >= 60 ? 'var(--brand)' : 'var(--red)'};">
              ${a.percentage}分
            </div>
            <div style="flex:1;">
              <div style="font-weight:700;">${esc(a.examTitle)}</div>
              <div class="muted">答對 ${a.correctCount}/${a.totalQuestions} 題 · ${fmtTime(a.finishedAt)}</div>
            </div>
            <div>›</div>
          </div>
        </div>
      `).join('')}
    ` : ''}
  `;

  $('#btn-sample')?.addEventListener('click', async () => {
    const id = await LocalDB.createSampleExam();
    await refreshData();
    showToast('已載入範例考卷（含五大題型）');
    startExam(id);
  });
  $('#go-scan').onclick = () => navigate('scan');
  $('#go-exams').onclick = () => navigate('exams');
  $('#go-wrong').onclick = () => navigate('wrong');
  $('#go-wrong-quick')?.addEventListener('click', () => navigate('wrong'));
  el.querySelectorAll('.attempt-row').forEach((row) => {
    row.onclick = () => openAttemptResult(Number(row.dataset.id));
  });
}

// ---- 2. SCAN / IMPORT ----
function renderScan(el) {
  const s = state.scan;
  const hasResults = s.drafts.length > 0 || s.rawText.trim().length > 0;
  const cloudOn = isCloudAi(state.aiSettings);

  if (!hasResults) {
    el.innerHTML = `
      ${s.targetAppendExamId ? `
        <div class="card blue">
          <div class="row-between">
            <strong style="color:var(--brand);font-size:13px;">📌 本次加題將併入：「${esc(s.targetAppendExamTitle)}」</strong>
            <button class="btn outline sm" id="btn-cancel-append">改建新卷</button>
          </div>
        </div>
      ` : ''}

      <h2 class="page-title">${s.targetAppendExamId ? '加題到現有題庫' : '匯入考卷'}</h2>

      <div class="card ${cloudOn ? 'warn' : 'safe'}">
        <div class="small" style="font-weight:700;color:${cloudOn ? '#92400e' : '#065f46'};">
          ${cloudOn
            ? '⚠️ 提醒：目前已啟用雲端 AI，匯入之考卷圖片與文字將傳送至外部 AI 伺服器處理！若為機敏／內部題庫，請先點右上角設定切回「純本機離線安全模式」。'
            : '🔒 純本機離線安全模式：Word (.docx)、TXT、貼字與瀏覽器 OCR 辨識皆 100% 在本機執行，資料絕不上傳任何外部伺服器。'}
        </div>
      </div>

      <input type="file" id="inp-camera" accept="image/*" capture="environment" style="display:none;" />
      <input type="file" id="inp-gallery" accept="image/*" multiple style="display:none;" />
      <input type="file" id="inp-doc" accept=".pdf,.docx,.txt,image/*" multiple style="display:none;" />

      <div class="grid-2">
        <div class="import-tile" id="tile-camera">
          <div class="tile-ic" style="background:var(--brand-light);color:var(--brand);">📷</div>
          <strong>相機拍照</strong>
          <span class="muted small">直接拍實體考卷</span>
        </div>
        <div class="import-tile" id="tile-gallery">
          <div class="tile-ic" style="background:var(--green-bg);color:var(--green);">🖼️</div>
          <strong>選取多張圖片</strong>
          <span class="muted small">題目＋解答圖自動配對</span>
        </div>
        <div class="import-tile" id="tile-doc">
          <div class="tile-ic" style="background:var(--amber-bg);color:var(--amber);">📄</div>
          <strong>選取文件</strong>
          <span class="muted small">PDF / Word / TXT</span>
        </div>
        <div class="import-tile" id="tile-paste">
          <div class="tile-ic" style="background:var(--purple-bg);color:var(--purple);">📝</div>
          <strong>貼上文字</strong>
          <span class="muted small">100% 本機秒速分題</span>
        </div>
      </div>

      ${isAiActive(state.aiSettings) ? `
        <div class="card">
          <div class="row-between">
            <div style="flex:1;">
              <div style="font-weight:700;font-size:14px;">原卷無答案時，允許 AI 試填參考答案</div>
              <div class="muted small">專業證照或國考建議維持關閉，改用辨識後「批次貼解答」或「掃描解答頁」。</div>
            </div>
            <input type="checkbox" id="chk-ai-infer" ${s.allowAiInfer ? 'checked' : ''} style="width:22px;height:22px;" />
          </div>
        </div>
      ` : ''}

      <div class="card">
        <div style="font-weight:700;font-size:15px;">小撇步</div>
        <div class="muted">1. 若題目頁與解答頁分開在不同張圖，用「選取多張圖片」一次全選，系統會自動依題號配對答案！</div>
        <div class="muted">2. 處理機敏題庫時，建議在本機安全模式下匯入 Word（.docx）、TXT 或貼上文字。</div>
      </div>
    `;

    $('#btn-cancel-append')?.addEventListener('click', () => {
      state.scan.targetAppendExamId = null;
      state.scan.targetAppendExamTitle = '';
      render();
    });
    $('#tile-camera').onclick = () => $('#inp-camera').click();
    $('#tile-gallery').onclick = () => $('#inp-gallery').click();
    $('#tile-doc').onclick = () => $('#inp-doc').click();
    $('#inp-camera').onchange = (e) => processImportedFiles(e.target.files);
    $('#inp-gallery').onchange = (e) => processImportedFiles(e.target.files);
    $('#inp-doc').onchange = (e) => processImportedFiles(e.target.files);
    $('#chk-ai-infer')?.addEventListener('change', (e) => { state.scan.allowAiInfer = e.target.checked; });
    $('#tile-paste').onclick = () => openPasteExamModal();
    return;
  }

  // Review & Edit parsed questions
  const banks = bankExams(state.exams);
  const directTarget = state.exams.find(ex => ex.id === s.targetAppendExamId && !isBank(ex.sourceType));
  el.innerHTML = `
    <div class="row-between">
      <div>
        <h2 class="page-title">檢查辨識結果</h2>
        <div class="muted">共 ${s.drafts.length} 題（點卡片可修改文字、選項或答案）</div>
      </div>
      <button class="btn outline sm" id="btn-reset-scan">重新匯入</button>
    </div>

    <div class="card">
      ${banks.length || directTarget ? `
        <div class="field-label">儲存方式</div>
        <div class="row-wrap">
          <button class="chip ${!s.targetAppendExamId ? 'active' : ''}" id="mode-new">建立新考卷</button>
          <button class="chip ${s.targetAppendExamId ? 'active' : ''}" id="mode-append">${directTarget ? '加入指定練習卷' : '加入現有題庫'}</button>
        </div>
      ` : ''}

      ${directTarget ? `
        <div class="muted small">加入練習卷「${esc(directTarget.title)}」，不計入原始題庫。</div>
      ` : s.targetAppendExamId ? `
        <label for="append-source" class="field-label">選擇要加入的原始題庫</label>
        <select id="append-source">
          ${banks.map(ex => `<option value="${ex.id}" ${s.targetAppendExamId === ex.id ? 'selected' : ''}>${esc(ex.title)} · ${esc(ex.subject)} · ${fmtTime(ex.createdAt)}</option>`).join('')}
        </select>
      ` : `
        <div>
          <label class="field-label">考卷名稱</label>
          <input type="text" id="inp-scan-title" value="${esc(s.title)}" />
        </div>
        <div>
          <label class="field-label">科目分類</label>
          <input type="text" id="inp-scan-subject" value="${esc(s.subject)}" />
        </div>
      `}

      <input type="file" id="inp-ans-sheet" accept="image/*" multiple style="display:none;" />
      <div class="row-wrap">
        <button class="btn outline sm" id="btn-manual-draft">＋ 手動加題</button>
        <button class="btn outline sm" id="btn-scan-ans">🖼️ 選圖掃解答頁</button>
        <button class="btn outline sm" id="btn-batch-ans">📋 貼上解答</button>
        ${s.rawText ? `<button class="btn outline sm" id="btn-view-raw">看原文</button>` : ''}
      </div>
    </div>

    ${s.drafts.map((d, idx) => {
      const tag = !d.correctAnswer
        ? `<span style="color:var(--amber);">未附答案（點卡片填入）</span>`
        : d.answerSource === 'AI_INFERRED'
          ? `<span style="color:var(--amber);">⚠️ AI 推論參考（專業題請核對）</span>`
          : `<span style="color:var(--green);">✓ 原卷／已確認答案</span>`;
      return `
        <div class="card clickable draft-card" data-idx="${idx}">
          <div class="row-between">
            <div class="row">
              <strong style="color:var(--brand);">第 ${idx + 1} 題</strong>
              <span class="badge ${d.type}">${QUESTION_TYPES[d.type]?.label || d.type}</span>
            </div>
            <button class="icon-btn del-draft" data-idx="${idx}" title="刪除" style="color:var(--red);">🗑</button>
          </div>
          <div style="white-space:pre-wrap;">${esc(d.prompt)}</div>
          ${QUESTION_TYPES[d.type]?.hasOptions && d.options?.length ? `
            <div class="muted">${d.options.map((o, oi) => `(${String.fromCharCode(65 + oi)}) ${esc(o)}`).join('<br/>')}</div>
          ` : ''}
          <div class="small" style="font-weight:700;">答案：${esc(d.correctAnswer || '尚未設定')}　[${tag}]</div>
        </div>
      `;
    }).join('')}

    <button class="btn full" id="btn-save-scan" ${s.drafts.length === 0 ? 'disabled' : ''}>
      ✔ ${s.targetAppendExamId ? `加入至「${esc(s.targetAppendExamTitle)}」（+${s.drafts.length} 題）` : `儲存成新考卷（共 ${s.drafts.length} 題）`}
    </button>
  `;

  $('#btn-reset-scan').onclick = () => {
    state.scan = { ...state.scan, drafts: [], rawText: '', title: '', sourceImages: [] };
    render();
  };
  $('#mode-new')?.addEventListener('click', () => {
    state.scan.targetAppendExamId = null;
    state.scan.targetAppendExamTitle = '';
    render();
  });
  function setAppendSource(exam) {
    if (!exam) return;
    state.scan.targetAppendExamId = exam.id;
    state.scan.targetAppendExamTitle = exam.title;
    render();
  }
  $('#mode-append')?.addEventListener('click', () => {
    if (!s.targetAppendExamId) setAppendSource(banks[0]);
  });
  $('#append-source')?.addEventListener('change', e => {
    setAppendSource(banks.find(ex => ex.id === Number(e.target.value)));
  });
  $('#inp-scan-title')?.addEventListener('input', (e) => { state.scan.title = e.target.value; });
  $('#inp-scan-subject')?.addEventListener('input', (e) => { state.scan.subject = e.target.value; });
  $('#btn-manual-draft').onclick = () => openQuestionEditModal(null, (draft) => {
    state.scan.drafts.push({ ...draft, sourceImages: state.scan.sourceImages, sourceRawText: state.scan.rawText });
    render();
  });
  $('#btn-scan-ans').onclick = () => $('#inp-ans-sheet').click();
  $('#inp-ans-sheet').onchange = (e) => scanAnswerSheetImages(e.target.files);
  $('#btn-batch-ans').onclick = () => openBatchAnswerModal();
  $('#btn-view-raw')?.addEventListener('click', () => {
    openModal(`
      <h3 style="margin:0;">辨識原始文字</h3>
      <textarea rows="12" readonly>${esc(s.rawText)}</textarea>
      <button class="btn outline" id="m-close">關閉</button>
    `, (box) => { $('#m-close', box).onclick = closeModal; });
  });

  el.querySelectorAll('.draft-card').forEach((card) => {
    card.onclick = (e) => {
      if (e.target.closest('.del-draft')) return;
      const idx = Number(card.dataset.idx);
      openQuestionEditModal(state.scan.drafts[idx], (updated) => {
        state.scan.drafts[idx] = { ...state.scan.drafts[idx], ...updated, answerSource: updated.correctAnswer ? 'ORIGINAL' : 'NONE' };
        render();
      });
    };
  });
  el.querySelectorAll('.del-draft').forEach((btn) => {
    btn.onclick = (e) => {
      e.stopPropagation();
      state.scan.drafts.splice(Number(btn.dataset.idx), 1);
      render();
    };
  });

  $('#btn-save-scan').onclick = async () => {
    const targetId = state.scan.targetAppendExamId;
    const targetTitle = state.scan.targetAppendExamTitle;
    if (targetId) {
      const added = await LocalDB.appendDraftsToExam(targetId, state.scan.drafts);
      state.scan = { ...state.scan, drafts: [], rawText: '', title: '', targetAppendExamId: null, targetAppendExamTitle: '', sourceImages: [] };
      await refreshData();
      showToast(`已成功將 ${added} 題加入「${targetTitle}」！`);
      state.managingExamId = targetId;
      navigate('examDetail');
    } else {
      await LocalDB.saveExamWithDrafts({
        title: state.scan.title || '匯入考卷',
        subject: state.scan.subject || '一般科目',
        sourceType: 'SCANNED',
        drafts: state.scan.drafts
      });
      const cnt = state.scan.drafts.length;
      state.scan = { ...state.scan, drafts: [], rawText: '', title: '', sourceImages: [] };
      await refreshData();
      showToast(`考卷已儲存成功（共 ${cnt} 題）！`);
      state.examListTab = 'exams';
      navigate('exams');
    }
  };
}

function openPasteExamModal() {
  openModal(`
    <h3 style="margin:0;">貼上考卷文字（純本機解析）</h3>
    <div class="muted small">支援是非、單選、多選、填充、問答與卷末解答區：</div>
    <textarea id="paste-ta" rows="10" placeholder="範例：\n一、是非題\n1. (O) 地球是圓的。\n二、單選題\n2. 台灣最高峰是？\n(A) 雪山 (B) 玉山 (C) 阿里山\n答案：B"></textarea>
    <div class="row-between">
      <button class="btn outline" id="m-cancel">取消</button>
      <button class="btn" id="m-go">開始辨識</button>
    </div>
  `, (box) => {
    $('#m-cancel', box).onclick = closeModal;
    $('#m-go', box).onclick = () => {
      const txt = $('#paste-ta', box).value.trim();
      if (!txt) return showToast('請先貼上文字');
      closeModal();
      processCanvasesAndText('貼上文字考卷', [], txt);
    };
  });
}

function openBatchAnswerModal() {
  openModal(`
    <h3 style="margin:0;">批次貼上官方標準解答</h3>
    <div class="muted small">支援格式：1.A 2.AC 3.O 4.X，或直接依序貼 A AC O X（多選題自動升級）</div>
    <textarea id="ans-ta" rows="5" placeholder="例如：1.A 2.C 3.A,C,D 4.O 5.X"></textarea>
    <div class="row-between">
      <button class="btn outline" id="m-cancel">取消</button>
      <button class="btn green" id="m-apply">一鍵套用解答</button>
    </div>
  `, (box) => {
    $('#m-cancel', box).onclick = closeModal;
    $('#m-apply', box).onclick = () => {
      const map = parseBatchOfficialAnswers($('#ans-ta', box).value, state.scan.drafts.length);
      if (!map.size) return showToast('未能辨識解答格式');
      const { drafts, matched } = mergeAnswerKeyIntoDrafts(state.scan.drafts, map);
      state.scan.drafts = drafts;
      closeModal();
      showToast(`已套用 ${matched} 題官方標準答案！`);
      render();
    };
  });
}

// ---- 3. EXAM LIST ----
function renderExams(el) {
  const banks = bankExams(state.exams);
  const practice = state.exams.filter(ex => !isBank(ex.sourceType));
  const visibleExams = state.examListTab === 'practice' ? practice : banks;
  const countMap = new Map();
  for (const q of state.questions) countMap.set(q.examId, (countMap.get(q.examId) || 0) + 1);

  el.innerHTML = `
    <h2 class="page-title">考卷與模擬考</h2>

    <div class="card purple">
      <div class="row-between">
        <div style="flex:1;">
          <div style="font-weight:800;font-size:17px;color:var(--purple);">✨ 一鍵生成模擬考</div>
          <div class="muted">從現有題庫抽題、打亂題序與選項（單選與多選皆自動重新對應答案）</div>
        </div>
        <button class="btn" id="btn-gen-mock">✨ 出題</button>
      </div>
    </div>

    <div class="row-wrap">
      <button class="chip ${state.examListTab === 'exams' ? 'active' : ''}" id="tab-exams">原始題庫 (${banks.length})</button>
      <button class="chip ${state.examListTab === 'practice' ? 'active' : ''}" id="tab-practice">練習卷 (${practice.length})</button>
      <button class="chip ${state.examListTab === 'history' ? 'active' : ''}" id="tab-history">測驗紀錄 (${state.attempts.length})</button>
    </div>

    ${state.examListTab !== 'history' ? (
      !visibleExams.length && state.examListTab === 'practice' ? `
        <div class="card" style="text-align:center;padding:28px;">
          <strong>還沒有練習卷</strong>
          <div class="muted">模擬考卷和錯題重組卷會保存在這裡，隨時可以重考。</div>
        </div>
      ` : !visibleExams.length ? `
        <div class="card" style="text-align:center;padding:28px;">
          <div style="font-size:36px;">📝</div>
          <strong>還沒有原始題庫</strong>
          <div class="muted">前往匯入考卷，或回首頁載入範例考卷馬上試試看！</div>
          <button class="btn" id="btn-go-scan-empty" style="margin:8px auto 0;">前往匯入考卷</button>
        </div>
      ` : visibleExams.map((ex) => `
        <div class="card clickable exam-card" data-id="${ex.id}">
          <div class="row-between">
            <div class="row">
              <span class="badge ${ex.sourceType}">${{ SCANNED: '匯入考卷', MOCK: '模擬考卷', WRONG_REVIEW: '錯題新卷', SAMPLE: '範例考卷' }[ex.sourceType] || '考卷'}</span>
              <span class="muted small">${esc(ex.subject)} · 共 ${countMap.get(ex.id) || 0} 題</span>
            </div>
            <div class="row">
              <button class="icon-btn btn-pdf" data-id="${ex.id}" title="列印 / 匯出 PDF" style="color:var(--brand);">🖨</button>
              <button class="icon-btn btn-del-exam" data-id="${ex.id}" title="刪除" style="color:var(--red);">🗑</button>
            </div>
          </div>
          <div style="font-weight:800;font-size:16px;">${esc(ex.title)}</div>
          <div class="muted small">建立於 ${fmtTime(ex.createdAt)} · 點此管理或繼續加題</div>
          <div class="grid-2">
            <button class="btn outline sm btn-manage" data-id="${ex.id}">＋ 管理 / 加題</button>
            <button class="btn sm btn-start" data-id="${ex.id}">▶ 開始作答</button>
          </div>
        </div>
      `).join('')
    ) : (
      state.attempts.length === 0 ? `
        <div class="card" style="text-align:center;padding:28px;">
          <strong>還沒有測驗紀錄</strong>
          <div class="muted">完成一次模擬考並交卷後，成績與檢討會出現在這裡。</div>
        </div>
      ` : state.attempts.map((a) => `
        <div class="card clickable attempt-card" data-id="${a.id}">
          <div class="row-between">
            <div>
              <div style="font-weight:700;">${esc(a.examTitle)}</div>
              <div class="muted small">答對 ${a.correctCount}/${a.totalQuestions} 題 · ${fmtTime(a.finishedAt)}</div>
            </div>
            <strong style="font-size:20px;color:${a.percentage >= 60 ? 'var(--brand)' : 'var(--red)'};">${a.percentage} 分</strong>
          </div>
        </div>
      `).join('')
    )}
  `;

  $('#btn-gen-mock').onclick = () => openGenerateMockModal();
  $('#tab-exams').onclick = () => { state.examListTab = 'exams'; render(); };
  $('#tab-practice').onclick = () => { state.examListTab = 'practice'; render(); };
  $('#tab-history').onclick = () => { state.examListTab = 'history'; render(); };
  $('#btn-go-scan-empty')?.addEventListener('click', () => navigate('scan'));

  el.querySelectorAll('.exam-card').forEach((c) => {
    c.onclick = (e) => {
      if (e.target.closest('button')) return;
      state.managingExamId = Number(c.dataset.id);
      state.detailTypeFilter = null;
      navigate('examDetail');
    };
  });
  el.querySelectorAll('.btn-manage').forEach((b) => {
    b.onclick = () => {
      state.managingExamId = Number(b.dataset.id);
      state.detailTypeFilter = null;
      navigate('examDetail');
    };
  });
  el.querySelectorAll('.btn-start').forEach((b) => {
    b.onclick = () => startExam(Number(b.dataset.id));
  });
  el.querySelectorAll('.btn-pdf').forEach((b) => {
    b.onclick = () => openPrintPdfModal(Number(b.dataset.id));
  });
  el.querySelectorAll('.btn-del-exam').forEach((b) => {
    b.onclick = async () => {
      const id = Number(b.dataset.id);
      if (confirm('確定要刪除這份考卷嗎？（已收錄進錯題本的題目仍會保留）')) {
        await LocalDB.deleteExam(id);
        await refreshData();
        showToast('已刪除考卷');
        render();
      }
    };
  });
  el.querySelectorAll('.attempt-card').forEach((c) => {
    c.onclick = () => openAttemptResult(Number(c.dataset.id));
  });
}

function openGenerateMockModal() {
  const banks = bankExams(state.exams);
  const bank = bankQuestions(banks, state.questions);
  if (!bank.length) return showToast('原始題庫是空的，請先匯入考卷或載入範例考卷！');
  const counts = new Map();
  for (const q of bank) counts.set(q.examId, (counts.get(q.examId) || 0) + 1);
  const existingTypes = new Set(bank.map((q) => q.type));
  const aiOn = isAiActive(state.aiSettings);
  let selectedSource = 'ALL';
  let selectedTypes = new Set(existingTypes.size ? existingTypes : Object.keys(QUESTION_TYPES));
  let timeLimit = 15;

  openModal(`
    <h3 style="margin:0;">生成模擬考卷</h3>
    <div>
      <label class="field-label">模擬考名稱</label>
      <input type="text" id="mock-title" value="模擬考卷" />
    </div>
    <div>
      <label class="field-label" for="mock-source">出題來源</label>
      <select id="mock-source">
        <option value="ALL">全部題庫（共 ${bank.length} 題，不含模擬卷與錯題卷）</option>
        ${banks.map(e => `<option value="${e.id}">${esc(e.title)} · ${counts.get(e.id) || 0} 題 · ${esc(e.subject)} · ${fmtTime(e.createdAt)}</option>`).join('')}
      </select>
      <div class="muted small" id="mock-source-info"></div>
    </div>
    <div>
      <label class="field-label">包含題型</label>
      <div class="row-wrap" id="mock-types">
        ${Object.entries(QUESTION_TYPES).map(([k, v]) => `
          <button type="button" class="chip ${selectedTypes.has(k) ? 'active' : ''}" data-t="${k}">${v.label}</button>
        `).join('')}
      </div>
    </div>
    <div>
      <label class="field-label">題數：<span id="mock-cnt-lbl"></span> 題</label>
      <input type="range" id="mock-cnt" min="1" style="width:100%;" />
    </div>
    <div class="row-between">
      <div><strong>打亂題目與選項順序</strong><div class="muted small">避免背位置，單選多選皆自動重配答案</div></div>
      <input type="checkbox" id="mock-shuffle" checked style="width:20px;height:20px;" />
    </div>
    <div class="row-between">
      <div style="flex:1;">
        <strong>AI 生成全新類似題</strong>
        <div class="small" style="color:${aiOn ? '#b45309' : 'var(--muted)'};">
          ${aiOn ? '⚠️ 會將參考題目傳送至外部 AI，機敏題庫請勿開啟！' : '需先於設定啟用 AI（機敏題庫請維持關閉）'}
        </div>
      </div>
      <input type="checkbox" id="mock-ai" ${aiOn ? '' : 'disabled'} style="width:20px;height:20px;" />
    </div>
    <div class="row-between">
      <button class="btn outline" id="m-cancel">取消</button>
      <button class="btn" id="m-go">生成並開考</button>
    </div>
  `, (box) => {
    $('#m-cancel', box).onclick = closeModal;
    function updateSource() {
      selectedSource = $('#mock-source', box).value;
      const source = selectedSource === 'ALL' ? bank : bank.filter(q => q.examId === Number(selectedSource));
      const selected = banks.find(ex => ex.id === Number(selectedSource));
      $('#mock-source-info', box).textContent = selected
        ? `${selected.title} · 共 ${source.length} 題`
        : '舊模擬卷和錯題卷可到「練習卷」重考。';
      selectedTypes = new Set(source.map(q => q.type));
      box.querySelectorAll('#mock-types .chip').forEach(c => c.classList.toggle('active', selectedTypes.has(c.dataset.t)));
      const slider = $('#mock-cnt', box);
      slider.max = Math.min(50, Math.max(20, source.length));
      slider.value = Math.max(1, Math.min(10, source.length));
      slider.disabled = !source.length;
      $('#mock-cnt-lbl', box).textContent = source.length ? slider.value : '0';
      $('#m-go', box).disabled = !source.length;
    }
    $('#mock-source', box).onchange = updateSource;
    updateSource();
    $('#mock-cnt', box).oninput = (e) => { $('#mock-cnt-lbl', box).textContent = e.target.value; };
    box.querySelectorAll('#mock-types .chip').forEach((c) => {
      c.onclick = () => {
        const t = c.dataset.t;
        if (selectedTypes.has(t) && selectedTypes.size > 1) selectedTypes.delete(t);
        else selectedTypes.add(t);
        c.classList.toggle('active', selectedTypes.has(t));
      };
    });
    $('#m-go', box).onclick = async () => {
      const title = $('#mock-title', box).value.trim() || '模擬考卷';
      const cnt = Number($('#mock-cnt', box).value) || 10;
      const shuffle = $('#mock-shuffle', box).checked;
      const useAi = $('#mock-ai', box).checked && aiOn;
      closeModal();

      const sourceId = selectedSource === 'ALL' ? null : Number(selectedSource);
      const pool = bankQuestions(state.exams, state.questions, sourceId);
      if (!pool.length) return showToast('找不到可用的原始題庫，請重新選擇。');

      let drafts;
      if (useAi) {
        try {
          setBusy('正在透過 AI 生成全新模擬題...');
          drafts = await generateMockQuestionsWithAi(state.aiSettings, pool, cnt, selectedTypes);
          setBusy('');
        } catch (err) {
          setBusy('');
          showToast(`AI 出題失敗（${err.message}），改用題庫亂數組卷`);
          drafts = buildOfflineMockDrafts(pool, { targetCount: cnt, allowedTypes: selectedTypes, shuffleQuestions: shuffle, shuffleOptions: true });
        }
      } else {
        drafts = buildOfflineMockDrafts(pool, { targetCount: cnt, allowedTypes: selectedTypes, shuffleQuestions: shuffle, shuffleOptions: true });
      }
      if (!drafts.length) return showToast('所選題型中沒有可用題目');
      const newId = await LocalDB.saveExamWithDrafts({
        title, subject: '模擬測驗', sourceType: 'MOCK', drafts, timeLimitMinutes: timeLimit
      });
      await refreshData();
      showToast(`已生成「${title}」（共 ${drafts.length} 題）`);
      startExam(newId);
    };
  });
}

function openPrintPdfModal(examId) {
  openModal(`
    <h3 style="margin:0;">列印 / 另存 A4 PDF 考卷</h3>
    <div class="muted">將透過瀏覽器原生高品質 A4 版面列印或「另存為 PDF」。</div>
    <div class="grid-2">
      <button class="btn" id="p-blank">空白測驗卷</button>
      <button class="btn outline blue" id="p-ans">含答案解析版</button>
    </div>
  `, (box) => {
    const doPrint = async (includeAns) => {
      closeModal();
      const ex = await LocalDB.getExam(examId);
      const qs = await LocalDB.getQuestionsForExam(examId);
      if (!ex || !qs.length) return;
      $('#print-area').innerHTML = `
        <h2 style="margin:0 0 6px;">${esc(ex.title)} ${includeAns ? '（含參考解答）' : '（測驗卷）'}</h2>
        <div style="font-size:10pt;color:#444;border-bottom:1px solid #999;padding-bottom:8px;margin-bottom:14px;">
          科目：${esc(ex.subject)} ｜ 共 ${qs.length} 題 ｜ 姓名：____________ ｜ 得分：______
        </div>
        ${qs.map((q, i) => `
          <div class="print-q">
            <div><strong>${i + 1}. 【${QUESTION_TYPES[q.type]?.label}】</strong> ${esc(q.prompt)}</div>
            ${q.type === 'TRUE_FALSE' ? `<div style="margin:4px 0 0 18px;">(　) 正確 (O)　　(　) 錯誤 (X)</div>` : ''}
            ${q.type === 'MULTIPLE_CHOICE' ? `<div style="margin:4px 0 0 18px;">${(q.options || []).map((o, oi) => `(${String.fromCharCode(65 + oi)}) ${esc(o)}`).join('<br/>')}</div>` : ''}
            ${q.type === 'MULTI_SELECT' ? `<div style="margin:4px 0 0 18px;">${(q.options || []).map((o, oi) => `[　] (${String.fromCharCode(65 + oi)}) ${esc(o)}`).join('<br/>')}</div>` : ''}
            ${q.type === 'FILL_IN_BLANK' ? `<div style="margin:6px 0 0 18px;">作答：________________________________________</div>` : ''}
            ${q.type === 'SHORT_ANSWER' ? `<div style="margin:8px 0 0 18px;border-bottom:1px solid #ccc;height:48px;"></div>` : ''}
            ${includeAns ? `<div style="margin:6px 0 0 18px;color:#047857;font-size:10.5pt;">▶ 參考答案：${esc(q.correctAnswer || '無')}${q.explanation ? `<br/>解析：${esc(q.explanation)}` : ''}</div>` : ''}
          </div>
        `).join('')}
      `;
      window.print();
    };
    $('#p-blank', box).onclick = () => doPrint(false);
    $('#p-ans', box).onclick = () => doPrint(true);
  });
}

// ---- 4. EXAM DETAIL (Bank Manager + Continuous Add) ----
function renderExamDetail(el) {
  const exam = state.exams.find((e) => e.id === state.managingExamId);
  if (!exam) {
    el.innerHTML = `<div class="card"><p>找不到這份考卷。</p><button class="btn" id="back-ex">返回考卷列表</button></div>`;
    $('#back-ex').onclick = () => navigate('exams');
    return;
  }
  const allQs = state.questions
    .filter((q) => q.examId === exam.id)
    .sort((a, b) => (a.orderIndex - b.orderIndex) || (a.id - b.id));
  const shown = state.detailTypeFilter ? allQs.filter((q) => q.type === state.detailTypeFilter) : allQs;

  el.innerHTML = `
    <div class="row-between">
      <div class="row">
        <button class="icon-btn" id="btn-back-exams">←</button>
        <div>
          <div style="font-weight:800;font-size:18px;">${esc(exam.title)}</div>
          <div class="muted small">${esc(exam.subject)} · 目前共 ${allQs.length} 題</div>
        </div>
      </div>
      <div class="row">
        <button class="btn outline blue sm" id="btn-detail-backup" title="單獨備份此題庫（含原圖）" ${allQs.length ? '' : 'disabled'}>⬇ 備份</button>
        <button class="btn sm" id="btn-detail-start" ${allQs.length ? '' : 'disabled'}>▶ 開考</button>
      </div>
    </div>

    <div class="card blue">
      <div style="font-weight:800;color:var(--brand);">➕ 繼續加題到這份題庫</div>
      <div class="muted small">隨時用拍照、多張圖片、文件、貼字或手動單題追加進來！</div>
      <input type="file" id="d-cam" accept="image/*" capture="environment" style="display:none;" />
      <input type="file" id="d-gal" accept="image/*" multiple style="display:none;" />
      <input type="file" id="d-doc" accept=".pdf,.docx,.txt,image/*" multiple style="display:none;" />
      <div class="grid-3">
        <button class="btn outline sm" id="d-btn-cam">📷 拍照</button>
        <button class="btn outline sm" id="d-btn-gal">🖼️ 選圖</button>
        <button class="btn outline sm" id="d-btn-doc">📄 文件</button>
      </div>
      <div class="grid-2">
        <button class="btn outline sm" id="d-btn-paste">📝 貼文字加題</button>
        <button class="btn green sm" id="d-btn-manual">＋ 手動單題</button>
      </div>
    </div>

    <div class="row-wrap">
      <button class="chip ${!state.detailTypeFilter ? 'active' : ''}" data-f="">全部 (${allQs.length})</button>
      ${Object.entries(QUESTION_TYPES).map(([k, v]) => {
        const c = allQs.filter((q) => q.type === k).length;
        return c ? `<button class="chip ${state.detailTypeFilter === k ? 'active' : ''}" data-f="${k}">${v.short} (${c})</button>` : '';
      }).join('')}
    </div>

    ${shown.map((q, idx) => `
      <div class="card clickable detail-q" data-id="${q.id}">
        <div class="row-between">
          <div class="row">
            <strong style="color:var(--brand);">第 ${idx + 1} 題</strong>
            <span class="badge ${q.type}">${QUESTION_TYPES[q.type]?.label}</span>
          </div>
          <button class="icon-btn del-q" data-id="${q.id}" style="color:var(--red);">🗑</button>
        </div>
        <div style="white-space:pre-wrap;">${esc(q.prompt)}</div>
        ${QUESTION_TYPES[q.type]?.hasOptions && q.options?.length ? `
          <div class="muted">${q.options.map((o, oi) => `(${String.fromCharCode(65 + oi)}) ${esc(o)}`).join('<br/>')}</div>
        ` : ''}
        <div class="small" style="font-weight:700;color:${q.correctAnswer ? 'var(--green)' : 'var(--amber)'};">
          參考答案：${esc(q.correctAnswer || '尚未設定（點卡片填寫）')}
        </div>
      </div>
    `).join('')}
  `;

  const prepAppend = () => {
    state.scan = { ...state.scan, drafts: [], rawText: '', title: '', targetAppendExamId: exam.id, targetAppendExamTitle: exam.title };
  };

  $('#btn-back-exams').onclick = () => navigate('exams');
  $('#btn-detail-backup').onclick = async () => {
    const json = await LocalDB.exportBackupJson({ selectedExamIds: [exam.id], includeWrongRecords: false });
    const safeName = (exam.title || '題庫').replace(/[\\/:*?"<>|\s]+/g, '_').slice(0, 28);
    downloadJsonFile(json, `${safeName}_備份_${new Date().toISOString().slice(0, 10)}.json`);
    showToast(`✅ 已匯出「${exam.title}」單獨備份檔（含原始題圖）！`);
  };
  $('#btn-detail-start').onclick = () => startExam(exam.id);
  $('#d-btn-cam').onclick = () => $('#d-cam').click();
  $('#d-btn-gal').onclick = () => $('#d-gal').click();
  $('#d-btn-doc').onclick = () => $('#d-doc').click();
  $('#d-cam').onchange = (e) => { prepAppend(); processImportedFiles(e.target.files); };
  $('#d-gal').onchange = (e) => { prepAppend(); processImportedFiles(e.target.files); };
  $('#d-doc').onchange = (e) => { prepAppend(); processImportedFiles(e.target.files); };
  $('#d-btn-paste').onclick = () => { prepAppend(); openPasteExamModal(); };
  $('#d-btn-manual').onclick = () => openQuestionEditModal(null, async (draft) => {
    await LocalDB.appendDraftsToExam(exam.id, [draft]);
    await refreshData();
    showToast('已新增 1 題至題庫！');
    render();
  });

  el.querySelectorAll('.chip[data-f]').forEach((c) => {
    c.onclick = () => { state.detailTypeFilter = c.dataset.f || null; render(); };
  });
  el.querySelectorAll('.detail-q').forEach((card) => {
    card.onclick = (e) => {
      if (e.target.closest('.del-q')) return;
      const q = allQs.find((x) => x.id === Number(card.dataset.id));
      if (!q) return;
      openQuestionEditModal(q, async (updated) => {
        const message = await LocalDB.updateQuestion({ ...q, ...updated });
        await refreshData();
        showToast(message);
        render();
      });
    };
  });
  el.querySelectorAll('.del-q').forEach((btn) => {
    btn.onclick = async (e) => {
      e.stopPropagation();
      await LocalDB.deleteQuestion(Number(btn.dataset.id));
      await refreshData();
      showToast('已刪除該題');
      render();
    };
  });
}

// ---- 5. TAKE EXAM ----
async function startExam(examId) {
  const exam = await LocalDB.getExam(examId);
  const questions = await LocalDB.getQuestionsForExam(examId);
  if (!exam || !questions.length) return showToast('這份考卷沒有題目可作答');

  state.session = {
    exam,
    questions,
    index: 0,
    answers: {},
    startedAt: Date.now()
  };
  clearInterval(state.timerInterval);
  state.timerInterval = setInterval(() => {
    const tEl = $('#exam-timer');
    if (tEl && state.session) tEl.textContent = formatExamTimer();
  }, 1000);
  navigate('takeExam');
}

function formatExamTimer() {
  const s = state.session;
  if (!s) return '00:00';
  const elapsed = Math.max(0, Math.floor((Date.now() - s.startedAt) / 1000));
  const limit = (s.exam.timeLimitMinutes || 0) * 60;
  const disp = limit > 0 ? Math.max(0, limit - elapsed) : elapsed;
  return `${String(Math.floor(disp / 60)).padStart(2, '0')}:${String(disp % 60).padStart(2, '0')}`;
}

function renderTakeExam(el) {
  const s = state.session;
  if (!s) return navigate('exams');
  const total = s.questions.length;
  const idx = Math.max(0, Math.min(total - 1, s.index));
  const q = s.questions[idx];
  const ans = s.answers[q.id] || '';
  const answeredCount = Object.values(s.answers).filter((v) => v && v.trim()).length;

  el.innerHTML = `
    <div class="row-between">
      <div class="row">
        <button class="icon-btn" id="btn-exit-exam">←</button>
        <div>
          <div style="font-weight:800;font-size:15px;">${esc(s.exam.title)}</div>
          <div class="muted small">第 ${idx + 1} / ${total} 題 · 已答 ${answeredCount} 題</div>
        </div>
      </div>
      <div class="row">
        <span class="badge MULTIPLE_CHOICE" id="exam-timer">⏱ ${formatExamTimer()}</span>
        <button class="icon-btn" id="btn-jump" title="題號總覽">⊞</button>
      </div>
    </div>

    <div class="progress-bar"><div class="progress-fill" style="width:${((idx + 1) / total) * 100}%"></div></div>

    <div class="row-between">
      <span class="badge ${q.type}">${QUESTION_TYPES[q.type]?.label}</span>
      <button class="chip ${state.autoAdvance ? 'active' : ''}" id="btn-auto-adv" style="font-size:12px;">
        ⏭ 自動跳下一題：${state.autoAdvance ? '開' : '關'}
      </button>
    </div>

    <div class="card" style="padding:18px;">
      <div style="font-size:18px;font-weight:600;line-height:1.6;white-space:pre-wrap;">${esc(q.prompt)}</div>
    </div>

    ${renderAnswerInputArea(q, ans)}

    <div class="grid-2" style="margin-top:6px;">
      <button class="btn outline" id="btn-prev" ${idx === 0 ? 'disabled' : ''}>上一題</button>
      ${idx < total - 1
        ? `<button class="btn" id="btn-next">下一題</button>`
        : `<button class="btn green" id="btn-submit">✔ 交卷並批改</button>`}
    </div>
  `;

  const chooseSingleAndAdvance = (val) => {
    s.answers[q.id] = val;
    clearTimeout(state.autoAdvanceTimer);
    render();
    if (state.autoAdvance && idx < total - 1) {
      state.autoAdvanceTimer = setTimeout(() => {
        if (state.session && state.view === 'takeExam') {
          state.session.index = idx + 1;
          render();
        }
      }, 350);
    }
  };

  $('#btn-exit-exam').onclick = () => { if (confirm('確定離開本次作答？')) navigate('exams'); };
  $('#btn-auto-adv').onclick = () => {
    state.autoAdvance = !state.autoAdvance;
    localStorage.setItem(AUTO_ADVANCE_KEY, String(state.autoAdvance));
    render();
  };
  $('#btn-jump').onclick = () => openJumpModal();
  $('#btn-prev').onclick = () => { s.index = Math.max(0, idx - 1); render(); };
  $('#btn-next')?.addEventListener('click', () => { s.index = Math.min(total - 1, idx + 1); render(); });
  $('#btn-submit')?.addEventListener('click', () => submitExam());

  el.querySelectorAll('.tf-btn').forEach((b) => {
    b.onclick = () => chooseSingleAndAdvance(b.dataset.v);
  });
  el.querySelectorAll('.opt-single').forEach((c) => {
    c.onclick = () => chooseSingleAndAdvance(c.dataset.v);
  });
  el.querySelectorAll('.opt-multi').forEach((c) => {
    c.onclick = () => {
      const curSet = new Set((s.answers[q.id] || '').split(',').filter(Boolean));
      const letter = c.dataset.v;
      if (curSet.has(letter)) curSet.delete(letter); else curSet.add(letter);
      s.answers[q.id] = [...curSet].sort().join(',');
      render();
    };
  });
  $('#inp-text-ans')?.addEventListener('input', (e) => { s.answers[q.id] = e.target.value; });
}

function renderAnswerInputArea(q, ans) {
  if (q.type === 'TRUE_FALSE') {
    return `
      <div class="grid-2">
        <button class="tf-btn ${ans === 'O' ? 'sel-o' : ''}" data-v="O">⭕ 正確 (O)</button>
        <button class="tf-btn ${ans === 'X' ? 'sel-x' : ''}" data-v="X">❌ 錯誤 (X)</button>
      </div>
    `;
  }
  if (q.type === 'MULTIPLE_CHOICE') {
    return `
      <div style="display:flex;flex-direction:column;gap:10px;">
        ${(q.options || []).map((opt, i) => {
          const letter = String.fromCharCode(65 + i);
          return `
            <div class="option-card opt-single ${ans === letter ? 'selected' : ''}" data-v="${letter}">
              <div class="option-letter">${letter}</div>
              <div style="flex:1;">${esc(opt)}</div>
            </div>
          `;
        }).join('')}
      </div>
    `;
  }
  if (q.type === 'MULTI_SELECT') {
    const selSet = new Set((ans || '').split(',').filter(Boolean));
    return `
      <div class="small" style="color:var(--teal);font-weight:700;">多選題：可勾選多個選項（已選 ${selSet.size} 個，選完請按「下一題」）</div>
      <div style="display:flex;flex-direction:column;gap:10px;">
        ${(q.options || []).map((opt, i) => {
          const letter = String.fromCharCode(65 + i);
          const isSel = selSet.has(letter);
          return `
            <div class="option-card opt-multi ${isSel ? 'selected-multi' : ''}" data-v="${letter}">
              <span style="font-size:18px;">${isSel ? '☑' : '☐'}</span>
              <div class="option-letter">${letter}</div>
              <div style="flex:1;">${esc(opt)}</div>
            </div>
          `;
        }).join('')}
      </div>
    `;
  }
  if (q.type === 'FILL_IN_BLANK') {
    return `<textarea id="inp-text-ans" rows="2" placeholder="請輸入填充答案（多格請用逗號隔開，例如：100, 0）">${esc(ans)}</textarea>`;
  }
  return `<textarea id="inp-text-ans" rows="5" placeholder="請輸入您的問答重點...">${esc(ans)}</textarea>`;
}

function openJumpModal() {
  const s = state.session;
  openModal(`
    <h3 style="margin:0;">題號總覽（藍底＝已答）</h3>
    <div class="row-wrap">
      ${s.questions.map((q, i) => {
        const done = Boolean((s.answers[q.id] || '').trim());
        const cur = i === s.index;
        return `<button class="btn sm ${cur ? '' : done ? 'outline blue' : 'outline'} jump-n" data-i="${i}" style="width:44px;height:44px;">${i + 1}</button>`;
      }).join('')}
    </div>
    <div class="row-between">
      <button class="btn outline" id="m-close">關閉</button>
      <button class="btn green" id="m-sub">直接交卷</button>
    </div>
  `, (box) => {
    $('#m-close', box).onclick = closeModal;
    $('#m-sub', box).onclick = () => { closeModal(); submitExam(); };
    box.querySelectorAll('.jump-n').forEach((b) => {
      b.onclick = () => { s.index = Number(b.dataset.i); closeModal(); render(); };
    });
  });
}

async function submitExam() {
  const s = state.session;
  if (!s) return;
  const unanswered = s.questions.length - Object.values(s.answers).filter((v) => v && v.trim()).length;
  if (unanswered > 0 && !confirm(`還有 ${unanswered} 題未作答，確定直接交卷嗎？`)) return;

  setBusy('正在自動批改考卷並收錄錯題...');
  let usedAi = false;
  const results = [];
  for (const q of s.questions) {
    const uAns = (s.answers[q.id] || '').trim();
    if (q.type === 'SHORT_ANSWER' && uAns && isAiActive(state.aiSettings)) {
      try {
        results.push(await gradeShortAnswerWithAi(state.aiSettings, q, uAns));
        usedAi = true;
        continue;
      } catch { /* fallback local */ }
    }
    results.push(gradeQuestionLocally(q, uAns));
  }

  const attemptId = await LocalDB.saveGradedAttempt({
    exam: s.exam, startedAt: s.startedAt, results, usedAiGrading: usedAi
  });
  state.session = null;
  await refreshData();
  setBusy('');
  await openAttemptResult(attemptId);
}

// ---- 6. RESULT SCREEN (with Cropped Source Viewer & Correct Bank Re-Grade) ----
async function openAttemptResult(attemptId) {
  state.resultDetail = await LocalDB.getAttemptWithAnswers(attemptId);
  state.resultOnlyWrong = false;
  navigate('result');
}

function renderResult(el) {
  const d = state.resultDetail;
  if (!d) return navigate('exams');
  const a = d.attempt;
  const wrongCnt = d.answers.filter((x) => !x.isCorrect).length;
  const shown = state.resultOnlyWrong ? d.answers.filter((x) => !x.isCorrect) : d.answers;
  const scoreColor = a.percentage >= 80 ? 'var(--green)' : a.percentage >= 60 ? 'var(--brand)' : 'var(--red)';
  const scoreBg = a.percentage >= 80 ? 'var(--green-bg)' : a.percentage >= 60 ? 'var(--brand-light)' : 'var(--red-bg)';

  el.innerHTML = `
    <div class="row">
      <button class="icon-btn" id="btn-res-back">←</button>
      <h2 class="page-title">自動批改成績單</h2>
    </div>

    <div class="card" style="text-align:center;padding:20px;">
      <strong style="font-size:17px;">${esc(a.examTitle)}</strong>
      <div class="score-circle" style="background:${scoreBg};color:${scoreColor};">
        <strong>${a.percentage}</strong><span class="small">分</span>
      </div>
      <div style="font-weight:700;font-size:14px;">答對 ${a.correctCount} 題 ｜ 錯題 ${wrongCnt} 題 ｜ 共 ${a.totalQuestions} 題</div>
      <div class="grid-2" style="margin-top:6px;">
        <button class="btn outline" id="btn-retake">↻ 重考本卷</button>
        ${wrongCnt > 0 ? `<button class="btn" id="btn-res-wrong">🎯 去錯題本</button>` : `<button class="btn green" id="btn-res-home">回首頁</button>`}
      </div>
    </div>

    <div class="row">
      <button class="chip ${!state.resultOnlyWrong ? 'active' : ''}" id="f-all">全部題目 (${d.answers.length})</button>
      <button class="chip ${state.resultOnlyWrong ? 'active' : ''}" id="f-wrong">只看錯題 (${wrongCnt})</button>
    </div>

    ${shown.map((ans) => `
      <div class="card" style="border-color:${ans.isCorrect ? 'rgba(5,150,105,0.35)' : 'rgba(220,38,38,0.4)'};">
        <div class="row-between">
          <div class="row">
            <span>${ans.isCorrect ? '✅' : '❌'}</span>
            <strong>第 ${ans.questionOrder + 1} 題</strong>
            <span class="badge ${ans.questionType}">${QUESTION_TYPES[ans.questionType]?.label}</span>
          </div>
          <strong style="color:${ans.isCorrect ? 'var(--green)' : 'var(--red)'};font-size:13px;">得分 ${Math.round(ans.scoreRatio * 100)}%</strong>
        </div>
        <div style="white-space:pre-wrap;">${esc(ans.prompt)}</div>
        ${QUESTION_TYPES[ans.questionType]?.hasOptions && ans.options?.length ? `
          <div class="muted">${ans.options.map((o, oi) => `(${String.fromCharCode(65 + oi)}) ${esc(o)}`).join('<br/>')}</div>
        ` : ''}
        <div style="background:${ans.isCorrect ? 'var(--green-bg)' : 'var(--red-bg)'};padding:10px;border-radius:10px;font-size:13px;">
          <div style="font-weight:700;color:${ans.isCorrect ? 'var(--green)' : 'var(--red)'};">您的作答：${esc(ans.userAnswer || '（未作答）')}</div>
          <div style="font-weight:700;">正確答案：${esc(ans.correctAnswer || '未設定')}</div>
          ${ans.feedback ? `<div class="muted">評語：${esc(ans.feedback)}</div>` : ''}
        </div>
        ${ans.explanation ? `<div style="background:var(--brand-light);padding:10px;border-radius:10px;font-size:13px;">💡 解析：${esc(ans.explanation)}</div>` : ''}
        <div class="grid-2">
          <button class="btn outline sm btn-src" data-id="${ans.id}">🔍 查看原始題本</button>
          <button class="btn outline sm btn-fix" data-id="${ans.id}">✏️ 更正題庫</button>
        </div>
      </div>
    `).join('')}
  `;

  $('#btn-res-back').onclick = () => navigate('exams');
  $('#btn-retake').onclick = () => startExam(a.examId);
  $('#btn-res-wrong')?.addEventListener('click', () => navigate('wrong'));
  $('#btn-res-home')?.addEventListener('click', () => navigate('home'));
  $('#f-all').onclick = () => { state.resultOnlyWrong = false; render(); };
  $('#f-wrong').onclick = () => { state.resultOnlyWrong = true; render(); };

  const openCorrect = (ans) => {
    openQuestionEditModal({
      type: ans.questionType,
      prompt: ans.prompt,
      options: ans.options || [],
      correctAnswer: ans.correctAnswer,
      keywords: ans.keywords || [],
      explanation: ans.explanation || ''
    }, async (updated) => {
      const reGraded = gradeQuestionLocally({ ...updated, id: ans.questionId }, ans.userAnswer);
      state.resultDetail = await LocalDB.correctQuestionFromResult(a, ans, updated, reGraded);
      await refreshData();
      showToast(`${state.resultDetail.message}（目前 ${state.resultDetail.attempt.percentage} 分）`);
      render();
    });
  };

  el.querySelectorAll('.btn-fix').forEach((b) => {
    b.onclick = () => openCorrect(d.answers.find((x) => x.id === Number(b.dataset.id)));
  });
  el.querySelectorAll('.btn-src').forEach((b) => {
    b.onclick = () => {
      const ans = d.answers.find((x) => x.id === Number(b.dataset.id));
      openSourceViewerModal(ans, () => openCorrect(ans));
    };
  });
}

function openSourceViewerModal(ans, onCorrect) {
  const imgs = ans.sourceImages || [];
  const cropImg = imgs.find((x) => x.isCrop);
  const fullImgs = imgs.filter((x) => !x.isCrop);
  const rawText = ans.sourceRawText || '';
  let tab = cropImg ? 'crop' : fullImgs.length ? 'full' : 'text';
  let pageIdx = 0;
  let zoom = 1;

  const renderContent = () => {
    openModal(`
      <h3 style="margin:0;">第 ${ans.questionOrder + 1} 題・原始題本對照</h3>
      ${(!cropImg && !fullImgs.length && !rawText) ? `
        <div class="muted">此題沒有保存原始題本圖片或原文（例如範例題或手動新增）。透過拍照、選圖或文件匯入的題目都會自動保存！</div>
      ` : `
        <div class="row-wrap">
          ${cropImg ? `<button class="chip ${tab === 'crop' ? 'active' : ''}" id="st-crop">✂️ 本題裁切</button>` : ''}
          ${fullImgs.length ? `<button class="chip ${tab === 'full' ? 'active' : ''}" id="st-full">📄 整頁原圖 (${fullImgs.length})</button>` : ''}
          ${rawText ? `<button class="chip ${tab === 'text' ? 'active' : ''}" id="st-text">📝 原文</button>` : ''}
        </div>
        ${tab === 'text' ? `
          <textarea rows="10" readonly>${esc(rawText)}</textarea>
        ` : `
          <div class="row-between">
            ${tab === 'full' && fullImgs.length > 1 ? `
              <div class="row">
                <button class="btn outline sm" id="sp-prev" ${pageIdx === 0 ? 'disabled' : ''}>上頁</button>
                <span class="small">${pageIdx + 1}/${fullImgs.length}</span>
                <button class="btn outline sm" id="sp-next" ${pageIdx >= fullImgs.length - 1 ? 'disabled' : ''}>下頁</button>
              </div>
            ` : `<span class="muted small">${tab === 'crop' ? '已自動裁切為本題區域' : '整頁原圖'}</span>`}
            <div class="row">
              <span class="small">縮放</span>
              <input type="range" id="s-zoom" min="1" max="3" step="0.2" value="${zoom}" style="width:90px;" />
            </div>
          </div>
          <div class="source-img-wrap">
            <img id="s-img" src="${tab === 'crop' ? cropImg.dataUrl : fullImgs[pageIdx].dataUrl}" style="transform:scale(${zoom});" />
          </div>
        `}
      `}
      <div class="row-between">
        <button class="btn outline" id="m-close">關閉</button>
        <button class="btn" id="m-fix">✏️ 發現誤差？更正此題</button>
      </div>
    `, (box) => {
      $('#m-close', box).onclick = closeModal;
      $('#m-fix', box).onclick = () => { closeModal(); onCorrect(); };
      $('#st-crop', box)?.addEventListener('click', () => { tab = 'crop'; zoom = 1; renderContent(); });
      $('#st-full', box)?.addEventListener('click', () => { tab = 'full'; zoom = 1; renderContent(); });
      $('#st-text', box)?.addEventListener('click', () => { tab = 'text'; renderContent(); });
      $('#sp-prev', box)?.addEventListener('click', () => { pageIdx--; zoom = 1; renderContent(); });
      $('#sp-next', box)?.addEventListener('click', () => { pageIdx++; zoom = 1; renderContent(); });
      $('#s-zoom', box)?.addEventListener('input', (e) => {
        zoom = Number(e.target.value);
        $('#s-img', box).style.transform = `scale(${zoom})`;
      });
    });
  };
  renderContent();
}

// ---- 7. WRONG BOOK & AUTO-COMPILE RECENT WRONG EXAM ----
function renderWrongBook(el) {
  const w = state.wrong;
  const list = w.onlyUnmastered ? state.wrongRecords.filter((x) => !x.mastered) : state.wrongRecords;

  el.innerHTML = `
    <h2 class="page-title">錯題複習 & 自動組新卷</h2>
    <div class="muted">每次考試答錯的題目自動收集到這裡，隨時翻卡背題，或一鍵將近幾次錯題編成新考卷！</div>

    <div class="card danger">
      <div style="font-weight:800;font-size:16px;color:var(--red);">🎯 把「近幾次錯題」自動編成新考卷</div>
      <div class="field-label">1. 挑選最近幾次測驗：</div>
      <div class="row-wrap">
        ${[[1, '最近 1 次'], [3, '最近 3 次'], [5, '最近 5 次'], [0, '全部測驗']].map(([n, lbl]) => `
          <button class="chip ${w.recentCount === n ? 'active' : ''} w-recent" data-n="${n}">${lbl}</button>
        `).join('')}
      </div>
      <div class="field-label">2. 要收錄的題型：</div>
      <div class="row-wrap">
        ${Object.entries(QUESTION_TYPES).map(([k, v]) => `
          <button class="chip ${w.types.has(k) ? 'active' : ''} w-type" data-t="${k}">${v.label}</button>
        `).join('')}
      </div>
      <div class="row-between">
        <span class="small" style="font-weight:600;">排除已標記「已精熟」的題目</span>
        <input type="checkbox" id="w-excl" ${w.excludeMastered ? 'checked' : ''} style="width:20px;height:20px;" />
      </div>
      <input type="text" id="w-title" value="${esc(w.customTitle)}" placeholder="新考卷名稱（選填，留空自動命名）" />
      <div class="row-between">
        <strong style="color:${w.candidateCount ? 'var(--red)' : 'var(--muted)'};">符合條件：${w.candidateCount} 題</strong>
        <button class="btn red" id="btn-compile-wrong" ${w.candidateCount ? '' : 'disabled'}>生成新考卷並重考</button>
      </div>
    </div>

    <div class="row-between">
      <div class="row">
        <button class="chip ${w.mode === 'list' ? 'active' : ''}" id="wm-list">清單複習 (${list.length})</button>
        <button class="chip ${w.mode === 'flashcard' ? 'active' : ''}" id="wm-flash">🃏 翻卡背題</button>
      </div>
      <button class="chip ${!w.onlyUnmastered ? 'active' : ''}" id="wm-toggle-all">${w.onlyUnmastered ? '含已精熟' : '只看未熟'}</button>
    </div>

    ${list.length === 0 ? `
      <div class="card" style="text-align:center;padding:28px;">
        <strong>${state.wrongRecords.length === 0 ? '目前沒有錯題紀錄' : '待複習錯題都精熟了！'}</strong>
      </div>
    ` : w.mode === 'flashcard' ? (() => {
      const safeIdx = Math.min(w.flashIdx, list.length - 1);
      const rec = list[safeIdx];
      return `
        <div class="card" style="padding:18px;">
          <div class="row-between">
            <span class="badge ${rec.questionType}">${QUESTION_TYPES[rec.questionType]?.label}</span>
            <span class="muted small">第 ${safeIdx + 1}/${list.length} 張 · 曾錯 ${rec.wrongCount} 次</span>
          </div>
          <div style="font-size:17px;font-weight:700;white-space:pre-wrap;">${esc(rec.prompt)}</div>
          ${QUESTION_TYPES[rec.questionType]?.hasOptions && rec.options?.length ? `
            <div>${rec.options.map((o, oi) => `(${String.fromCharCode(65 + oi)}) ${esc(o)}`).join('<br/>')}</div>
          ` : ''}
          ${!w.flashReveal ? `<button class="btn full" id="fc-show">👁 顯示正確答案與解析</button>` : `
            <div style="background:var(--green-bg);padding:12px;border-radius:12px;">
              <div style="font-weight:800;color:var(--green);">正確答案：${esc(rec.correctAnswer)}</div>
              ${rec.lastUserAnswer ? `<div class="small" style="color:var(--red);">上次誤答：${esc(rec.lastUserAnswer)}</div>` : ''}
              ${rec.explanation ? `<div class="small" style="margin-top:4px;">💡 解析：${esc(rec.explanation)}</div>` : ''}
            </div>
            <div class="grid-2">
              <button class="btn outline" id="fc-next">還不熟，下一題</button>
              <button class="btn green" id="fc-master" data-id="${rec.id}">${rec.mastered ? '移回複習' : '✔ 記住了！'}</button>
            </div>
          `}
        </div>
      `;
    })() : list.map((rec) => `
      <div class="card">
        <div class="row-between">
          <div class="row">
            <span class="badge ${rec.questionType}">${QUESTION_TYPES[rec.questionType]?.label}</span>
            <span class="badge ${rec.mastered ? 'TRUE_FALSE' : 'WRONG_REVIEW'}">${rec.mastered ? '已精熟' : `曾錯 ${rec.wrongCount} 次`}</span>
          </div>
          <button class="icon-btn del-wr" data-id="${rec.id}" style="color:var(--muted);">🗑</button>
        </div>
        <div style="white-space:pre-wrap;font-weight:600;">${esc(rec.prompt)}</div>
        ${QUESTION_TYPES[rec.questionType]?.hasOptions && rec.options?.length ? `
          <div class="muted">${rec.options.map((o, oi) => `(${String.fromCharCode(65 + oi)}) ${esc(o)}`).join('<br/>')}</div>
        ` : ''}
        <details>
          <summary style="cursor:pointer;color:var(--brand);font-weight:700;font-size:13px;">查看正確答案與解析</summary>
          <div style="background:var(--brand-light);padding:10px;border-radius:10px;margin-top:6px;font-size:13px;">
            <div style="font-weight:800;color:var(--green);">正確答案：${esc(rec.correctAnswer)}</div>
            ${rec.lastUserAnswer ? `<div style="color:var(--red);">上次誤答：${esc(rec.lastUserAnswer)}</div>` : ''}
            ${rec.explanation ? `<div>💡 解析：${esc(rec.explanation)}</div>` : ''}
          </div>
        </details>
        <button class="btn sm ${rec.mastered ? '' : 'green'} tog-wr" data-id="${rec.id}">${rec.mastered ? '移回待複習' : '標記已精熟'}</button>
      </div>
    `).join('')}
  `;

  el.querySelectorAll('.w-recent').forEach((b) => {
    b.onclick = async () => { w.recentCount = Number(b.dataset.n); await refreshWrongCandidateCount(); render(); };
  });
  el.querySelectorAll('.w-type').forEach((b) => {
    b.onclick = async () => {
      const t = b.dataset.t;
      if (w.types.has(t) && w.types.size > 1) w.types.delete(t); else w.types.add(t);
      await refreshWrongCandidateCount();
      render();
    };
  });
  $('#w-excl').onchange = async (e) => { w.excludeMastered = e.target.checked; await refreshWrongCandidateCount(); render(); };
  $('#w-title').oninput = (e) => { w.customTitle = e.target.value; };
  $('#btn-compile-wrong').onclick = async () => {
    const drafts = await LocalDB.getRecentWrongCandidates(w.recentCount, w.types, w.excludeMastered);
    if (!drafts.length) return showToast('目前範圍沒有符合條件的錯題');
    const rangeLbl = w.recentCount <= 0 ? '全部' : `近 ${w.recentCount} 次`;
    const title = w.customTitle.trim() || `錯題新考卷（${rangeLbl}測驗）`;
    const newId = await LocalDB.saveExamWithDrafts({
      title, subject: '錯題強化', sourceType: 'WRONG_REVIEW', drafts, timeLimitMinutes: Math.min(60, Math.max(5, drafts.length * 2))
    });
    w.customTitle = '';
    await refreshData();
    showToast(`已將 ${drafts.length} 題錯題編成「${title}」！`);
    startExam(newId);
  };

  $('#wm-list').onclick = () => { w.mode = 'list'; render(); };
  $('#wm-flash').onclick = () => { w.mode = 'flashcard'; w.flashIdx = 0; w.flashReveal = false; render(); };
  $('#wm-toggle-all').onclick = () => { w.onlyUnmastered = !w.onlyUnmastered; render(); };
  $('#fc-show')?.addEventListener('click', () => { w.flashReveal = true; render(); });
  $('#fc-next')?.addEventListener('click', () => { w.flashReveal = false; w.flashIdx = (w.flashIdx + 1) % list.length; render(); });
  $('#fc-master')?.addEventListener('click', async (e) => {
    const rec = state.wrongRecords.find((x) => x.id === Number(e.target.dataset.id));
    if (rec) { await LocalDB.toggleWrongMastered(rec); w.flashReveal = false; await refreshData(); render(); }
  });
  el.querySelectorAll('.tog-wr').forEach((b) => {
    b.onclick = async () => {
      const rec = state.wrongRecords.find((x) => x.id === Number(b.dataset.id));
      if (rec) { await LocalDB.toggleWrongMastered(rec); await refreshData(); render(); }
    };
  });
  el.querySelectorAll('.del-wr').forEach((b) => {
    b.onclick = async () => { await LocalDB.deleteWrongRecord(Number(b.dataset.id)); await refreshData(); render(); };
  });
}

// ---- 8. SETTINGS (With Prominent Security Warning + Backup Export/Import) ----
function renderSettings(el) {
  const s = state.aiSettings;
  const active = isAiActive(s);

  el.innerHTML = `
    <div class="row">
      <button class="icon-btn" id="btn-set-back">←</button>
      <h2 class="page-title">設定與資安模式</h2>
    </div>

    <div class="card warn">
      <div style="font-weight:800;color:#b45309;font-size:15px;">⚠️ 資安與機敏題庫提醒（請詳閱）</div>
      <div class="small" style="line-height:1.6;">
        • <strong>本網頁版沒有後端伺服器</strong>，您的題庫與紀錄 100% 儲存在本機瀏覽器（IndexedDB）。<br/>
        • 但若您啟用<strong>雲端 AI（Google Gemini／OpenRouter／OpenAI）</strong>，辨識與出題時考卷內容會傳送至該 AI 服務商伺服器（免費版 API 資料可能依其條款用於模型改進）。<br/>
        • <strong>🔒 若題庫具機敏性或屬內部管制教材，請務必維持「純本機離線安全模式」</strong>，或僅填寫單位內網／本機 Ollama 伺服器網址！
      </div>
    </div>

    ${active ? `
      <div class="card ${isCloudAi(s) ? 'warn' : 'safe'}">
        <div style="font-weight:800;font-size:16px;">${isCloudAi(s) ? '⚠️ 已啟用雲端 AI 引擎' : '🔒 已連線本機／內網 AI 引擎'}</div>
        <div class="small">${AI_PROVIDERS[s.provider]?.label} · 模型：<strong>${esc(effectiveModel(s))}</strong></div>
        ${s.apiKey ? `<div class="muted small">金鑰：${esc(maskKey(s.apiKey))}（僅存於本機瀏覽器）</div>` : ''}
        <div class="grid-2">
          <button class="btn outline sm" id="btn-test-ai">測試連線</button>
          <button class="btn red sm" id="btn-logout-ai">切換回純本機安全模式</button>
        </div>
        <div id="ai-test-msg" class="small" style="font-weight:700;"></div>
      </div>
    ` : ''}

    <div class="card">
      <div style="font-weight:800;font-size:16px;">AI 引擎設定（選配，非機敏公開考題專用）</div>
      <div>
        <label class="field-label">1. 選擇模式</label>
        <select id="set-provider">
          ${Object.entries(AI_PROVIDERS).map(([k, v]) => `<option value="${k}" ${s.provider === k ? 'selected' : ''}>${v.label}</option>`).join('')}
        </select>
      </div>

      <div id="ai-fields" style="display:${s.provider === 'OFFLINE' ? 'none' : 'flex'};flex-direction:column;gap:10px;">
        <div style="background:var(--amber-bg);padding:12px;border-radius:12px;font-size:12px;line-height:1.6;">
          <strong>📖 如何取得 Google Gemini 金鑰（3 步驟）</strong><br/>
          ① 點下方開啟 <a href="https://aistudio.google.com/app/apikey" target="_blank" rel="noopener">Google AI Studio</a> 並登入 Google 帳號。<br/>
          ② 點「Create API key」建立金鑰，點右側「複製（Copy）」圖示（勿反白含 <code>...</code> 的遮罩字）。<br/>
          ③ 貼入下方輸入框，按「儲存並測試連線」即可！
        </div>

        <div>
          <label class="field-label">API Key（若接本機 Ollama 可留空）</label>
          <input type="password" id="set-key" value="${esc(s.apiKey)}" placeholder="例如 AQ.Ab8... 或 AIza... 或 sk-..." />
          <div id="key-val-msg" class="small" style="margin-top:4px;font-weight:600;"></div>
        </div>
        <div>
          <label class="field-label">模型名稱（留空自動用預設：${AI_PROVIDERS[s.provider]?.defaultModel || ''}）</label>
          <input type="text" id="set-model" value="${esc(s.modelName)}" placeholder="${AI_PROVIDERS[s.provider]?.defaultModel || ''}" />
        </div>
        <div>
          <label class="field-label">自訂 Base URL（連本機 Ollama 可填如 http://localhost:11434/v1）</label>
          <input type="text" id="set-url" value="${esc(s.baseUrl)}" placeholder="${AI_PROVIDERS[s.provider]?.defaultBaseUrl || ''}" />
        </div>
      </div>

      <button class="btn" id="btn-save-ai">儲存設定</button>
    </div>

    <div class="card">
      <div style="font-weight:800;font-size:16px;">本機題庫完整備份與分享（含原始題圖）</div>
      <div class="muted small">可自由勾選「單獨一份」或「多份特定題庫」匯出純本機備份檔（含所有原始考卷／單題裁切圖片），或直接匯入 Android App 匯出的 <strong>.zip 完整備份</strong>（完全不經過網路伺服器）。</div>
      <input type="file" id="inp-import-json" accept=".zip,.json,application/zip,application/json" style="display:none;" />
      <div class="grid-2">
        <button class="btn outline blue sm" id="btn-export-json">⬇ 選擇題庫匯出</button>
        <button class="btn outline sm" id="btn-import-json">⬆ 匯入備份 (.zip/.json)</button>
      </div>
      <div class="grid-2">
        <button class="btn outline sm" id="btn-add-sample">載入範例考卷</button>
        <button class="btn red sm" id="btn-clear-all">清除全部本機資料</button>
      </div>
    </div>

    <div class="muted small" style="text-align:center;">手機刷題不求人 Web PWA v1.8.2 · MIT 開源 · 純本機零後端架構<br/>本工具僅供個人學習複習，匯入考卷請遵守著作權及單位資安規範。</div>
  `;

  $('#btn-set-back').onclick = () => navigate('home');
  $('#set-provider').onchange = (e) => {
    $('#ai-fields').style.display = e.target.value === 'OFFLINE' ? 'none' : 'flex';
  };
  $('#set-key')?.addEventListener('input', (e) => {
    const v = validateApiKey(e.target.value);
    const msg = $('#key-val-msg');
    msg.textContent = e.target.value.trim() ? v.message : '';
    msg.style.color = v.valid ? 'var(--green)' : 'var(--red)';
    if (v.provider) $('#set-provider').value = v.provider;
  });

  $('#btn-save-ai').onclick = async () => {
    const next = {
      provider: $('#set-provider').value,
      apiKey: ($('#set-key')?.value || '').trim(),
      modelName: ($('#set-model')?.value || '').trim(),
      baseUrl: ($('#set-url')?.value || '').trim()
    };
    saveAiSettings(next);
    state.aiSettings = next;
    showToast(next.provider === 'OFFLINE' ? '已切換為 🔒 純本機離線安全模式' : 'AI 設定已儲存');
    render();
  };

  $('#btn-logout-ai')?.addEventListener('click', () => {
    const off = { provider: 'OFFLINE', apiKey: '', modelName: '', baseUrl: '' };
    saveAiSettings(off);
    state.aiSettings = off;
    showToast('已清除金鑰並切換回 🔒 純本機安全模式');
    render();
  });

  $('#btn-test-ai')?.addEventListener('click', async () => {
    const out = $('#ai-test-msg');
    out.textContent = '測試連線中...';
    out.style.color = 'var(--muted)';
    try {
      out.textContent = await testAiConnection(state.aiSettings);
      out.style.color = 'var(--green)';
    } catch (err) {
      out.textContent = `連線失敗：${err.message}`;
      out.style.color = 'var(--red)';
    }
  });

  $('#btn-export-json').onclick = () => openSelectiveBackupModal();
  $('#btn-import-json').onclick = () => $('#inp-import-json').click();
  $('#inp-import-json').onchange = async (e) => {
    const f = e.target.files?.[0];
    if (!f) return;
    try {
      if (f.name.toLowerCase().endsWith('.zip') || f.type.includes('zip')) {
        const res = await LocalDB.importBackupZip(await f.arrayBuffer());
        await refreshData();
        const imgNote = res.imageCount > 0 ? `（含 ${res.imageCount} 張原始題圖）` : '';
        showToast(`✅ 已成功匯入 ${res.examCount} 份題庫、共 ${res.questionCount} 題${imgNote}！`);
      } else {
        const cnt = await LocalDB.importBackupJson(await f.text());
        await refreshData();
        showToast(`✅ 已成功匯入 ${cnt} 份題庫（含原始題圖）！`);
      }
      navigate('exams');
    } catch (err) {
      showToast(`匯入失敗：${err.message}`);
    }
  };
  $('#btn-add-sample').onclick = async () => {
    await LocalDB.createSampleExam();
    await refreshData();
    showToast('已載入範例考卷');
  };
  $('#btn-clear-all').onclick = async () => {
    if (confirm('確定清除本機瀏覽器中的所有考卷、測驗紀錄與錯題本？')) {
      await LocalDB.clearAll();
      await refreshData();
      showToast('已清除全部本機資料');
      render();
    }
  };
}

// ---- Shared Question Edit Modal ----
function openQuestionEditModal(initial, onSave) {
  let type = initial?.type || 'MULTIPLE_CHOICE';
  let answer = initial?.correctAnswer || (type === 'TRUE_FALSE' ? 'O' : '');

  const buildHtml = () => {
    const opts = initial?.options || [];
    const hasOpts = QUESTION_TYPES[type].hasOptions;
    const multiSet = new Set((answer || '').split(',').filter(Boolean));
    return `
      <h3 style="margin:0;">${initial ? '編輯題目' : '手動新增題目'}</h3>
      <div>
        <label class="field-label">1. 題型</label>
        <div class="row-wrap" id="qe-types">
          ${Object.entries(QUESTION_TYPES).map(([k, v]) => `
            <button type="button" class="chip ${type === k ? 'active' : ''}" data-t="${k}">${v.label}</button>
          `).join('')}
        </div>
      </div>
      <div>
        <label class="field-label">題目內容</label>
        <textarea id="qe-prompt" rows="3">${esc(initial?.prompt || '')}</textarea>
      </div>
      <div id="qe-opts" style="display:${hasOpts ? 'flex' : 'none'};flex-direction:column;gap:6px;">
        <label class="field-label">選項內容</label>
        ${['A', 'B', 'C', 'D', 'E'].map((l, i) => `
          <input type="text" class="qe-opt" placeholder="選項 ${l}${l === 'E' ? '（選填）' : ''}" value="${esc(opts[i] || '')}" />
        `).join('')}
      </div>
      <div>
        <label class="field-label">標準答案${type === 'MULTI_SELECT' ? '（多選請用逗號隔開，如 A,C,D）' : type === 'TRUE_FALSE' ? '（填 O 或 X）' : ''}</label>
        <input type="text" id="qe-ans" value="${esc(answer)}" placeholder="${type === 'TRUE_FALSE' ? 'O 或 X' : type === 'MULTI_SELECT' ? '例如 A,C,D' : '輸入標準答案'}" />
        ${type === 'TRUE_FALSE' ? `
          <div class="row" style="margin-top:6px;">
            <button type="button" class="chip qe-quick" data-v="O">⭕ 正確 (O)</button>
            <button type="button" class="chip qe-quick" data-v="X">❌ 錯誤 (X)</button>
          </div>
        ` : hasOpts ? `
          <div class="row-wrap" style="margin-top:6px;">
            ${['A', 'B', 'C', 'D', 'E'].map((l) => `
              <button type="button" class="chip ${(type === 'MULTI_SELECT' ? multiSet.has(l) : answer === l) ? 'active' : ''} qe-quick" data-v="${l}">${l}</button>
            `).join('')}
          </div>
        ` : ''}
      </div>
      <div>
        <label class="field-label">解析說明（選填）</label>
        <textarea id="qe-exp" rows="2">${esc(initial?.explanation || '')}</textarea>
      </div>
      <div class="row-between">
        <button class="btn outline" id="m-cancel">取消</button>
        <button class="btn" id="m-save">儲存題目</button>
      </div>
    `;
  };

  const mount = () => {
    openModal(buildHtml(), (box) => {
      $('#m-cancel', box).onclick = closeModal;
      box.querySelectorAll('#qe-types .chip').forEach((c) => {
        c.onclick = () => {
          initial = {
            ...(initial || {}),
            prompt: $('#qe-prompt', box).value,
            options: Array.from(box.querySelectorAll('.qe-opt')).map((x) => x.value),
            explanation: $('#qe-exp', box).value
          };
          type = c.dataset.t;
          answer = $('#qe-ans', box).value;
          mount();
        };
      });
      box.querySelectorAll('.qe-quick').forEach((c) => {
        c.onclick = () => {
          const v = c.dataset.v;
          if (type === 'MULTI_SELECT') {
            const set = new Set(($('#qe-ans', box).value || '').toUpperCase().match(/[A-E]/g) || []);
            if (set.has(v)) set.delete(v); else set.add(v);
            answer = [...set].sort().join(',');
          } else {
            answer = v;
          }
          $('#qe-ans', box).value = answer;
          box.querySelectorAll('.qe-quick').forEach((b) => {
            const active = type === 'MULTI_SELECT' ? answer.split(',').includes(b.dataset.v) : answer === b.dataset.v;
            b.classList.toggle('active', active);
          });
        };
      });
      $('#m-save', box).onclick = () => {
        const prompt = $('#qe-prompt', box).value.trim();
        if (!prompt) return showToast('請輸入題目內容');
        const options = QUESTION_TYPES[type].hasOptions
          ? Array.from(box.querySelectorAll('.qe-opt')).map((x) => x.value.trim()).filter(Boolean)
          : [];
        const finalAns = $('#qe-ans', box).value.trim();
        const explanation = $('#qe-exp', box).value.trim();
        closeModal();
        onSave({
          tempId: initial?.tempId || (crypto.randomUUID ? crypto.randomUUID() : String(Math.random())),
          type,
          prompt,
          options,
          correctAnswer: finalAns,
          keywords: initial?.keywords || [],
          explanation
        });
      };
    });
  };
  mount();
}

function downloadJsonFile(jsonStr, filename) {
  const blob = new Blob([jsonStr], { type: 'application/json' });
  const a = document.createElement('a');
  a.href = URL.createObjectURL(blob);
  a.download = filename;
  a.click();
  setTimeout(() => URL.revokeObjectURL(a.href), 5000);
}

function openSelectiveBackupModal() {
  if (!state.exams.length && !state.wrongRecords.length) {
    return showToast('目前題庫是空的，沒有可備份的資料喔！');
  }
  const ordered = [...bankExams(state.exams), ...state.exams.filter(ex => !isBank(ex.sourceType))];
  const selected = new Set(ordered.map((e) => e.id));
  let includeWrongs = state.wrongRecords.length > 0;
  const countMap = new Map();
  const imgMap = new Map();
  for (const q of state.questions) {
    countMap.set(q.examId, (countMap.get(q.examId) || 0) + 1);
    if (!imgMap.has(q.examId)) imgMap.set(q.examId, new Set());
    for (const img of (q.sourceImages || [])) {
      const key = typeof img === 'string' ? img.slice(0, 64) : (img?.dataUrl || '').slice(0, 64);
      if (key) imgMap.get(q.examId).add(key);
    }
  }

  const mount = () => {
    let totalQ = 0;
    for (const id of selected) totalQ += (countMap.get(id) || 0);
    openModal(`
      <h3 style="margin:0;">選擇要備份的題庫（含原圖）</h3>
      <div class="muted small">可自由勾選「單獨一份」或「多份特定題庫」，連同原始題圖一起打包成離線備份檔：</div>
      <div class="row">
        <button class="btn outline sm" id="sb-all">全選</button>
        <button class="btn outline sm" id="sb-none">全不選</button>
      </div>
      <div style="max-height:42vh;overflow-y:auto;display:flex;flex-direction:column;gap:6px;">
        ${ordered.map((ex) => {
          const checked = selected.has(ex.id);
          const qCnt = countMap.get(ex.id) || 0;
          const iCnt = imgMap.get(ex.id)?.size || 0;
          return `
            <label style="display:flex;align-items:center;gap:10px;padding:8px 10px;border-radius:10px;border:1px solid var(--border);background:${checked ? 'var(--brand-light)' : '#fff'};cursor:pointer;">
              <input type="checkbox" class="sb-chk" data-id="${ex.id}" ${checked ? 'checked' : ''} style="width:18px;height:18px;" />
              <div style="flex:1;">
                <div style="font-weight:700;font-size:14px;">${esc(ex.title)}</div>
                <div class="muted small">${isBank(ex.sourceType) ? '原始題庫' : '練習卷'} · ${esc(ex.subject)} · 共 ${qCnt} 題${iCnt > 0 ? ` · 含 ${iCnt} 張原圖` : ' · 純文字'}</div>
              </div>
            </label>
          `;
        }).join('')}
      </div>
      ${state.wrongRecords.length ? `
        <label style="display:flex;align-items:center;gap:8px;font-size:13px;font-weight:600;cursor:pointer;">
          <input type="checkbox" id="sb-wrongs" ${includeWrongs ? 'checked' : ''} style="width:18px;height:18px;" />
          一併匯出錯題本紀錄（共 ${state.wrongRecords.length} 筆）
        </label>
      ` : ''}
      <div class="row-between">
        <button class="btn outline" id="sb-cancel">取消</button>
        <button class="btn" id="sb-go" ${selected.size === 0 && !(includeWrongs && state.wrongRecords.length) ? 'disabled' : ''}>
          匯出（${selected.size} 份 / ${totalQ} 題）
        </button>
      </div>
    `, (box) => {
      $('#sb-all', box).onclick = () => { state.exams.forEach((e) => selected.add(e.id)); mount(); };
      $('#sb-none', box).onclick = () => { selected.clear(); mount(); };
      box.querySelectorAll('.sb-chk').forEach((chk) => {
        chk.onchange = () => {
          const id = Number(chk.dataset.id);
          if (chk.checked) selected.add(id); else selected.delete(id);
          mount();
        };
      });
      $('#sb-wrongs', box)?.addEventListener('change', (e) => { includeWrongs = e.target.checked; mount(); });
      $('#sb-cancel', box).onclick = closeModal;
      $('#sb-go', box).onclick = async () => {
        const ids = Array.from(selected);
        closeModal();
        const json = await LocalDB.exportBackupJson({ selectedExamIds: ids, includeWrongRecords: includeWrongs });
        const dateTag = new Date().toISOString().slice(0, 10);
        let filename = `SelfQuiz_Backup_${dateTag}.json`;
        if (ids.length === 1 && !includeWrongs) {
          const single = state.exams.find((e) => e.id === ids[0]);
          const safe = (single?.title || '題庫').replace(/[\\/:*?"<>|\s]+/g, '_').slice(0, 28);
          filename = `${safe}_備份_${dateTag}.json`;
        }
        downloadJsonFile(json, filename);
        showToast(`✅ 已匯出 ${ids.length} 份題庫（共 ${totalQ} 題，含原始題圖）！`);
      };
    });
  };
  mount();
}

// ---- Boot ----
async function init() {
  document.querySelectorAll('.nav-item').forEach((btn) => {
    btn.onclick = () => navigate(btn.dataset.tab);
  });
  $('#btn-settings').onclick = () => navigate('settings');
  $('#mode-pill').onclick = () => navigate('settings');

  await refreshData();
  render();
}

init();
