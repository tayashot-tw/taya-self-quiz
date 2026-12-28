// Pure-browser Exam Parser, Auto-Grader, Mock Generator, DOCX Reader, and Question Cropper

// Keep generated snapshots for practice, but exclude them from the bank and its sampling pool.
export const isBank = type => !type || type === 'SCANNED' || type === 'SAMPLE';

export function bankExams(exams) {
  return exams.filter(e => isBank(e.sourceType));
}

export function bankQuestions(exams, questions, sourceExamId = null) {
  const ids = new Set(bankExams(exams).map(e => e.id));
  return questions.filter(q => ids.has(q.examId) && (sourceExamId === null || q.examId === sourceExamId));
}

export const QUESTION_TYPES = {
  TRUE_FALSE: { label: '是非題', short: '是非', hasOptions: false },
  MULTIPLE_CHOICE: { label: '單選題', short: '單選', hasOptions: true },
  MULTI_SELECT: { label: '多選題', short: '多選', hasOptions: true },
  FILL_IN_BLANK: { label: '填充題', short: '填充', hasOptions: false },
  SHORT_ANSWER: { label: '問答題', short: '問答', hasOptions: false }
};

export function normalizeFullWidth(text) {
  return (text || '').replace(/[Ａ-Ｚａ-ｚ０-９]/g, (ch) =>
    String.fromCharCode(ch.charCodeAt(0) - 0xfee0)
  );
}

export function typeFromString(raw) {
  const v = (raw || '').trim().toUpperCase();
  if (/TRUE|FALSE|是非|判斷/.test(v)) return 'TRUE_FALSE';
  if (/MULTI_SELECT|MULTISELECT|MULTIPLE_SELECT|多選|複選/.test(v)) return 'MULTI_SELECT';
  if (/CHOICE|MC|單選|選擇/.test(v)) return 'MULTIPLE_CHOICE';
  if (/FILL|BLANK|填充|填空/.test(v)) return 'FILL_IN_BLANK';
  return 'SHORT_ANSWER';
}

export function isMultiLetterAnswer(raw) {
  const cleaned = normalizeFullWidth(raw || '').trim().toUpperCase();
  if (['TRUE', 'FALSE', 'YES', 'NO'].includes(cleaned)) return false;
  const letters = [...new Set((cleaned.match(/[A-F]/g) || []))];
  if (letters.length >= 2 && cleaned.replace(/[A-F,，、\s;；]/g, '') === '') return true;
  const digits = [...new Set((cleaned.match(/[1-5]/g) || []))];
  if (digits.length >= 2 && cleaned.replace(/[1-5,，、\s;；]/g, '') === '') return true;
  return false;
}

export function normalizeAnswerForType(type, rawAnswer) {
  const trimmed = normalizeFullWidth(rawAnswer || '').trim();
  if (!trimmed) return '';
  if (type === 'TRUE_FALSE') {
    const u = trimmed.toUpperCase();
    if (['O', '○', '✓', '√', '對', '是', '正確', 'TRUE', 'T', 'YES'].includes(u)) return 'O';
    if (['X', '╳', '✗', '×', '錯', '否', '錯誤', 'FALSE', 'F', 'NO'].includes(u)) return 'X';
    return trimmed;
  }
  if (type === 'MULTIPLE_CHOICE') {
    const m = trimmed.match(/[A-Fa-f]/);
    if (m) return m[0].toUpperCase();
    const map = { '1': 'A', '2': 'B', '3': 'C', '4': 'D', '5': 'E' };
    return map[trimmed] || trimmed;
  }
  if (type === 'MULTI_SELECT') {
    const alpha = [...new Set((trimmed.match(/[A-Fa-f]/g) || []).map((c) => c.toUpperCase()))].sort();
    if (alpha.length) return alpha.join(',');
    const digits = [...new Set((trimmed.match(/[1-5]/g) || []).map((d) => String.fromCharCode(64 + Number(d))))].sort();
    return digits.length ? digits.join(',') : trimmed;
  }
  return trimmed;
}

