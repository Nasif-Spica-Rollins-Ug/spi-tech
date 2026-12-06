const pendingWelcomes = new Map();

export function formatGroupWelcome(members = []) {
  const unique = new Map();
  for (const member of members) {
    const jid = typeof member === "string" ? member : member?.jid;
    if (!jid || typeof jid !== "string" || unique.has(jid)) continue;
    const name = typeof member === "string" ? jid.split("@")[0] : String(member.name || jid.split("@")[0]).trim();
    unique.set(jid, name || jid.split("@")[0]);
  }
  const entries = [...unique.entries()];
  if (!entries.length) return null;
  const mentions = entries.map(([jid]) => jid);
  const lines = entries.map(([jid, name]) => {
    const fallback = jid.split("@")[0];
    return "• @" + fallback + (name && name !== fallback ? " (" + name + ")" : "");
  });
  return {
    text: "Welcome to the group! " + (entries.length === 1 ? "We’re glad you’re here:" : "We’re glad you’re here:") +
      "\n" + lines.join("\n") +
      "\n\nPlease check the group description and follow the admins’ guidelines. Have a good time with everyone!",
    mentions
  };
}

export function queueGroupWelcome(sock, groupId, members, delayMs = 1800) {
  if (!sock || !groupId || !Array.isArray(members) || !members.length) return false;
  let entry = pendingWelcomes.get(groupId);
  if (!entry) {
    entry = { members: new Map(), timer: null };
    pendingWelcomes.set(groupId, entry);
  }
  for (const member of members) {
    const jid = typeof member === "string" ? member : member?.jid;
    if (!jid || typeof jid !== "string") continue;
    const name = typeof member === "string" ? "" : String(member.name || "").trim();
    if (!entry.members.has(jid)) entry.members.set(jid, { jid, name });
  }
  if (!entry.timer) {
    entry.timer = setTimeout(async () => {
      pendingWelcomes.delete(groupId);
      const payload = formatGroupWelcome([...entry.members.values()]);
      if (!payload) return;
      try {
        await sock.sendMessage(groupId, payload);
      } catch (error) {
        console.error("Spi_tech group welcome could not be sent:", error?.message || error);
      }
    }, Math.max(0, Number(delayMs) || 0));
    entry.timer.unref?.();
  }
  return true;
}
