// Optional AI Service for ExamLens PWA (Gemini 3.5 / OpenRouter / OpenAI-compatible & Local Ollama)
// Security Note: Cloud AI is OFF by default. Never send confidential exams to cloud APIs!

import {
  QUESTION_TYPES,
  typeFromString,
  normalizeAnswerForType,
  isMultiLetterAnswer,
  mergeAnswerKeyIntoDrafts
} from './parser.js';

export const AI_PROVIDERS = {
  OFFLINE: { label: '🔒 純本機離線安全模式（推薦給機敏題庫）', defaultModel: '', defaultBaseUrl: '' },
  GEMINI: { label: 'Google Gemini API（雲端）', defaultModel: 'gemini-3.5-flash-lite', defaultBaseUrl: 'https://generativelanguage.googleapis.com' },
  OPENROUTER: { label: 'OpenRouter（雲端多模型）', defaultModel: 'openrouter/auto', defaultBaseUrl: 'https://openrouter.ai/api/v1' },
  OPENAI_COMPATIBLE: { label: 'OpenAI 相容 / 本機內網 Ollama', defaultModel: 'gpt-4o-mini', defaultBaseUrl: 'https://api.openai.com/v1' }
};

const PREFS_KEY = 'examlens_ai_settings_v1';

export function loadAiSettings() {
  try {
    const raw = localStorage.getItem(PREFS_KEY);
    if (!raw) return { provider: 'OFFLINE', apiKey: '', modelName: '', baseUrl: '' };
    const s = JSON.parse(raw);
    if (s.provider === 'GEMINI' && ['gemini-2.5-flash', 'gemini-2.0-flash', 'gemini-1.5-flash'].includes(s.modelName)) {
      s.modelName = 'gemini-3.5-flash-lite';
    }
    return { provider: s.provider || 'OFFLINE', apiKey: s.apiKey || '', modelName: s.modelName || '', baseUrl: s.baseUrl || '' };
  } catch {
    return { provider: 'OFFLINE', apiKey: '', modelName: '', baseUrl: '' };
  }
}

export function saveAiSettings(settings) {
  localStorage.setItem(PREFS_KEY, JSON.stringify(settings));
}

export function isAiActive(settings) {
  if (!settings || settings.provider === 'OFFLINE') return false;
  // Allow local/intranet Ollama without API key if baseUrl is localhost/private IP
  const isLocal = /^https?:\/\/(localhost|127\.0\.0\.1|192\.168\.|10\.)/i.test(settings.baseUrl || '');
  return Boolean((settings.apiKey || '').trim() || isLocal);
}

export function isCloudAi(settings) {
  if (!isAiActive(settings)) return false;
  return !/^https?:\/\/(localhost|127\.0\.0\.1|192\.168\.|10\.)/i.test(settings.baseUrl || '');
}

export function effectiveModel(settings) {
  return (settings.modelName || '').trim() || AI_PROVIDERS[settings.provider]?.defaultModel || '';
}

export function effectiveBaseUrl(settings) {
  return ((settings.baseUrl || '').trim() || AI_PROVIDERS[settings.provider]?.defaultBaseUrl || '').replace(/\/+$/, '');
}

export function maskKey(key) {
  const k = (key || '').trim();
  if (k.length <= 10) return '••••';
  return `${k.slice(0, 6)}••••${k.slice(-4)}`;
}

export function validateApiKey(raw) {
  const k = (raw || '').trim();
  if (!k) return { valid: false, provider: null, message: '請貼上 API 金鑰' };
  if (k.includes('...') || k.includes('…') || k.includes('••')) {
    return { valid: false, provider: null, message: '偵測到省略符號（...），這可能是預覽遮罩字！請點網頁上的「Copy 複製圖示」取得完整金鑰。' };
  }
  if (/\s/.test(k)) return { valid: false, provider: null, message: '金鑰中不應包含空白或換行。' };
  if (k.length < 20) return { valid: false, provider: null, message: '金鑰長度太短，請確認是否完整複製。' };
  if (/^AQ\.[0-9A-Za-z_\-\.]{20,}$/.test(k) || /^AIza[0-9A-Za-z_\-]{30,}$/.test(k)) {
    return { valid: true, provider: 'GEMINI', message: `格式正確！已辨識為 Google Gemini 金鑰（${maskKey(k)}）。` };
  }
  if (/^sk-or-v1-[0-9A-Za-z_\-]{20,}$/.test(k)) {
    return { valid: true, provider: 'OPENROUTER', message: `格式正確！已辨識為 OpenRouter 金鑰（${maskKey(k)}）。` };
  }
  if (/^sk-[0-9A-Za-z_\-]{20,}$/.test(k)) {
    return { valid: true, provider: 'OPENAI_COMPATIBLE', message: `格式正確！已辨識為 OpenAI 相容金鑰（${maskKey(k)}）。` };
  }
  return { valid: true, provider: null, message: '已輸入自訂格式金鑰，建議按「測試連線」確認。' };
}