export function extractAnswerKeyEntries(rawText) {
  const cleaned = normalizeFullWidth(rawText || '');
  const map = new Map();
  const re = /(?:^|[\s,，;；|｜])(?:第\s*)?(\d{1,3})\s*(?:題)?\s*[.、．)）:：\-]\s*([A-Ea-eOXox○╳✓✗對錯TFtf1-5,，、]+)/g;
  for (const line of cleaned.split('\n')) {
    let m;
    while ((m = re.exec(line)) !== null) {
      const num = parseInt(m[1], 10);
      const ans = m[2].trim().replace(/[,，、.。]+$/, '');
      if (num > 0 && ans && ans.length <= 12) {
        map.set(num, { number: num, answer: ans, explanation: '' });
      }
    }
  }
  return map;
}

export function parseBatchOfficialAnswers(rawText, questionCount) {
  const cleaned = normalizeFullWidth(rawText || '').trim();
  const map = new Map();
  if (!cleaned) return map;

  const re = /(?:^|[\s,，;；])(\d{1,3})\s*[.、．)）:：\-]\s*([^\s;；]+)/g;
  let m;
  while ((m = re.exec(cleaned)) !== null) {
    const num = parseInt(m[1], 10);
    if (num >= 1 && num <= questionCount) {
      const ans = m[2].trim().replace(/[,，、]+$/, '');
      map.set(num, { number: num, answer: ans, explanation: '' });
    }
  }
  if (map.size > 0) return map;

  const tokens = cleaned.split(/[\s;；\n]+/).map((t) => t.trim().replace(/[,，]+$/, '')).filter(Boolean);
  if (tokens.length === 1 && tokens[0].length >= 2 && tokens[0].length <= questionCount && /^[A-Ea-eOXox1-4]+$/.test(tokens[0])) {
    tokens[0].split('').forEach((ch, idx) => map.set(idx + 1, { number: idx + 1, answer: ch, explanation: '' }));
    return map;
  }
  tokens.slice(0, questionCount).forEach((tok, idx) => map.set(idx + 1, { number: idx + 1, answer: tok, explanation: '' }));
  return map;
}

export function isLikelyStandaloneAnswerKeyPage(rawText) {
  const norm = normalizeFullWidth(rawText || '').trim();
  if (!norm) return false;
  const lines = norm.split('\n').map((l) => l.trim()).filter(Boolean);
  if (!lines.length) return false;

  const hasHeader = lines.slice(0, 3).some((l) => /(參考答案|標準答案|解答|答案表|正解|Answer\s*Key)/i.test(l));
  const optCount = (norm.match(/[（(]?[A-D][）).、．]\s*\S{2,}/g) || []).length;
  if (optCount >= 3 && !hasHeader) return false;

  const pairs = extractAnswerKeyEntries(norm);
  const avgLen = lines.reduce((s, l) => s + l.length, 0) / lines.length;
  if (pairs.size >= 3 && avgLen <= 28 && optCount < 3) return true;
  if (hasHeader && pairs.size >= 2 && optCount < 3) return true;
  return false;
}

export function mergeAnswerKeyIntoDrafts(drafts, answerMap) {
  if (!drafts.length || !answerMap || answerMap.size === 0) return { drafts, matched: 0 };
  let matched = 0;
  const tfSet = new Set(['O', 'X', '○', '╳', '✓', '✗', '對', '錯', '是', '否', 'TRUE', 'FALSE', 'T', 'F']);

  const updated = drafts.map((d, idx) => {
    const keyNum = d.originalNumber || (idx + 1);
    const entry = answerMap.get(keyNum) || (d.originalNumber ? answerMap.get(idx + 1) : null);
    if (!entry || !entry.answer) return d;
    matched++;
    const ansUpper = normalizeFullWidth(entry.answer).trim().toUpperCase();
    let type = d.type;
    if (type === 'MULTIPLE_CHOICE' && isMultiLetterAnswer(entry.answer)) {
      type = 'MULTI_SELECT';
    } else if (type === 'SHORT_ANSWER' && (!d.options || d.options.length === 0) && tfSet.has(ansUpper)) {
      type = 'TRUE_FALSE';
    }
    return {
      ...d,
      type,
      correctAnswer: normalizeAnswerForType(type, entry.answer),
      answerSource: 'ORIGINAL',
      explanation: d.explanation || entry.explanation || ''
    };
  });
  return { drafts: updated, matched };
}

