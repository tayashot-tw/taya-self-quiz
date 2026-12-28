import assert from 'node:assert/strict';
import { test } from 'node:test';
import { bankExams, bankQuestions } from '../docs/js/parser.js';

test('mock papers and wrong-answer reviews do not inflate source counts or the sampling pool', () => {
  const exams = [{ id: 1, sourceType: 'SCANNED' }, { id: 2, sourceType: 'SAMPLE' }];
  const bank = [{ examId: 1, prompt: '同一題' }, { examId: 2, prompt: '同一題' }];
  const questions = [...bank];
  for (let id = 3; id <= 8; id++) {
    exams.push({ id, sourceType: id % 2 ? 'MOCK' : 'WRONG_REVIEW' });
    questions.push({ examId: id, prompt: '衍生考題' });
    assert.deepEqual(bankQuestions(exams, questions), bank);
  }
  assert.equal(questions.length, 8);
  assert.deepEqual(bankQuestions(exams.slice(2), questions), []);
  assert.deepEqual(bankQuestions([{ id: 1 }], questions), [bank[0]]);
});

test('all original banks stay selectable after 40 newer mocks and reviews', () => {
  const exams = Array.from({ length: 52 }, (_, i) => ({
    id: i + 1, title: '同名題庫',
    sourceType: i === 0 ? 'SAMPLE' : i < 12 ? 'SCANNED' : i % 2 ? 'MOCK' : 'WRONG_REVIEW'
  })).reverse();
  const questions = exams.map(e => ({ examId: e.id, prompt: '題目 ' + e.id }));
  assert.deepEqual(bankExams(exams).map(e => e.id), [12, 11, 10, 9, 8, 7, 6, 5, 4, 3, 2, 1]);
  assert.equal(bankQuestions(exams, questions).length, 12);
  assert.deepEqual(bankQuestions(exams, questions, 1), [questions.at(-1)]);
  for (const id of [13, 52, 99]) assert.deepEqual(bankQuestions(exams, questions, id), []);
  assert.deepEqual(bankExams(exams.slice(0, 40)), []);
  assert.deepEqual(bankExams([{ id: 1 }]), [{ id: 1 }]);
  assert.equal(exams.length, 52);
});
