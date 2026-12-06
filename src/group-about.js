export const GROUP_ABOUT_ANSWER = [
  "I’m here to support the group, not replace its people or admins.",
  "",
  "I can help answer questions when someone addresses me, keep track of group participation, welcome new members, remember short notes the admins choose to save, learn useful group context, and apply the group’s approved rules where moderation is enabled.",
  "",
  "I can also provide group-wide activity totals, summaries and event reminders. Detailed leaderboards, phone-number details, monthly reports and protection signals are reserved for group admins. I don’t make decisions for the group, take sides, or replace human judgement.",
  "",
  "I respect the group’s quiet time: when you put me to sleep, I keep approved background group-management work running but stop joining the conversation until someone explicitly wakes me."
].join("\n");

export function isGroupAboutQuestion(text) {
  const value = String(text || "").trim().toLowerCase().replace(/[’]/g, "'");
  if (!value) return false;
  return /\b(?:what(?:'s| is) your (?:use|purpose|role)|what do you do (?:here|in (?:this|our|the) group)|why are you (?:here|in (?:this|our|the) group)|what are you here for|how can you help (?:us|the group)|what can you do (?:for us|in (?:this|our|the) group))\b/.test(value);
}