export function parsePages(pageTexts, fallbackTitle = '匯入考卷') {
  const nonEmpty = (pageTexts || []).map((t) => (t || '').trim()).filter(Boolean);
  if (!nonEmpty.length) return { suggestedTitle: fallbackTitle, suggestedSubject: '一般科目', questions: [], matchedAnswerKeyCount: 0 };
  if (nonEmpty.length === 1) return parseExamText(nonEmpty[0], fallbackTitle);

  const qPages = [];
  const extAnswers = new Map();
  for (const pt of nonEmpty) {
    if (isLikelyStandaloneAnswerKeyPage(pt)) {
      for (const [k, v] of extractAnswerKeyEntries(pt)) extAnswers.set(k, v);
    } else {
      qPages.push(pt);
    }
  }
  if (!qPages.length) return parseExamText(nonEmpty.join('\n\n'), fallbackTitle);

  const base = parseExamText(qPages.join('\n\n'), fallbackTitle);
  if (!extAnswers.size) return base;
  const { drafts, matched } = mergeAnswerKeyIntoDrafts(base.questions, extAnswers);
  return { ...base, questions: drafts, matchedAnswerKeyCount: base.matchedAnswerKeyCount + matched };
}

export function parseExamText(rawText, fallbackTitle = '匯入考卷') {
  const lines = normalizeFullWidth(rawText || '')
    .replace(/\r\n/g, '\n')
    .replace(/\r/g, '\n')
    .split('\n')
    .map((l) => l.trim())
    .filter(Boolean);

  if (!lines.length) return { suggestedTitle: fallbackTitle, suggestedSubject: '一般科目', questions: [], matchedAnswerKeyCount: 0 };

  const qStartRe = /^\s*(?:[（(]\s*([OX○╳✓✗對錯TFtfA-Ea-e1-4,，、]+)?\s*[）)]\s*)?(?:第\s*)?(\d{1,3})\s*[.、．)）]\s*(.+)$/;
  const secPrefixRe = /^([一二三四五六七八九十]+[、.．\s]|第[一二三四五六七八九十]+大題|[（(][一二三四五六七八九十]+[）)]|Part\s+[A-Z0-9]+|Section\s+[A-Z0-9]+)/i;
  const ansHeaderRe = /^(參考答案|標準答案|解答|解答區|解答表|答案區|答案表|正解|Answer\s*Key)[:：\s]*$/i;

  let title = fallbackTitle;
  if (!qStartRe.test(lines[0]) && !secPrefixRe.test(lines[0]) && lines[0].length >= 3 && lines[0].length <= 40) {
    title = lines[0];
  }

  const ansIdx = lines.findIndex((l) => ansHeaderRe.test(l));
  const bodyLines = ansIdx > 0 ? lines.slice(0, ansIdx) : lines;
  const ansMap = ansIdx > 0 ? extractAnswerKeyEntries(lines.slice(ansIdx + 1).join('\n')) : new Map();

  let sectionHint = null;
  const blocks = [];
  let cur = null;

  const detectSection = (line) => {
    if (line.length > 45) return null;
    if (!(secPrefixRe.test(line) || line.endsWith('題') || line.includes('每題') || line.length <= 10)) return null;
    if (/是非|判斷|對錯|true\s*\/\s*false/i.test(line)) return 'TRUE_FALSE';
    if (/多選|複選|multi\s*-?\s*select/i.test(line)) return 'MULTI_SELECT';
    if (/單選|選擇|multiple\s*choice/i.test(line)) return 'MULTIPLE_CHOICE';
    if (/填充|填空|fill\s*in/i.test(line)) return 'FILL_IN_BLANK';
    if (/問答|簡答|申論|計算|short\s*answer|essay/i.test(line)) return 'SHORT_ANSWER';
    return null;
  };

  for (const line of bodyLines) {
    const sec = detectSection(line);
    if (sec) {
      if (cur) blocks.push(cur);
      cur = null;
      sectionHint = sec;
      continue;
    }
    if (line === title && !blocks.length && !cur) continue;

    const m = line.match(qStartRe);
    const isSubOpt = cur && line.startsWith('(') && cur.lines.length === 1 && /^\([1-5]\)\s*/.test(line);
    if (m && !isSubOpt) {
      if (cur) blocks.push(cur);
      cur = { number: parseInt(m[2], 10), sectionHint, leadingAnswer: (m[1] || '').trim(), lines: [m[3].trim()] };
    } else if (cur) {
      cur.lines.push(line);
    } else if (line.length >= 6 && !/^(姓名|班級|座號)/.test(line)) {
      cur = { number: null, sectionHint, leadingAnswer: '', lines: [line] };
    }
  }
  if (cur) blocks.push(cur);

  const questions = blocks
    .map((b, idx) => convertBlock(b, b.number || idx + 1, ansMap.get(b.number || idx + 1)?.answer))
    .filter(Boolean);

  return {
    suggestedTitle: title,
    suggestedSubject: detectSubject(rawText),
    questions,
    matchedAnswerKeyCount: ansMap.size ? questions.filter((q) => ansMap.has(q.originalNumber)).length : 0
  };
}

