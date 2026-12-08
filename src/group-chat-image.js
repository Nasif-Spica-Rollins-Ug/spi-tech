function escapeXml(value) {
  return String(value || '').replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;').replace(/"/g, '&quot;').replace(/'/g, '&apos;');
}

function wrapText(value, maxChars = 48) {
  const words = String(value || '').split(/\s+/).filter(Boolean);
  const lines = [];
  let line = '';
  for (const word of words) {
    if (!line) line = word;
    else if ((line + ' ' + word).length <= maxChars) line += ' ' + word;
    else { lines.push(line); line = word; }
  }
  if (line) lines.push(line);
  return lines.length ? lines.slice(0, 8) : [''];
}

function formatTime(value) {
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return '';
  return new Intl.DateTimeFormat('en-UG', { timeZone: 'Africa/Kampala', hour: '2-digit', minute: '2-digit' }).format(date);
}

export function buildGroupChatSvg({ groupName = 'WhatsApp group', messages = [] } = {}) {
  const selected = (Array.isArray(messages) ? messages : []).slice(-12);
  const width = 960;
  let y = 250;
  const body = selected.map((message) => {
    const isBot = message?.role === 'bot';
    const speaker = escapeXml(message?.speaker || (isBot ? 'Spi_tech' : 'Group member'));
    const content = String(message?.text || '').slice(0, 1000);
    const lines = wrapText(content);
    const bubbleWidth = 760;
    const x = isBot ? 164 : 36;
    const height = 64 + lines.length * 31;
    const fill = isBot ? '#075e54' : '#202c33';
    const textLines = lines.map((line, lineIndex) =>
      '<text x="' + (x + 24) + '" y="' + (y + 69 + lineIndex * 31) + '" font-size="25" fill="#f2f5f6">' + escapeXml(line) + '</text>'
    ).join('');
    const timestamp = escapeXml(formatTime(message?.timestamp));
    const block = '<rect x="' + x + '" y="' + y + '" width="' + bubbleWidth + '" height="' + height + '" rx="22" fill="' + fill + '"/>' +
      '<text x="' + (x + 24) + '" y="' + (y + 36) + '" font-size="20" font-weight="700" fill="' + (isBot ? '#9fe8d5' : '#8bd4f0') + '">' + speaker + '</text>' +
      textLines +
      '<text x="' + (x + bubbleWidth - 22) + '" y="' + (y + height - 13) + '" text-anchor="end" font-size="15" fill="#b8c5ca">' + timestamp + '</text>';
    y += height + 18;
    return block;
  }).join('');
  const height = Math.max(620, y + 110);
  const title = escapeXml(groupName).slice(0, 80);
  return '<svg xmlns="http://www.w3.org/2000/svg" width="' + width + '" height="' + height + '" viewBox="0 0 ' + width + ' ' + height + '">' +
    '<rect width="100%" height="100%" fill="#0b141a"/>' +
    '<rect width="' + width + '" height="205" fill="#202c33"/>' +
    '<circle cx="76" cy="78" r="38" fill="#075e54"/><text x="76" y="89" text-anchor="middle" font-size="34" fill="#ffffff">G</text>' +
    '<text x="140" y="70" font-size="32" font-weight="700" fill="#ffffff">' + title + '</text>' +
    '<text x="140" y="112" font-size="20" fill="#c8d2d7">Recent group conversation</text>' +
    '<rect x="28" y="145" width="904" height="38" rx="12" fill="#5a3a13"/>' +
    '<text x="480" y="171" text-anchor="middle" font-size="18" font-weight="700" fill="#ffe0a3">GENERATED RECREATION • NOT A REAL SCREENSHOT</text>' +
    body +
    '<text x="480" y="' + (height - 35) + '" text-anchor="middle" font-size="17" fill="#91a3aa">Made from recent messages available to Spi_tech • Kampala time</text>' +
    '</svg>';
}

export async function renderGroupChatImage(options = {}) {
  const svg = buildGroupChatSvg(options);
  const module = await import('sharp');
  const sharp = module.default || module;
  return sharp(Buffer.from(svg)).png().toBuffer();
}