async function callAiPrompt(settings, prompt, base64Jpegs = []) {
  if (settings.provider === 'GEMINI') {
    return callGeminiWithFallback(settings, prompt, base64Jpegs);
  }
  const url = `${effectiveBaseUrl(settings)}/chat/completions`;
  const content = [{ type: 'text', text: prompt }];
  for (const b64 of base64Jpegs) {
    content.push({ type: 'image_url', image_url: { url: `data:image/jpeg;base64,${b64}` } });
  }
  const headers = { 'Content-Type': 'application/json' };
  if (settings.apiKey) headers['Authorization'] = `Bearer ${settings.apiKey.trim()}`;
  if (settings.provider === 'OPENROUTER') {
    headers['HTTP-Referer'] = location.href;
    headers['X-Title'] = 'TayaSelfQuiz Web';
  }
  const resp = await fetch(url, {
    method: 'POST',
    headers,
    body: JSON.stringify({
      model: effectiveModel(settings),
      temperature: 0.2,
      messages: [{ role: 'user', content }]
    })
  });
  const text = await resp.text();
  if (!resp.ok) throw new Error(`AI API 錯誤 (${resp.status}): ${text.slice(0, 200)}`);
  const json = JSON.parse(text);
  return json.choices?.[0]?.message?.content || '';
}

async function callGeminiWithFallback(settings, prompt, base64Jpegs) {
  const primary = effectiveModel(settings).replace(/^models\//, '');
  const tryModels = [primary, 'gemini-3.5-flash-lite', 'gemini-3.5-flash'].filter((v, i, a) => v && a.indexOf(v) === i);
  let lastErr;
  for (const modelId of tryModels) {
    const url = `${effectiveBaseUrl(settings)}/v1beta/models/${modelId}:generateContent?key=${encodeURIComponent(settings.apiKey.trim())}`;
    const parts = [{ text: prompt }];
    for (const b64 of base64Jpegs) {
      parts.push({ inline_data: { mime_type: 'image/jpeg', data: b64 } });
    }
    const body = { contents: [{ parts }] };
    if (!modelId.includes('3.')) body.generationConfig = { temperature: 0.2 };
    const resp = await fetch(url, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(body)
    });
    const text = await resp.text();
    if (resp.ok) {
      const json = JSON.parse(text);
      return json.candidates?.[0]?.content?.parts?.[0]?.text || '';
    }
    lastErr = new Error(`Gemini API 錯誤 (${resp.status}): ${text.slice(0, 220)}`);
    if (resp.status !== 404) throw lastErr;
  }
  throw lastErr || new Error('Gemini 呼叫失敗');
}

function extractJson(text) {
  const t = (text || '').trim().replace(/^```(?:json)?/i, '').replace(/```$/, '').trim();
  const s = t.indexOf('{');
  const e = t.lastIndexOf('}');
  return (s >= 0 && e > s) ? t.slice(s, e + 1) : t;
}

export async function testAiConnection(settings) {
  const reply = await callAiPrompt(settings, '請只回覆四個字：連線成功', []);
  if (!reply) throw new Error('AI 未回傳任何內容');
  return `連線成功！目前模型：${effectiveModel(settings)}`;
}