function convertBlock(block, qNum, keyAns) {
  const promptLines = [];
  const options = [];
  let answer = block.leadingAnswer || '';
  let explanation = '';

  const expRe = /(?:【?解析】?|【?詳解】?|說明|Explanation)\s*[:：]?\s*(.+)/i;
  const ansRe = /(?:【?答案】?|【?解答】?|【?正解】?|Ans\.?|Answer)\s*[:：]?\s*(.+)/i;
  const optRe = /^\s*[（(]?([A-Ea-e])[）).、．:\s]\s*(.+)$/;
  const numOptRe = /^\s*[（(]([1-5])[）)]\s*(.+)$/;

  for (const line of block.lines) {
    const em = line.match(expRe);
    if (em && em.index <= 2) { explanation = em[1].trim(); continue; }
    const am = line.match(ansRe);
    if (am && am.index <= 2) { answer = am[1].trim(); continue; }

    const inlineOpts = extractInlineOptions(line);
    if (inlineOpts.opts.length >= 2) {
      if (inlineOpts.stem) promptLines.push(inlineOpts.stem);
      options.push(...inlineOpts.opts);
      continue;
    }

    const om = line.match(optRe);
    if (om) { options.push(om[2].trim()); continue; }

    const nom = line.match(numOptRe);
    if (nom && promptLines.length) { options.push(nom[2].trim()); continue; }

    promptLines.push(line);
  }

  let prompt = promptLines.join('\n').trim();
  if (!prompt) return null;

  const leadM = prompt.match(/^[（(]\s*([OX○╳✓✗對錯TFtfA-Ea-e,，、]+)\s*[）)]\s*/);
  if (leadM && !answer) {
    answer = leadM[1].trim();
    prompt = prompt.slice(leadM[0].length).trim();
  }
  const trailAns = prompt.match(ansRe);
  if (trailAns) {
    if (!answer) answer = trailAns[1].trim().replace(/[)）]+$/, '');
    prompt = prompt.slice(0, trailAns.index).trim().replace(/[(（]+$/, '');
  }
  if (!answer && keyAns) answer = keyAns.trim();

  let type = 'SHORT_ANSWER';
  if (options.length >= 2) {
    const isMulti = block.sectionHint === 'MULTI_SELECT' ||
      /[（(【\[](?:多選|複選|可複選)[）)】\]]|複選題|多選題|選出所有/.test(prompt) ||
      isMultiLetterAnswer(answer);
    type = isMulti ? 'MULTI_SELECT' : 'MULTIPLE_CHOICE';
  } else if (block.sectionHint) {
    type = block.sectionHint;
  } else if (['O', 'X', '○', '╳', '✓', '✗', '對', '錯', '是', '否', 'TRUE', 'FALSE', 'T', 'F'].includes(answer.toUpperCase())) {
    type = 'TRUE_FALSE';
  } else if (/(_{2,}|＿{2,}|（\s+）|\(\s+\)|\[\s+\])/.test(prompt)) {
    type = 'FILL_IN_BLANK';
  }

  const normalizedAnswer = normalizeAnswerForType(type, answer);
  const keywords = (type === 'FILL_IN_BLANK' || type === 'SHORT_ANSWER')
    ? normalizedAnswer.split(/[,，、;；\s]+/).map((s) => s.trim()).filter((s) => s.length >= 2).slice(0, 8)
    : [];

  return {
    tempId: crypto.randomUUID ? crypto.randomUUID() : String(Math.random()),
    type,
    prompt,
    options: QUESTION_TYPES[type].hasOptions ? options : [],
    correctAnswer: normalizedAnswer,
    keywords,
    explanation,
    answerSource: normalizedAnswer ? 'ORIGINAL' : 'NONE',
    originalNumber: block.number || qNum,
    sourceImages: [],
    sourceRawText: ''
  };
}

