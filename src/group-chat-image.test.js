import test from 'node:test';
import assert from 'node:assert/strict';
import { buildGroupChatSvg } from './group-chat-image.js';

test('group chat recreation contains the real group name, visible messages and a clear authenticity label', () => {
  const svg = buildGroupChatSvg({
    groupName: 'SUB_0',
    messages: [
      { speaker: 'Nasif', text: 'Good morning everyone', timestamp: Date.now(), role: 'member' },
      { speaker: 'Spi_tech', text: 'Morning! 😊', timestamp: Date.now(), role: 'bot' }
    ]
  });
  assert.match(svg, /SUB_0/);
  assert.match(svg, /Good morning everyone/);
  assert.match(svg, /GENERATED RECREATION/);
  assert.match(svg, /NOT A REAL SCREENSHOT/);
  assert.match(svg, /Spi_tech/);
});

test('SVG rendering escapes message text instead of treating it as markup', () => {
  const svg = buildGroupChatSvg({ groupName: 'Test & group', messages: [{ speaker: 'Member', text: '<script>alert(1)</script>' }] });
  assert.match(svg, /&lt;script&gt;/);
  assert.doesNotMatch(svg, /<script>/);
});