export async function parseExamWithAi(settings, base64Jpegs, docText, fallbackTitle, inferMissingAnswers) {
  const batches = base64Jpegs.length ? chunk(base64Jpegs.slice(0, 10), 2) : [[]];
  let detectedTitle = fallbackTitle;
  let detectedSubject = '一般科目';
  const allQuestions = [];
  const allAnswerKeys = new Map();

  for (let bIdx = 0; bIdx < batches.length; bIdx++) {
    const batch = batches[bIdx];
    const pageOffset = bIdx * 2;
    const prompt = [
      '你是一位極度嚴謹的繁體中文專業考卷轉錄員。請仔細逐字辨識提供的考卷圖片或文字中的所有題目與獨立解答表。',
      '【最高原則 1：嚴格忠實原卷，絕對禁止自行編造或新增選項】',
      '- 題型 type 只能是：TRUE_FALSE（是非題）、MULTIPLE_CHOICE（單選題）、MULTI_SELECT（多選／複選題，答案逗號分隔如 "A,C,D"）、FILL_IN_BLANK（填充題）、SHORT_ANSWER（問答題）。',
      '- 只有原卷實際印出多個選項的題目才可標為 MULTIPLE_CHOICE 或 MULTI_SELECT，options 數量必須與原卷一致（嚴禁自動補選項），原卷無選項者 options 必須為 []。',
      '【最高原則 2：跨圖片題目與解答自動關聯】',
      '- 每題務必填原卷題號 "questionNumber"（整數）。若圖片含獨立解答表／答案頁，請放進 "answerKeys":[{"number":1,"answer":"A,C","explanation":""}]。',
      '【最高原則 3：誠實標示答案來源（answerSource）】',
      '- 原卷有印答案請設 "answerSource":"ORIGINAL"。',
      inferMissingAnswers
        ? '- 原卷無答案請審慎推論並設 "answerSource":"AI_INFERRED"；無把握則留空 "" 並設 "NONE"。'
        : '- 原卷無答案請務必將 correctAnswer 留空 "" 並設 "answerSource":"NONE"，嚴禁猜答案！',
      batch.length ? '- 請為每題附上 "page":1（本批第幾張圖）與 "bbox":[ymin,xmin,ymax,xmax]（0~1000 正規化座標，完整框住本題題幹與選項）。' : '',
      '請只輸出純 JSON，格式：{"title":"考卷名","subject":"科目","questions":[{"questionNumber":1,"type":"MULTIPLE_CHOICE","prompt":"題幹","options":[],"correctAnswer":"","answerSource":"ORIGINAL|AI_INFERRED|NONE","keywords":[],"explanation":"","page":1,"bbox":[100,40,260,960]}],"answerKeys":[]}',
      docText && !batch.length ? `\n文件文字：\n${docText.slice(0, 14000)}` : ''
    ].filter(Boolean).join('\n');

    const raw = await callAiPrompt(settings, prompt, batch);
    const root = JSON.parse(extractJson(raw));
    if (bIdx === 0) {
      if (root.title) detectedTitle = root.title.trim();
      if (root.subject) detectedSubject = root.subject.trim();
    }
    if (Array.isArray(root.answerKeys)) {
      for (const k of root.answerKeys) {
        if (k && Number(k.number) > 0 && k.answer) {
          allAnswerKeys.set(Number(k.number), { number: Number(k.number), answer: String(k.answer).trim(), explanation: String(k.explanation || '').trim() });
        }
      }
    }
    for (const q of (root.questions || [])) {
      const promptText = String(q.prompt || '').trim();
      if (!promptText) continue;
      const options = Array.isArray(q.options) ? q.options.map((o) => String(o).trim()).filter(Boolean) : [];
      const rawAns = String(q.correctAnswer || '').trim();
      let type = typeFromString(q.type);
      if (QUESTION_TYPES[type].hasOptions && options.length < 2) {
        type = /(_{2,}|＿{2,}|（\s+）|\(\s+\))/.test(promptText) ? 'FILL_IN_BLANK' : 'SHORT_ANSWER';
      } else if (type === 'MULTIPLE_CHOICE' && isMultiLetterAnswer(rawAns)) {
        type = 'MULTI_SELECT';
      }
      let answerSource = ['ORIGINAL', 'AI_INFERRED', 'NONE'].includes(String(q.answerSource || '').toUpperCase())
        ? String(q.answerSource).toUpperCase()
        : (rawAns ? 'AI_INFERRED' : 'NONE');
      let normAns = normalizeAnswerForType(type, rawAns);
      if (!inferMissingAnswers && answerSource === 'AI_INFERRED') { normAns = ''; answerSource = 'NONE'; }
      if (!normAns) answerSource = 'NONE';

      const bbox = Array.isArray(q.bbox) && q.bbox.length === 4 ? q.bbox.map(Number) : [];
      const pageInBatch = Math.max(1, Number(q.page) || 1);
      allQuestions.push({
        tempId: crypto.randomUUID ? crypto.randomUUID() : String(Math.random()),
        type,
        prompt: promptText,
        options: QUESTION_TYPES[type].hasOptions ? options : [],
        correctAnswer: normAns,
        keywords: Array.isArray(q.keywords) ? q.keywords.map((k) => String(k).trim()).filter(Boolean) : [],
        explanation: String(q.explanation || '').trim(),
        answerSource,
        originalNumber: Number(q.questionNumber) || null,
        sourcePageIndex: bbox.length === 4 ? pageOffset + (pageInBatch - 1) : -1,
        sourceBbox: bbox,
        sourceImages: [],
        sourceRawText: ''
      });
    }
  }

  const { drafts, matched } = allAnswerKeys.size
    ? mergeAnswerKeyIntoDrafts(allQuestions, allAnswerKeys)
    : { drafts: allQuestions, matched: 0 };

  return { suggestedTitle: detectedTitle, suggestedSubject: detectedSubject, questions: drafts, matchedAnswerKeyCount: matched };
}