function extractInlineOptions(line) {
  const alphaMatches = [...line.matchAll(/[（(]?([A-Ea-e])[）).、．]\s*/g)];
  if (alphaMatches.length >= 2 && alphaMatches[0][1].toUpperCase() === 'A') {
    const stem = line.slice(0, alphaMatches[0].index).trim();
    const opts = alphaMatches.map((m, i) => {
      const start = m.index + m[0].length;
      const end = i + 1 < alphaMatches.length ? alphaMatches[i + 1].index : line.length;
      return line.slice(start, end).trim();
    }).filter(Boolean);
    return { stem, opts };
  }
  const numMatches = [...line.matchAll(/[（(]([1-5])[）)]\s*/g)];
  if (numMatches.length >= 2 && numMatches[0][1] === '1') {
    const stem = line.slice(0, numMatches[0].index).trim();
    const opts = numMatches.map((m, i) => {
      const start = m.index + m[0].length;
      const end = i + 1 < numMatches.length ? numMatches[i + 1].index : line.length;
      return line.slice(start, end).trim();
    }).filter(Boolean);
    return { stem, opts };
  }
  return { stem: '', opts: [] };
}

function detectSubject(text) {
  const s = (text || '').slice(0, 500);
  if (/英文|English/i.test(s)) return '英文';
  if (/數學|方程式|幾何/.test(s)) return '數學';
  if (/國文|成語|修辭/.test(s)) return '國文';
  if (/歷史|地理|公民/.test(s)) return '社會';
  if (/自然|物理|化學|生物/.test(s)) return '自然科學';
  if (/程式|電腦|資料結構/.test(s)) return '資訊科技';
  return '一般科目';
}

// ---- Auto Grader ----
function normCompare(s) {
  return (s || '').toLowerCase().replace(/[\s\p{P}，。！？、：；（）【】「」『』°℃]/gu, '');
}

