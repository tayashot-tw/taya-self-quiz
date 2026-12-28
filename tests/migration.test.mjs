import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { DatabaseSync } from 'node:sqlite';
import { test } from 'node:test';

const source = readFileSync(new URL('../app/src/main/java/com/examlens/app/data/db/ExamDatabase.kt', import.meta.url), 'utf8');

function migrate(db, from) {
  const body = source.split('val MIGRATION_' + from + '_' + (from + 1) + ' =')[1].split('\n        }')[0];
  const statements = [...body.matchAll(/db\.execSQL\(("[^"]*"(?:\s*\+\s*"[^"]*")*)\)/g)];
  assert.ok(statements.length);
  for (const [, sql] of statements) db.exec(sql.match(/"[^"]*"/g).map(s => JSON.parse(s)).join(''));
}

test('Room migration SQL preserves original and derived questions, answers and images', () => {
  const db = new DatabaseSync(':memory:');
  try {
    db.exec("CREATE TABLE exams(id INTEGER PRIMARY KEY, sourceType TEXT);" +
      "INSERT INTO exams VALUES(1,'SCANNED'),(2,'SAMPLE'),(3,'MOCK'),(4,'WRONG_REVIEW');" +
      "CREATE TABLE questions(id INTEGER PRIMARY KEY, examId INTEGER, prompt TEXT);" +
      "INSERT INTO questions VALUES(1,1,'甲'),(2,1,'甲'),(3,2,'甲'),(4,3,'乙'),(5,4,'丙');" +
      "CREATE TABLE attempt_answers(id INTEGER PRIMARY KEY, questionId INTEGER);" +
      "INSERT INTO attempt_answers VALUES(1,4);" +
      "CREATE TABLE wrong_records(id INTEGER PRIMARY KEY);");
    migrate(db, 1);
    db.exec("UPDATE questions SET sourceRawText='原文' WHERE id=1;" +
      "UPDATE attempt_answers SET sourceImagePathsJson='[\"photo\"]' WHERE id=1;");
    migrate(db, 2);
    const qs = db.prepare('SELECT * FROM questions ORDER BY id').all();
    assert.deepEqual(qs.map(q => q.prompt), ['甲', '甲', '甲', '乙', '丙']);
    assert.equal(qs[0].sourceRawText, '原文');
    assert.ok(qs.slice(0, 3).every(q => q.originKey?.length === 32));
    assert.equal(new Set(qs.slice(0, 3).map(q => q.originKey)).size, 3);
    assert.ok(qs.slice(3).every(q => q.originKey === null));
    assert.ok(qs.every(q => q.optionOrder === null));
    const answer = db.prepare('SELECT * FROM attempt_answers').get();
    assert.equal(answer.questionId, 4);
    assert.equal(answer.sourceImagePathsJson, '["photo"]');
    assert.equal(answer.originKey, null);
    assert.equal(answer.optionOrder, null);
  } finally {
    db.close();
  }
});
