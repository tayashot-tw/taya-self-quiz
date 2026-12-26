// 100% Local IndexedDB Storage for ExamLens PWA (Zero Backend, Zero Cloud Upload)

const DB_NAME = 'ExamLensLocalDB';
const DB_VERSION = 1;

function openDb() {
  return new Promise((resolve, reject) => {
    const req = indexedDB.open(DB_NAME, DB_VERSION);
    req.onupgradeneeded = (e) => {
      const db = e.target.result;
      if (!db.objectStoreNames.contains('exams')) {
        db.createObjectStore('exams', { keyPath: 'id', autoIncrement: true });
      }
      if (!db.objectStoreNames.contains('questions')) {
        const qs = db.createObjectStore('questions', { keyPath: 'id', autoIncrement: true });
        qs.createIndex('examId', 'examId', { unique: false });
      }
      if (!db.objectStoreNames.contains('attempts')) {
        db.createObjectStore('attempts', { keyPath: 'id', autoIncrement: true });
      }
      if (!db.objectStoreNames.contains('attemptAnswers')) {
        const aa = db.createObjectStore('attemptAnswers', { keyPath: 'id', autoIncrement: true });
        aa.createIndex('attemptId', 'attemptId', { unique: false });
      }
      if (!db.objectStoreNames.contains('wrongRecords')) {
        const wr = db.createObjectStore('wrongRecords', { keyPath: 'id', autoIncrement: true });
        wr.createIndex('fingerprint', 'fingerprint', { unique: true });
      }
    };
    req.onsuccess = () => resolve(req.result);
    req.onerror = () => reject(req.error);
  });
}

function txRun(storeNames, mode, fn) {
  return openDb().then(
    (db) =>
      new Promise((resolve, reject) => {
        const tx = db.transaction(storeNames, mode);
        let result;
        tx.oncomplete = () => resolve(result);
        tx.onerror = () => reject(tx.error);
        Promise.resolve(fn(tx))
          .then((r) => { result = r; })
          .catch(reject);
      })
  );
}

function reqPromise(req) {
  return new Promise((resolve, reject) => {
    req.onsuccess = () => resolve(req.result);
    req.onerror = () => reject(req.error);
  });
}

export function fingerprintOf(type, prompt) {
  const norm = (prompt || '')
    .toLowerCase()
    .replace(/[\s\p{P}，。！？、：；（）【】「」『』]/gu, '');
  return `${type}:${norm}`;
}