export function gradeQuestionLocally(question, rawUserAnswer) {
  const userAns = (rawUserAnswer || '').trim();
  if (!userAns) {
    return { question, userAnswer: '', scoreRatio: 0, isCorrect: false, feedback: '未作答' };
  }
  if (!question.correctAnswer) {
    return { question, userAnswer: userAns, scoreRatio: 1, isCorrect: true, feedback: '此題尚未設定標準答案，已保留作答供自我檢核。' };
  }

  if (question.type === 'TRUE_FALSE') {
    const exp = normalizeAnswerForType('TRUE_FALSE', question.correctAnswer);
    const act = normalizeAnswerForType('TRUE_FALSE', userAns);
    const ok = exp === act;
    return { question, userAnswer: act, scoreRatio: ok ? 1 : 0, isCorrect: ok, feedback: ok ? '答對了！' : `正確答案是「${exp === 'O' ? '正確 (O)' : '錯誤 (X)'}」。` };
  }

  if (question.type === 'MULTIPLE_CHOICE') {
    const exp = normalizeAnswerForType('MULTIPLE_CHOICE', question.correctAnswer);
    const act = normalizeAnswerForType('MULTIPLE_CHOICE', userAns);
    const ok = exp.toUpperCase() === act.toUpperCase();
    return { question, userAnswer: act, scoreRatio: ok ? 1 : 0, isCorrect: ok, feedback: ok ? '答對了！' : `正確選項是 (${exp})。` };
  }

  if (question.type === 'MULTI_SELECT') {
    const exp = normalizeAnswerForType('MULTI_SELECT', question.correctAnswer);
    const act = normalizeAnswerForType('MULTI_SELECT', userAns);
    const expSet = new Set(exp.split(',').filter(Boolean));
    const actSet = new Set(act.split(',').filter(Boolean));
    const missing = [...expSet].filter((x) => !actSet.has(x)).sort();
    const extra = [...actSet].filter((x) => !expSet.has(x)).sort();
    if (!missing.length && !extra.length) {
      return { question, userAnswer: act, scoreRatio: 1, isCorrect: true, feedback: '全部選項都選對了！' };
    }
    const ratio = (!extra.length && actSet.size > 0) ? (actSet.size / expSet.size) * 0.6 : 0;
    const parts = [];
    if (missing.length) parts.push(`漏選：${missing.join(', ')}`);
    if (extra.length) parts.push(`誤選：${extra.join(', ')}`);
    return { question, userAnswer: act, scoreRatio: ratio, isCorrect: false, feedback: `正確答案為 (${exp})（${parts.join('；')}）` };
  }

  if (question.type === 'FILL_IN_BLANK') {
    const expParts = question.correctAnswer.split(/[,，、;；/\n]+/).map((s) => s.trim()).filter(Boolean);
    const actParts = userAns.split(/[,，、;；/\n]+/).map((s) => s.trim()).filter(Boolean);
    if (expParts.length === 1) {
      const nu = normCompare(userAns);
      const cands = [question.correctAnswer, ...(question.keywords || [])].map(normCompare).filter(Boolean);
      const ok = cands.some((c) => nu === c || (c.length >= 2 && nu.includes(c)));
      return { question, userAnswer: userAns, scoreRatio: ok ? 1 : 0, isCorrect: ok, feedback: ok ? '答對了！' : `參考答案：${question.correctAnswer}` };
    }
    let hit = 0;
    expParts.forEach((ep, i) => {
      const ne = normCompare(ep);
      const na = normCompare(actParts[i] || '');
      if (ne && (na === ne || na.includes(ne))) hit++;
    });
    const ratio = hit / Math.max(expParts.length, 1);
    const ok = ratio >= 0.99;
    return {
      question,
      userAnswer: userAns,
      scoreRatio: ratio,
      isCorrect: ok,
      feedback: ok ? '全部空格都答對了！' : `答對 ${hit}/${expParts.length} 格，參考答案：${question.correctAnswer}`
    };
  }

  // SHORT_ANSWER local keyword + bigram overlap
  const nu = normCompare(userAns);
  const nr = normCompare(question.correctAnswer);
  if (nu === nr) return { question, userAnswer: userAns, scoreRatio: 1, isCorrect: true, feedback: '回答完整且正確！' };

  const kws = (question.keywords || []).map(normCompare).filter((k) => k.length >= 2);
  const kwScore = kws.length ? kws.filter((k) => nu.includes(k)).length / kws.length : 0;
  const biScore = bigramOverlap(nu, nr);
  const ratio = Math.min(1, Math.max(kwScore, biScore * 0.9));
  const ok = ratio >= 0.55;
  const missed = kws.filter((k) => !nu.includes(k)).slice(0, 3);
  const fb = ratio >= 0.85
    ? '回答掌握核心重點！（本機關鍵字比對）'
    : ok
      ? `大致正確！若補充「${missed.join('、')}」會更完整。`
      : `與參考答案仍有差距${missed.length ? `，建議包含：${missed.join('、')}` : ''}。`;
  return { question, userAnswer: userAns, scoreRatio: ratio, isCorrect: ok, feedback: fb };
}

function bigramOverlap(a, b) {
  if (a.length < 2 || b.length < 2) return a && a === b ? 1 : 0;
  const sa = new Set();
  const sb = new Set();
  for (let i = 0; i < a.length - 1; i++) sa.add(a.slice(i, i + 2));
  for (let i = 0; i < b.length - 1; i++) sb.add(b.slice(i, i + 2));
  let inter = 0;
  for (const x of sa) if (sb.has(x)) inter++;
  return (2 * inter) / Math.max(sa.size + sb.size, 1);
}

// ---- Mock Exam Generator (Shuffles Single & Multi-Select accurately) ----
// originKey identifies one imported question. optionOrder maps each displayed slot back
// to the original, e.g. CAB means the current A belongs in original slot C.
const identity = n => Array.from({ length: n }, (_, i) => String.fromCharCode(65 + i)).join('');

export function legacyOrder(copy, original) {
  const crop = copy.sourceImages?.find(img => img.isCrop)?.dataUrl;
  if (crop) {
    if (!original.sourceImages?.some(img => img.isCrop && img.dataUrl === crop)) return null;
  } else {
    if (copy.type !== original.type || copy.prompt.trim() !== original.prompt.trim()) return null;
    if (copy.sourceRawText && copy.sourceRawText !== original.sourceRawText) return null;
  }
  const options = original.options || [];
  const current = copy.options || [];
  if (current.length !== options.length || new Set(options).size !== options.length ||
      new Set(current).size !== options.length || current.some(o => !options.includes(o))) return null;
  return current.map(o => String.fromCharCode(65 + options.indexOf(o))).join('');
}

