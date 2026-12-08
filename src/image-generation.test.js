import test from 'node:test';
import assert from 'node:assert/strict';
import { parseGenerateCommand, isGroupChatImageRequest } from './image-generation.js';

test('image requests work with bot names, filler words and natural verbs', () => {
  const cases = [
    ['Generate a boy going to school', 'a boy going to school'],
    ['Spi_tech generate an image of a city at night', 'a city at night'],
    ['Okay generate a city at night', 'a city at night'],
    ['Please create a picture of a cat', 'a cat'],
    ['Draw me a boy going to school', 'a boy going to school'],
    ['Paint a sunset over Lake Victoria', 'a sunset over Lake Victoria'],
    ['Can you show me a city at night?', 'a city at night'],
    ['I want an image of a green sports car', 'a green sports car'],
    ['Make an image of a city at night', 'a city at night']
  ];
  for (const [input, expected] of cases) {
    const parsed = parseGenerateCommand(input);
    assert.equal(parsed.matched, true, input);
    assert.equal(parsed.kind, 'image');
    assert.ok(parsed.prompt.toLowerCase().includes(expected.toLowerCase()), parsed.prompt);
  }
});

test('group-chat screenshot wording is routed to recreation rather than ordinary image generation', () => {
  for (const input of [
    'Spi_tech generate an image of this current group chat',
    'Please make a screenshot of our group conversation',
    'Can you recreate this WhatsApp chat as a picture?',
    'Create an image of the current chat'
  ]) {
    assert.equal(isGroupChatImageRequest(input), true, input);
    assert.equal(parseGenerateCommand(input).kind, 'group_chat');
  }
});

test('non-image writing requests are not mistaken for image generation', () => {
  assert.equal(parseGenerateCommand('Can you generate a summary of this report').matched, false);
  assert.equal(parseGenerateCommand('Make me laugh').matched, false);
});