export const LocalDB = {
  async getAll(storeName) {
    return txRun([storeName], 'readonly', (tx) => reqPromise(tx.objectStore(storeName).getAll()));
  },

  async getExam(examId) {
    return txRun(['exams'], 'readonly', (tx) => reqPromise(tx.objectStore('exams').get(examId)));
  },

  async getQuestionsForExam(examId) {
    const list = await txRun(['questions'], 'readonly', (tx) =>
      reqPromise(tx.objectStore('questions').index('examId').getAll(examId))
    );
    return list.sort((a, b) => (a.orderIndex - b.orderIndex) || (a.id - b.id));
  },

  async saveExamWithDrafts({ title, subject, sourceType, drafts, timeLimitMinutes = 0 }) {
    return txRun(['exams', 'questions'], 'readwrite', async (tx) => {
      const examId = await reqPromise(
        tx.objectStore('exams').add({
          title: (title || '').trim() || '未命名考卷',
          subject: (subject || '').trim() || '一般科目',
          sourceType: sourceType || 'SCANNED',
          createdAt: Date.now(),
          timeLimitMinutes
        })
      );
      const qStore = tx.objectStore('questions');
      for (let i = 0; i < drafts.length; i++) {
        const d = drafts[i];
        await reqPromise(
          qStore.add({
            examId,
            orderIndex: i,
            type: d.type,
            prompt: (d.prompt || '').trim(),
            options: (d.options || []).map((o) => o.trim()).filter(Boolean),
            correctAnswer: (d.correctAnswer || '').trim(),
            keywords: (d.keywords || []).map((k) => k.trim()).filter(Boolean),
            explanation: (d.explanation || '').trim(),
            sourceImages: d.sourceImages || [],
            sourceRawText: d.sourceRawText || ''
          })
        );
      }
      return examId;
    });
  },

  async appendDraftsToExam(examId, drafts) {
    const existing = await this.getQuestionsForExam(examId);
    const startOrder = existing.length ? Math.max(...existing.map((q) => q.orderIndex || 0)) + 1 : 0;
    return txRun(['questions'], 'readwrite', async (tx) => {
      const qStore = tx.objectStore('questions');
      for (let i = 0; i < drafts.length; i++) {
        const d = drafts[i];
        await reqPromise(
          qStore.add({
            examId,
            orderIndex: startOrder + i,
            type: d.type,
            prompt: (d.prompt || '').trim(),
            options: (d.options || []).map((o) => o.trim()).filter(Boolean),
            correctAnswer: (d.correctAnswer || '').trim(),
            keywords: (d.keywords || []).map((k) => k.trim()).filter(Boolean),
            explanation: (d.explanation || '').trim(),
            sourceImages: d.sourceImages || [],
            sourceRawText: d.sourceRawText || ''
          })
        );
      }
      return drafts.length;
    });
  },

  async updateQuestion(question) {
    return txRun(['questions'], 'readwrite', (tx) => reqPromise(tx.objectStore('questions').put(question)));
  },

  async deleteQuestion(questionId) {
    return txRun(['questions'], 'readwrite', (tx) => reqPromise(tx.objectStore('questions').delete(questionId)));
  },

  async updateExam(exam) {
    return txRun(['exams'], 'readwrite', (tx) => reqPromise(tx.objectStore('exams').put(exam)));
  },

  async deleteExam(examId) {
    const qs = await this.getQuestionsForExam(examId);
    return txRun(['exams', 'questions'], 'readwrite', async (tx) => {
      await reqPromise(tx.objectStore('exams').delete(examId));
      const qStore = tx.objectStore('questions');
      for (const q of qs) {
        await reqPromise(qStore.delete(q.id));
      }
    });
  },

  async saveGradedAttempt({ exam, startedAt, results, usedAiGrading }) {
    const finishedAt = Date.now();
    const total = results.length;
    const correctCount = results.filter((r) => r.isCorrect).length;
    const earnedPoints = results.reduce((sum, r) => sum + r.scoreRatio * 100, 0) / Math.max(total, 1);
    const percentage = Math.max(0, Math.min(100, Math.round(earnedPoints)));

    return txRun(['attempts', 'attemptAnswers', 'wrongRecords'], 'readwrite', async (tx) => {
      const attemptId = await reqPromise(
        tx.objectStore('attempts').add({
          examId: exam.id,
          examTitle: exam.title,
          startedAt,
          finishedAt,
          totalQuestions: total,
          correctCount,
          earnedPoints,
          percentage,
          usedAiGrading: !!usedAiGrading
        })
      );

      const aaStore = tx.objectStore('attemptAnswers');
      const wrStore = tx.objectStore('wrongRecords');
      const wrIndex = wrStore.index('fingerprint');

      for (let i = 0; i < results.length; i++) {
        const r = results[i];
        const q = r.question;
        await reqPromise(
          aaStore.add({
            attemptId,
            questionId: q.id,
            questionOrder: i,
            questionType: q.type,
            prompt: q.prompt,
            options: q.options || [],
            correctAnswer: q.correctAnswer,
            keywords: q.keywords || [],
            explanation: q.explanation || '',
            userAnswer: r.userAnswer,
            scoreRatio: r.scoreRatio,
            isCorrect: r.isCorrect,
            feedback: r.feedback,
            answeredAt: finishedAt,
            sourceImages: q.sourceImages || [],
            sourceRawText: q.sourceRawText || ''
          })
        );

        if (!r.isCorrect) {
          const fp = fingerprintOf(q.type, q.prompt);
          const existing = await reqPromise(wrIndex.get(fp));
          if (existing) {
            await reqPromise(
              wrStore.put({
                ...existing,
                options: q.options || [],
                correctAnswer: q.correctAnswer,
                keywords: q.keywords || [],
                explanation: q.explanation || existing.explanation,
                lastUserAnswer: r.userAnswer,
                sourceExamTitle: exam.title,
                wrongCount: (existing.wrongCount || 1) + 1,
                lastWrongAt: finishedAt,
                mastered: false,
                sourceImages: (q.sourceImages && q.sourceImages.length) ? q.sourceImages : existing.sourceImages,
                sourceRawText: q.sourceRawText || existing.sourceRawText
              })
            );
          } else {
            await reqPromise(
              wrStore.add({
                fingerprint: fp,
                questionType: q.type,
                prompt: q.prompt,
                options: q.options || [],
                correctAnswer: q.correctAnswer,
                keywords: q.keywords || [],
                explanation: q.explanation || '',
                lastUserAnswer: r.userAnswer,
                sourceExamTitle: exam.title,
                wrongCount: 1,
                lastWrongAt: finishedAt,
                mastered: false,
                sourceImages: q.sourceImages || [],
                sourceRawText: q.sourceRawText || ''
              })
            );
          }
        }
      }
      return attemptId;
    });
  },

  async getAttemptWithAnswers(attemptId) {
    const attempt = await txRun(['attempts'], 'readonly', (tx) => reqPromise(tx.objectStore('attempts').get(attemptId)));
    if (!attempt) return null;
    const answers = await txRun(['attemptAnswers'], 'readonly', (tx) =>
      reqPromise(tx.objectStore('attemptAnswers').index('attemptId').getAll(attemptId))
    );
    answers.sort((a, b) => a.questionOrder - b.questionOrder);
    return { attempt, answers };
  },

  async correctQuestionFromResult(attempt, answer, draft, reGraded) {
    return txRun(['questions', 'wrongRecords', 'attemptAnswers', 'attempts'], 'readwrite', async (tx) => {
      const qStore = tx.objectStore('questions');
      const bankQ = await reqPromise(qStore.get(answer.questionId));
      if (bankQ) {
        await reqPromise(
          qStore.put({
            ...bankQ,
            type: draft.type,
            prompt: draft.prompt.trim(),
            options: draft.options || [],
            correctAnswer: draft.correctAnswer.trim(),
            keywords: draft.keywords || [],
            explanation: (draft.explanation || '').trim()
          })
        );
      }

      const wrStore = tx.objectStore('wrongRecords');
      const oldFp = fingerprintOf(answer.questionType, answer.prompt);
      const newFp = fingerprintOf(draft.type, draft.prompt.trim());
      const existingWr = await reqPromise(wrStore.index('fingerprint').get(oldFp));
      if (existingWr) {
        if (reGraded.isCorrect) {
          await reqPromise(wrStore.delete(existingWr.id));
        } else {
          await reqPromise(
            wrStore.put({
              ...existingWr,
              fingerprint: newFp,
              questionType: draft.type,
              prompt: draft.prompt.trim(),
              options: draft.options || [],
              correctAnswer: draft.correctAnswer.trim(),
              keywords: draft.keywords || [],
              explanation: (draft.explanation || '').trim()
            })
          );
        }
      }

      const aaStore = tx.objectStore('attemptAnswers');
      await reqPromise(
        aaStore.put({
          ...answer,
          questionType: draft.type,
          prompt: draft.prompt.trim(),
          options: draft.options || [],
          correctAnswer: draft.correctAnswer.trim(),
          keywords: draft.keywords || [],
          explanation: (draft.explanation || '').trim(),
          scoreRatio: reGraded.scoreRatio,
          isCorrect: reGraded.isCorrect,
          feedback: reGraded.feedback
        })
      );

      const allAns = await reqPromise(aaStore.index('attemptId').getAll(attempt.id));
      allAns.sort((a, b) => a.questionOrder - b.questionOrder);
      const total = Math.max(allAns.length, 1);
      const correctCount = allAns.filter((a) => a.isCorrect).length;
      const earnedPoints = allAns.reduce((s, a) => s + a.scoreRatio * 100, 0) / total;
      const updatedAttempt = {
        ...attempt,
        correctCount,
        earnedPoints,
        percentage: Math.max(0, Math.min(100, Math.round(earnedPoints)))
      };
      await reqPromise(tx.objectStore('attempts').put(updatedAttempt));
      return { attempt: updatedAttempt, answers: allAns };
    });
  },

  async getRecentWrongCandidates(recentCount, allowedTypes, excludeMastered) {
    const [attempts, allAnswers, wrongRecords] = await Promise.all([
      this.getAll('attempts'),
      this.getAll('attemptAnswers'),
      this.getAll('wrongRecords')
    ]);
    attempts.sort((a, b) => b.finishedAt - a.finishedAt);
    const selectedAttempts = recentCount > 0 ? attempts.slice(0, recentCount) : attempts;
    const idSet = new Set(selectedAttempts.map((a) => a.id));
    const masteredSet = new Set(
      excludeMastered ? wrongRecords.filter((w) => w.mastered).map((w) => w.fingerprint) : []
    );

    const wrongAns = allAnswers
      .filter((a) => idSet.has(a.attemptId) && !a.isCorrect && allowedTypes.has(a.questionType))
      .sort((a, b) => b.answeredAt - a.answeredAt);

    const seen = new Map();
    for (const a of wrongAns) {
      const fp = fingerprintOf(a.questionType, a.prompt);
      if (excludeMastered && masteredSet.has(fp)) continue;
      if (!seen.has(fp)) {
        seen.set(fp, {
          type: a.questionType,
          prompt: a.prompt,
          options: a.options || [],
          correctAnswer: a.correctAnswer,
          keywords: a.keywords || [],
          explanation: a.explanation || '',
          sourceImages: a.sourceImages || [],
          sourceRawText: a.sourceRawText || ''
        });
      }
    }
    return Array.from(seen.values());
  },

  async toggleWrongMastered(record) {
    return txRun(['wrongRecords'], 'readwrite', (tx) =>
      reqPromise(tx.objectStore('wrongRecords').put({ ...record, mastered: !record.mastered }))
    );
  },

  async deleteWrongRecord(id) {
    return txRun(['wrongRecords'], 'readwrite', (tx) => reqPromise(tx.objectStore('wrongRecords').delete(id)));
  },

  async clearAll() {
    return txRun(['exams', 'questions', 'attempts', 'attemptAnswers', 'wrongRecords'], 'readwrite', async (tx) => {
      for (const s of ['exams', 'questions', 'attempts', 'attemptAnswers', 'wrongRecords']) {
        await reqPromise(tx.objectStore(s).clear());
      }
    });
  },

  async exportBackupJson({ selectedExamIds = null, includeWrongRecords = true } = {}) {
    const [allExams, allQuestions, attempts, attemptAnswers, allWrongs] = await Promise.all([
      this.getAll('exams'),
      this.getAll('questions'),
      this.getAll('attempts'),
      this.getAll('attemptAnswers'),
      this.getAll('wrongRecords')
    ]);
    const idSet = selectedExamIds ? new Set(selectedExamIds) : null;
    const exams = idSet ? allExams.filter((e) => idSet.has(e.id)) : allExams;
    const examIdSet = new Set(exams.map((e) => e.id));
    const questions = allQuestions.filter((q) => examIdSet.has(q.examId));
    const wrongRecords = includeWrongRecords ? allWrongs : [];
    const filteredAttempts = idSet ? attempts.filter((a) => examIdSet.has(a.examId)) : attempts;
    const attemptIdSet = new Set(filteredAttempts.map((a) => a.id));
    const filteredAttemptAnswers = idSet ? attemptAnswers.filter((aa) => attemptIdSet.has(aa.attemptId)) : attemptAnswers;
    return JSON.stringify(
      {
        app: 'TayaSelfQuiz',
        version: '1.7.2',
        includesImages: true,
        exportedAt: Date.now(),
        exams,
        questions,
        attempts: filteredAttempts,
        attemptAnswers: filteredAttemptAnswers,
        wrongRecords
      },
      null,
      2
    );
  },

  async importBackupJson(jsonText) {
    const data = JSON.parse(jsonText);
    if (!data || !Array.isArray(data.exams) || !Array.isArray(data.questions)) {
      throw new Error('無效的題庫備份檔格式');
    }
    let importedExams = 0;
    for (const ex of data.exams) {
      const qs = data.questions.filter((q) => q.examId === ex.id);
      if (qs.length > 0) {
        await this.saveExamWithDrafts({
          title: ex.title,
          subject: ex.subject,
          sourceType: ex.sourceType || 'SCANNED',
          drafts: qs,
          timeLimitMinutes: ex.timeLimitMinutes || 0
        });
        importedExams++;
      }
    }
    return importedExams;
  },

  async importBackupZip(arrayBuffer) {
    const entries = await unzipEntries(new Uint8Array(arrayBuffer));
    const jsonBytes = entries.get('backup.json');
    if (!jsonBytes) {
      throw new Error('無效的壓縮備份檔（找不到 backup.json）');
    }
    const data = JSON.parse(new TextDecoder('utf-8').decode(jsonBytes));
    if (!data || !Array.isArray(data.exams) || !Array.isArray(data.questions)) {
      throw new Error('無效的題庫備份內容');
    }

    const imgDataUrlCache = new Map();
    const resolveImageEntries = (entryNames) => {
      if (!Array.isArray(entryNames)) return [];
      const list = [];
      for (const name of entryNames) {
        if (!imgDataUrlCache.has(name)) {
          const raw = entries.get(name);
          if (!raw) continue;
          const lower = name.toLowerCase();
          const mime = lower.endsWith('.png') ? 'image/png' : lower.endsWith('.webp') ? 'image/webp' : 'image/jpeg';
          const baseName = name.split('/').pop() || '';
          imgDataUrlCache.set(name, {
            isCrop: baseName.startsWith('qcrop_'),
            dataUrl: `data:${mime};base64,${uint8ToBase64(raw)}`
          });
        }
        const cached = imgDataUrlCache.get(name);
        if (cached) list.push(cached);
      }
      return list;
    };

    let importedExams = 0;
    let importedQuestions = 0;
    for (const ex of data.exams) {
      const qs = data.questions
        .filter((q) => q.examId === ex.id)
        .sort((a, b) => (a.orderIndex || 0) - (b.orderIndex || 0))
        .map((q) => ({
          ...q,
          sourceImages: (q.sourceImages && q.sourceImages.length)
            ? q.sourceImages
            : resolveImageEntries(q.sourceImageEntries)
        }));
      if (qs.length > 0) {
        await this.saveExamWithDrafts({
          title: ex.title,
          subject: ex.subject,
          sourceType: ex.sourceType || 'SCANNED',
          drafts: qs,
          timeLimitMinutes: ex.timeLimitMinutes || 0
        });
        importedExams++;
        importedQuestions += qs.length;
      }
    }
    return { examCount: importedExams, questionCount: importedQuestions, imageCount: imgDataUrlCache.size };
  },

  async createSampleExam() {
    const drafts = [
      {
        type: 'TRUE_FALSE',
        prompt: '地球繞著太陽公轉一圈大約需要 365 天。',
        correctAnswer: 'O',
        explanation: '地球公轉週期約為 365.2422 天，因此每四年會有一次閏年。'
      },
      {
        type: 'TRUE_FALSE',
        prompt: '聲音在真空中也能像光一樣快速傳播。',
        correctAnswer: 'X',
        explanation: '聲音屬於力學波，需要介質才能傳播，無法在真空中傳播。'
      },
      {
        type: 'MULTIPLE_CHOICE',
        prompt: '下列哪一種氣體在地球大氣中所佔的體積比例最高？',
        options: ['氧氣', '氮氣', '二氧化碳', '氬氣'],
        correctAnswer: 'B',
        explanation: '乾燥空氣中氮氣約佔 78%，氧氣約佔 21%。'
      },
      {
        type: 'MULTI_SELECT',
        prompt: '（多選題）下列哪些屬於常見的再生能源？',
        options: ['太陽能', '燃煤發電', '風力發電', '地熱能', '天然氣'],
        correctAnswer: 'A,C,D',
        explanation: '太陽能、風力與地熱皆可自然再生；燃煤與天然氣屬於化石燃料。'
      },
      {
        type: 'FILL_IN_BLANK',
        prompt: '水在標準一大氣壓下的沸點是 ____ 度C，冰點是 ____ 度C。',
        correctAnswer: '100, 0',
        keywords: ['100', '0'],
        explanation: '標準一大氣壓下純水沸點 100°C、冰點 0°C。'
      },
      {
        type: 'SHORT_ANSWER',
        prompt: '請簡述為什麼高山上煮水比較容易沸騰，但食物卻比較不容易煮熟？',
        correctAnswer: '高山氣壓較低，水的沸點會下降（不到100度就沸騰），因此水溫不夠高，食物不容易煮熟。',
        keywords: ['氣壓', '沸點', '下降', '溫度'],
        explanation: '海拔越高大氣壓力越低，水的沸點隨氣壓降低而下降。'
      }
    ];
    return this.saveExamWithDrafts({
      title: '自然常識範例考卷（含五大題型）',
      subject: '自然與生活科技',
      sourceType: 'SAMPLE',
      drafts,
      timeLimitMinutes: 15
    });
  }
};