export function projectCorrection(before, edit, bank) {
  const old = before.optionOrder ?? identity(before.options.length);
  if (typeof old !== 'string' || [...old].sort().join('') !== identity(before.options.length) ||
      before.options.length !== bank.options.length) return null;
  const size = edit.options.length;
  const slots = old.slice(0, size) + identity(size).slice(old.length);
  const sorted = [...slots].sort();
  const order = [...slots].map(s => String.fromCharCode(65 + sorted.indexOf(s))).join('');
  const structural = size !== old.length || before.type !== edit.type;
  const legacy = before.originKey == null;
  const original = { ...bank };
  for (const key of ['type', 'prompt', 'keywords', 'explanation']) {
    if (legacy || JSON.stringify(before[key]) !== JSON.stringify(edit[key])) original[key] = edit[key];
  }
  original.options = sorted.map((slot, i) => {
    const idx = slots.indexOf(slot);
    return structural || legacy || before.options[idx] !== edit.options[idx] ? edit.options[idx] : bank.options[i];
  });
  if (structural || legacy || before.correctAnswer !== edit.correctAnswer) {
    original.correctAnswer = edit.correctAnswer;
    if (QUESTION_TYPES[edit.type]?.hasOptions && edit.correctAnswer) {
      const letters = normalizeAnswerForType(edit.type, edit.correctAnswer).split(',');
      const mapped = letters.map(l => l.length === 1 ? order[l.charCodeAt(0) - 65] : null);
      if (mapped.some(l => !l)) return null;
      original.correctAnswer = [...new Set(mapped)].sort().join(',');
    }
  }
  return { original, order };
}

export function buildOfflineMockDrafts(pool, { targetCount, allowedTypes, shuffleQuestions, shuffleOptions }) {
  let list = pool.filter((q) => allowedTypes.has(q.type));
  if (shuffleQuestions) list = shuffleArray(list);
  list = list.slice(0, Math.max(1, targetCount));

  return list.map((q) => {
    const opts = q.options || [];
    if (QUESTION_TYPES[q.type]?.hasOptions && shuffleOptions && opts.length >= 2) {
      const indexed = shuffleArray(opts.map((text, idx) => ({ idx, text })));
      const newOptions = indexed.map((x) => x.text);
      let newAns = q.correctAnswer;
      if (q.type === 'MULTI_SELECT') {
        const origSet = new Set((q.correctAnswer.match(/[A-Fa-f]/g) || []).map((c) => c.toUpperCase().charCodeAt(0) - 65));
        if (origSet.size) {
          newAns = [...origSet]
            .map((oi) => indexed.findIndex((x) => x.idx === oi))
            .filter((pos) => pos >= 0)
            .map((pos) => String.fromCharCode(65 + pos))
            .sort()
            .join(',');
        }
      } else {
        const oi = (q.correctAnswer || '').trim().toUpperCase().charCodeAt(0) - 65;
        const pos = indexed.findIndex((x) => x.idx === oi);
        if (pos >= 0) newAns = String.fromCharCode(65 + pos);
      }
      const old = q.optionOrder ?? identity(opts.length);
      const optionOrder = indexed.map(x => old[x.idx] || '?').join('');
      return { ...q, originKey: q.originKey ?? null, optionOrder, options: newOptions, correctAnswer: newAns };
    }
    return { ...q, originKey: q.originKey ?? null };
  });
}

function shuffleArray(arr) {
  const copy = [...arr];
  for (let i = copy.length - 1; i > 0; i--) {
    const j = Math.floor(Math.random() * (i + 1));
    [copy[i], copy[j]] = [copy[j], copy[i]];
  }
  return copy;
}

// ---- Pure Browser Canvas Image Loader & Single-Question Cropper ----
export async function fileToResizedCanvas(file, maxSide = 2048) {
  const bitmap = await createImageBitmap(file, { imageOrientation: 'from-image' });
  const scale = Math.min(1, maxSide / Math.max(bitmap.width, bitmap.height));
  const w = Math.max(1, Math.round(bitmap.width * scale));
  const h = Math.max(1, Math.round(bitmap.height * scale));
  const canvas = document.createElement('canvas');
  canvas.width = w;
  canvas.height = h;
  const ctx = canvas.getContext('2d');
  ctx.fillStyle = '#ffffff';
  ctx.fillRect(0, 0, w, h);
  ctx.drawImage(bitmap, 0, 0, w, h);
  bitmap.close();
  return canvas;
}

