import assert from 'node:assert/strict';
import { test } from 'node:test';
import { bankQuestions } from '../docs/js/parser.js';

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