function uint8ToBase64(bytes) {
  let binary = '';
  const chunk = 0x8000;
  for (let i = 0; i < bytes.length; i += chunk) {
    binary += String.fromCharCode.apply(null, bytes.subarray(i, i + chunk));
  }
  return btoa(binary);
}

async function unzipEntries(bytes) {
  const dv = new DataView(bytes.buffer, bytes.byteOffset, bytes.byteLength);
  let eocd = -1;
  const minPos = Math.max(0, bytes.length - 65557);
  for (let i = bytes.length - 22; i >= minPos; i--) {
    if (dv.getUint32(i, true) === 0x06054b50) {
      eocd = i;
      break;
    }
  }
  if (eocd < 0) throw new Error('無法讀取 ZIP 壓縮檔標頭');

  const cdCount = dv.getUint16(eocd + 10, true);
  let pos = dv.getUint32(eocd + 16, true);
  const decoder = new TextDecoder('utf-8');
  const map = new Map();

  for (let i = 0; i < cdCount; i++) {
    if (pos + 46 > bytes.length || dv.getUint32(pos, true) !== 0x02014b50) break;
    const method = dv.getUint16(pos + 10, true);
    const compSize = dv.getUint32(pos + 20, true);
    const nameLen = dv.getUint16(pos + 28, true);
    const extraLen = dv.getUint16(pos + 30, true);
    const commentLen = dv.getUint16(pos + 32, true);
    const localOffset = dv.getUint32(pos + 42, true);
    const name = decoder.decode(bytes.subarray(pos + 46, pos + 46 + nameLen)).replace(/\\/g, '/').replace(/^\/+/, '');
    pos += 46 + nameLen + extraLen + commentLen;

    if (name.endsWith('/') || name.includes('..')) continue;
    if (localOffset + 30 > bytes.length || dv.getUint32(localOffset, true) !== 0x04034b50) continue;
    const lhNameLen = dv.getUint16(localOffset + 26, true);
    const lhExtraLen = dv.getUint16(localOffset + 28, true);
    const dataStart = localOffset + 30 + lhNameLen + lhExtraLen;
    const compSlice = bytes.subarray(dataStart, dataStart + compSize);

    if (method === 0) {
      map.set(name, compSlice);
    } else if (method === 8) {
      if (typeof DecompressionStream === 'undefined') {
        throw new Error('此瀏覽器版本不支援解壓縮 ZIP，請更新瀏覽器或改用 .json 備份檔');
      }
      const ds = new DecompressionStream('deflate-raw');
      const decompressed = await new Response(new Blob([compSlice]).stream().pipeThrough(ds)).arrayBuffer();
      map.set(name, new Uint8Array(decompressed));
    }
  }
  return map;
}