export function cropCanvasByNormalizedBbox(canvas, bbox) {
  if (!canvas || !Array.isArray(bbox) || bbox.length !== 4) return null;
  const [yMin, xMin, yMax, xMax] = bbox.map((v) => Math.max(0, Math.min(1000, Number(v) || 0)));
  if (yMax - yMin < 15 || xMax - xMin < 40) return null;

  const w = canvas.width;
  const h = canvas.height;
  const padY = Math.max(18, Math.round(h * 0.022));
  const padX = Math.max(20, Math.round(w * 0.025));

  const left = Math.max(0, Math.round((xMin / 1000) * w) - padX);
  const top = Math.max(0, Math.round((yMin / 1000) * h) - padY);
  const right = Math.min(w, Math.round((xMax / 1000) * w) + padX);
  const bottom = Math.min(h, Math.round((yMax / 1000) * h) + padY);
  const cw = right - left;
  const ch = bottom - top;
  if (cw < 24 || ch < 20) return null;

  const out = document.createElement('canvas');
  out.width = cw;
  out.height = ch;
  out.getContext('2d').drawImage(canvas, left, top, cw, ch, 0, 0, cw, ch);
  return out.toDataURL('image/jpeg', 0.86);
}

// ---- Pure Zero-Dependency Browser DOCX Extractor (Uses native DecompressionStream) ----
export async function extractDocxTextLocal(file) {
  const buf = await file.arrayBuffer();
  const view = new DataView(buf);
  const bytes = new Uint8Array(buf);

  // Locate End of Central Directory (0x06054b50)
  let eocd = -1;
  for (let i = bytes.length - 22; i >= Math.max(0, bytes.length - 65558); i--) {
    if (view.getUint32(i, true) === 0x06054b50) { eocd = i; break; }
  }
  if (eocd < 0) throw new Error('無法讀取 Word (.docx) 壓縮結構');

  const cdOffset = view.getUint32(eocd + 16, true);
  const cdEntries = view.getUint16(eocd + 10, true);
  const decoder = new TextDecoder('utf-8');

  let ptr = cdOffset;
  for (let i = 0; i < cdEntries; i++) {
    if (view.getUint32(ptr, true) !== 0x02014b50) break;
    const method = view.getUint16(ptr + 10, true);
    const compSize = view.getUint32(ptr + 20, true);
    const nameLen = view.getUint16(ptr + 28, true);
    const extraLen = view.getUint16(ptr + 30, true);
    const commentLen = view.getUint16(ptr + 32, true);
    const localOffset = view.getUint32(ptr + 42, true);
    const name = decoder.decode(bytes.subarray(ptr + 46, ptr + 46 + nameLen));

    if (name === 'word/document.xml') {
      const lNameLen = view.getUint16(localOffset + 26, true);
      const lExtraLen = view.getUint16(localOffset + 28, true);
      const dataStart = localOffset + 30 + lNameLen + lExtraLen;
      const compBytes = bytes.subarray(dataStart, dataStart + compSize);

      let xmlText;
      if (method === 0) {
        xmlText = decoder.decode(compBytes);
      } else if (method === 8) {
        const ds = new DecompressionStream('deflate-raw');
        const writer = ds.writable.getWriter();
        writer.write(compBytes);
        writer.close();
        const outBuf = await new Response(ds.readable).arrayBuffer();
        xmlText = decoder.decode(outBuf);
      } else {
        throw new Error('不支援的 DOCX 壓縮方式');
      }

      const xmlDoc = new DOMParser().parseFromString(xmlText, 'application/xml');
      const paras = xmlDoc.getElementsByTagNameNS('*', 'p');
      const outLines = [];
      for (const p of paras) {
        const texts = p.getElementsByTagNameNS('*', 't');
        let line = '';
        for (const t of texts) line += t.textContent || '';
        if (line.trim()) outLines.push(line.trim());
      }
      return outLines.join('\n');
    }
    ptr += 46 + nameLen + extraLen + commentLen;
  }
  throw new Error('DOCX 中找不到文字內容');
}