export async function extractAnswerKeyWithAi(settings, base64Jpegs) {
  const prompt = '請從提供的解答圖片中擷取每一題的題號與正確答案（是非填 O/X，單選填 A~E，多選填逗號分隔如 A,C,D），只輸出純 JSON：{"answerKeys":[{"number":1,"answer":"A","explanation":""}]}';
  const raw = await callAiPrompt(settings, prompt, base64Jpegs.slice(0, 4));
  const root = JSON.parse(extractJson(raw));
  const map = new Map();
  for (const k of (root.answerKeys || [])) {
    if (Number(k.number) > 0 && k.answer) {
      map.set(Number(k.number), { number: Number(k.number), answer: String(k.answer).trim(), explanation: String(k.explanation || '').trim() });
    }
  }
  return map;
}

export async function generateMockQuestionsWithAi(settings, pool, targetCount, allowedTypes) {
  const sample = pool.slice(0, 25).map((q, i) => `${i + 1}. [${QUESTION_TYPES[q.type]?.label}] ${q.prompt} (答:${q.correctAnswer})`).join('\n');
  const typesStr = [...allowedTypes].map((t) => `${t}(${QUESTION_TYPES[t]?.label})`).join('、');
  const prompt = `你是一位教學經驗豐富的老師，請參考以下原題考點，重新出 ${targetCount} 題全新的繁體中文模擬考題（不要照抄原題），只使用題型：${typesStr}。\n只輸出純 JSON：{"questions":[{"type":"MULTIPLE_CHOICE","prompt":"題目","options":[],"correctAnswer":"A","keywords":[],"explanation":"解析"}]}\n\n原題庫：\n${sample}`;
  const raw = await callAiPrompt(settings, prompt, []);
  const root = JSON.parse(extractJson(raw));
  return (root.questions || []).slice(0, targetCount).map((q) => {
    const type = typeFromString(q.type);
    const options = Array.isArray(q.options) ? q.options.map((o) => String(o).trim()).filter(Boolean) : [];
    return {
      type,
      prompt: String(q.prompt || '').trim(),
      options: QUESTION_TYPES[type].hasOptions ? options : [],
      correctAnswer: normalizeAnswerForType(type, String(q.correctAnswer || '')),
      keywords: Array.isArray(q.keywords) ? q.keywords.map(String) : [],
      explanation: String(q.explanation || '').trim(),
      sourceImages: [],
      sourceRawText: ''
    };
  }).filter((q) => q.prompt);
}

export async function gradeShortAnswerWithAi(settings, question, userAnswer) {
  const prompt = `你是親切公正的老師，請批改問答題：\n題目：${question.prompt}\n參考答案：${question.correctAnswer}\n學生作答：${userAnswer}\n請只輸出純 JSON：{"scoreRatio":0.85,"isCorrect":true,"feedback":"1~2句繁體中文評語"}`;
  const raw = await callAiPrompt(settings, prompt, []);
  const obj = JSON.parse(extractJson(raw));
  const ratio = Math.max(0, Math.min(1, Number(obj.scoreRatio) || 0));
  return {
    question,
    userAnswer,
    scoreRatio: ratio,
    isCorrect: Boolean(obj.isCorrect ?? ratio >= 0.7),
    feedback: `AI 批改：${obj.feedback || '已完成語意評分'}`
  };
}

function chunk(arr, size) {
  const out = [];
  for (let i = 0; i < arr.length; i += size) out.push(arr.slice(i, i + size));
  return out;
}
