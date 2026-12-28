import { test } from 'node:test';
import assert from 'node:assert/strict';
import { projectCorrection, legacyOrder, buildOfflineMockDrafts } from '../docs/js/parser.js';

const bank = {
  type: 'MULTIPLE_CHOICE', prompt: '原題', options: ['甲', '乙', '丙'],
  correctAnswer: 'B', explanation: '解析', keywords: [], originKey: 'root', sourceRawText: '原文'
};
const copy = { ...bank, options: ['丙', '甲', '乙'], optionOrder: 'CAB', correctAnswer: 'C' };

test('shuffled correction updates the right original slots and preserves source data', () => {
  const draft = { ...copy, prompt: '更正', correctAnswer: 'B', options: ['丙', '丁', '乙'], explanation: '新' };
  const { original, order } = projectCorrection(copy, draft, bank);
  assert.deepEqual(original, { ...bank, prompt: '更正', correctAnswer: 'A', options: ['丁', '乙', '丙'], explanation: '新' });
  assert.equal(order, 'CAB');
});

test('multiple selections map by position even with duplicate labels', () => {
  const before = { ...copy, type: 'MULTI_SELECT', options: ['甲', '甲', '乙'] };
  const { original } = projectCorrection(before, { ...before, correctAnswer: 'A,B' },
    { ...bank, type: before.type, options: ['甲', '乙', '甲'] });
  assert.equal(original.correctAnswer, 'A,C');
});

test('newer corrections in the bank survive unrelated changes in an older copy', () => {
  const newer = { ...bank, prompt: '已修正', correctAnswer: 'C', options: ['丁', '乙', '丙'] };
  const { original } = projectCorrection(copy, { ...copy, explanation: '修改' }, newer);
  assert.deepEqual(original, { ...newer, explanation: '修改' });
});

test('nested mock generation retains original positions', () => {
  const [next] = buildOfflineMockDrafts([copy], {
    targetCount: 1, allowedTypes: new Set([bank.type]), shuffleOptions: true
  });
  assert.equal(next.originKey, bank.originKey);
  assert.equal(next.optionOrder, next.options.map(o => 'ABC'[bank.options.indexOf(o)]).join(''));
  assert.equal(next.optionOrder['ABC'.indexOf(next.correctAnswer)], bank.correctAnswer);
});

test('ambiguous legacy choices and damaged mappings cannot overwrite the bank', () => {
  assert.equal(legacyOrder(copy, bank), 'CAB');
  assert.equal(legacyOrder(copy, { ...bank, sourceRawText: '其他' }), null);
  assert.equal(legacyOrder(copy, { ...bank, options: ['甲', '乙', '乙'] }), null);
  assert.equal(projectCorrection({ ...copy, optionOrder: 'CCA' }, copy, bank), null);
  assert.equal(projectCorrection(copy, { ...copy, correctAnswer: 'D' }, bank), null);
});
