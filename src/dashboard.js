import { timingSafeEqual } from 'node:crypto';
import {
  getBotSettings,
  updateBotSettings,
  getGroupActivityStats,
  getMineMonitoringSummary,
  getMineArchiveSummary,
  listMineArchiveMessages,
  deleteMineArchiveMessages,
  getMineArchiveMedia,
  getGroupProfile,
  isGroupEnabled
} from './store.js';
import { isMineTestModeActive } from './mine-experience.js';
import { getAutonomyStatus, updateAutonomyControls } from './autonomy-engine.js';

export function dashboardTokenMatches(candidate, expected) {
  if (typeof candidate !== 'string' || typeof expected !== 'string' || !expected) return false;
  const left = Buffer.from(candidate);
  const right = Buffer.from(expected);
  return left.length === right.length && timingSafeEqual(left, right);
}

export function validateDashboardSettings(input = {}) {
  if (!input || typeof input !== 'object' || Array.isArray(input)) return null;
  const allowed = new Set(['groupsEnabled', 'privateEnabled', 'aiMode']);
  if (Object.keys(input).some((key) => !allowed.has(key))) return null;
  const result = {};
  for (const key of ['groupsEnabled', 'privateEnabled']) {
    if (Object.hasOwn(input, key)) {
      if (typeof input[key] !== 'boolean') return null;
      result[key] = input[key];
    }
  }
  if (Object.hasOwn(input, 'aiMode')) {
    if (!['auto', 'groq', 'gemini'].includes(input.aiMode)) return null;
    result.aiMode = input.aiMode;
  }
  return Object.keys(result).length ? result : null;
}

const DASHBOARD_HTML = `<!doctype html>
<html lang="en">
<head>
<meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>Spi_tech Control Room</title>
<style>
:root{color-scheme:dark;font-family:Inter,system-ui,sans-serif;background:#0b1220;color:#e5edf8}
body{margin:0;padding:24px;max-width:1100px;margin-inline:auto}
h1{margin:0 0 6px;font-size:28px}.muted{color:#9aabc2}
header,.panel{background:#131f32;border:1px solid #263750;border-radius:14px;padding:18px;margin:14px 0}
.row{display:flex;gap:12px;flex-wrap:wrap;align-items:center}
input,select,button{font:inherit;border-radius:8px;border:1px solid #3a506d;padding:10px;background:#0c1728;color:#e5edf8}
button{cursor:pointer;background:#1e4772}button:hover{background:#285b8f}
.grid{display:grid;grid-template-columns:repeat(auto-fit,minmax(160px,1fr));gap:10px}
.metric{background:#0c1728;border-radius:10px;padding:14px}.metric strong{display:block;font-size:22px;margin-top:5px}
table{width:100%;border-collapse:collapse;margin-top:12px}th,td{text-align:left;padding:10px;border-bottom:1px solid #293b54}
.status{font-weight:600}.error{color:#ff9b9b}.ok{color:#85e0b0}
@media(max-width:600px){body{padding:12px}table{font-size:13px}th,td{padding:7px}}
</style>
</head>
<body>
<header><div class="row" style="justify-content:space-between"><div><h1>Spi_tech Control Room</h1><div class="muted">Private owner dashboard</div></div><button id="refresh">Refresh</button></div>
<p class="muted">Enter your dashboard access token. It is held only in this page's memory and is not saved in the browser.</p>
<div class="row"><input id="token" type="password" autocomplete="off" placeholder="OWNER_DASHBOARD_TOKEN" style="flex:1;min-width:220px"><button id="connect">Connect</button></div><p id="status" class="status muted">Not connected</p></header>
<section class="grid" id="metrics"></section><section class="panel"><h2>Mine monitoring</h2><div class="grid" id="mineMetrics"></div><p class="muted" id="mineLastEvent">No Mine events recorded.</p><div id="mineEvents" class="muted"></div></section>
<section class="panel"><h2>Mine full-chat archive</h2><p class="muted">Encrypted message and media archive. Nothing is automatically deleted.</p><div class="grid" id="archiveMetrics"></div><div class="row"><label>Conversation <select id="archivePersona"><option value="girlfriend">Spi_girl</option><option value="test">Your Mine test chat</option></select></label><button id="refreshArchive">Load messages</button><button id="loadOlder" hidden>Load older</button><button id="deleteSelected">Delete selected</button></div><div id="archiveMessages" class="muted">Connect to load archived messages.</div></section>
<p id="lastError" class="muted">No runtime errors recorded.</p>
<section class="panel"><h2>Global settings</h2><div class="row"><label><input id="groupsEnabled" type="checkbox"> Groups enabled</label><label><input id="privateEnabled" type="checkbox"> Private chats enabled</label><label>AI mode <select id="aiMode"><option value="auto">Auto</option><option value="groq">Groq</option><option value="gemini">Gemini</option></select></label><button id="saveSettings">Save settings</button></div></section>
<section class="panel"><h2>Autonomous intelligence</h2><p class="muted">Independent creation and authorized publishing. Emergency stop is available here.</p><div class="row"><label><input id="autonomyEnabled" type="checkbox"> Autonomy enabled</label><label><input id="autonomyStatus" type="checkbox"> Automatic WhatsApp status publishing</label><button id="saveAutonomy">Save autonomy settings</button></div><p class="muted" id="autonomyInfo">Autonomy status unavailable.</p></section>
<section class="panel"><h2>Connected groups</h2><div class="muted">Participation figures use the rolling 30-day activity window.</div><div style="overflow-x:auto"><table><thead><tr><th>Group</th><th>Members</th><th>Active</th><th>Messages</th><th>Spi_tech</th></tr></thead><tbody id="groups"></tbody></table></div></section>
<script>
(function(){
const byId=(id)=>document.getElementById(id);
let connected=false;
function setStatus(message,ok){byId("status").textContent=message;byId("status").className="status "+(ok?"ok":"error");}
async function api(path,options){
 const token=byId("token").value.trim();
 const response=await fetch(path,{...options,headers:{Authorization:"Bearer "+token,"Content-Type":"application/json",...(options&&options.headers||{})}});
 if(!response.ok){let message="Request failed ("+response.status+")";try{const body=await response.json();if(body.error)message=body.error;}catch{}throw new Error(message);}
 return response.json();
}
function metric(label,value){const card=document.createElement("div");card.className="metric";const name=document.createElement("span");name.className="muted";name.textContent=label;const strong=document.createElement("strong");strong.textContent=String(value);card.append(name,strong);return card;}
function formatBytes(value){const bytes=Math.max(0,Number(value)||0);if(bytes<1024)return bytes+" B";const units=["KB","MB","GB","TB"];let amount=bytes/1024,index=0;while(amount>=1024&&index<units.length-1){amount/=1024;index++;}return amount.toFixed(2)+" "+units[index];}
function renderArchiveSummary(archive){const root=byId("archiveMetrics");root.replaceChildren(metric("Stored messages",archive.totalMessages||0),metric("Archive size",formatBytes(archive.totalBytes||0)),metric("PostgreSQL",archive.databaseConfigured?"READY":"NOT CONFIGURED"),metric("Encryption key",archive.encryptionConfigured?"READY":"MISSING"));for(const item of (archive.conversations||[])){root.append(metric(item.persona==="test"?"Test messages":"Girlfriend messages",item.messages+" · "+formatBytes(item.bytes)));}}
function renderArchiveMessages(items,append=false){const root=byId("archiveMessages");if(!append)root.replaceChildren();if(!items.length&&!append){root.textContent="No messages in this conversation archive.";return;}for(const item of items){const row=document.createElement("div");row.className="row";row.style.cssText="align-items:flex-start;padding:10px 0;border-bottom:1px solid #293b54";const check=document.createElement("input");check.type="checkbox";check.className="archive-select";check.value=item.id;const body=document.createElement("div");body.style.flex="1";const title=document.createElement("strong");title.textContent=(item.direction==="incoming"?"Received":"Sent")+" · "+new Date(item.at).toLocaleString();const preview=document.createElement("div");preview.textContent=item.content||("["+item.messageType+"]");preview.style.cssText="white-space:pre-wrap;overflow-wrap:anywhere;margin-top:5px";body.append(title,preview);if(item.media){const meta=document.createElement("div");meta.className="muted";meta.textContent="Attachment: "+(item.media.fileName||item.media.mimeType)+" · "+formatBytes(item.media.bytes);body.append(meta);const download=document.createElement("button");download.textContent="Download media";download.addEventListener("click",()=>downloadArchiveMedia(item.id).catch(error=>setStatus(error.message,false)));body.append(download);}if(item.archiveWarning){const warning=document.createElement("div");warning.className="error";warning.textContent="Archive note: "+item.archiveWarning;body.append(warning);}row.append(check,body);root.append(row);}}
let archiveCursor=null;let archiveHasMore=false;async function loadArchive(older=false){const persona=byId("archivePersona").value;if(!older)archiveCursor=null;let url="/api/dashboard/mine/archive?persona="+encodeURIComponent(persona);if(older&&archiveCursor)url+="&beforeAt="+encodeURIComponent(archiveCursor.at)+"&beforeId="+encodeURIComponent(archiveCursor.id);try{const result=await api(url);renderArchiveMessages(result.messages||[],older);archiveHasMore=result.hasMore===true;const last=(result.messages||[]).at(-1);if(last)archiveCursor={at:last.at,id:last.id};byId("loadOlder").hidden=!archiveHasMore;}catch(error){byId("archiveMessages").textContent="Archive unavailable: "+error.message;byId("loadOlder").hidden=true;setStatus(error.message,false);}}
async function downloadArchiveMedia(id){const response=await fetch("/api/dashboard/mine/archive/"+encodeURIComponent(id)+"/media",{headers:{Authorization:"Bearer "+byId("token").value.trim()}});if(!response.ok)throw new Error("Could not retrieve archived media.");const blob=await response.blob();const url=URL.createObjectURL(blob);const link=document.createElement("a");link.href=url;link.download="mine-attachment";link.click();URL.revokeObjectURL(url);}
async function refresh(){
 const data=await api("/api/dashboard/summary");
 connected=true;
 byId("metrics").replaceChildren(
  metric("WhatsApp",data.whatsapp),
  metric("Uptime",Math.round(data.uptimeSeconds/60)+" min"),
  metric("Groups",data.groupCount),
  metric("Memory",data.memoryMb+" MB"),
  metric("Runtime errors",data.runtimeErrorCount),
  metric("Last incoming message",data.lastIncomingMessageAt||"Not yet")
 );
 byId("lastError").textContent=data.lastError?"Last error area: "+data.lastError.area+" ("+data.lastError.at+")":"No runtime errors recorded.";
 const mineMetrics=byId("mineMetrics");mineMetrics.replaceChildren(
  metric("Test mode",data.mine.testModeActive?"ON":"OFF"),
  metric("Girlfriend experience",data.mine.girlfriendEnabled?"ACTIVE":"PAUSED"),
  metric("Replies sent",data.mine.replyCount),
  metric("Appreciations delivered",data.mine.appreciationCount),
  metric("Check-ins sent",data.mine.checkinCount),
  metric("Monitoring events",data.mine.eventCount)
 );
 renderArchiveSummary(data.mine.archive||{});
 await loadArchive();
 byId("mineLastEvent").textContent=data.mine.lastEvent?"Last Mine event: "+data.mine.lastEvent.type+" ("+data.mine.lastEvent.at+")":"No Mine events recorded.";
 const mineEvents=byId("mineEvents");mineEvents.replaceChildren();
 for(const event of data.mine.recentEvents){
  const line=document.createElement("div");
  line.textContent=event.at+" · "+event.type+" · "+event.outcome;
  mineEvents.append(line);
 }

 const autonomy=await api("/api/dashboard/autonomy");
 byId("autonomyEnabled").checked=autonomy.enabled;
 byId("autonomyStatus").checked=autonomy.statusAutoPublish;
 byId("autonomyInfo").textContent="Last cycle: "+(autonomy.lastCycleAt||"Not yet")+" · Last status: "+(autonomy.lastStatusAt||"Not yet");
 byId("groupsEnabled").checked=data.settings.groupsEnabled;
 byId("privateEnabled").checked=data.settings.privateEnabled;
 byId("aiMode").value=data.settings.aiMode;
 const body=byId("groups");body.replaceChildren();
 for(const group of data.groups){
  const tr=document.createElement("tr");
  const name=document.createElement("td");name.textContent=group.name;
  const members=document.createElement("td");members.textContent=String(group.members);
  const active=document.createElement("td");active.textContent=String(group.activeMembers);
  const messages=document.createElement("td");messages.textContent=String(group.messages);
  const control=document.createElement("td");const button=document.createElement("button");
  button.textContent=group.enabled?"Pause":"Enable";
  button.addEventListener("click",async()=>{try{await api("/api/dashboard/groups/"+encodeURIComponent(group.id),{method:"POST",body:JSON.stringify({enabled:!group.enabled})});await refresh();}catch(error){setStatus(error.message,false);}});
  control.append(button);tr.append(name,members,active,messages,control);body.append(tr);
 }
 if(!data.groupsAvailable)setStatus("Connected, but WhatsApp group list is temporarily unavailable.",false);
 else setStatus("Dashboard connected. WhatsApp: "+data.whatsapp,true);
}
byId("saveAutonomy").addEventListener("click",async()=>{try{await api("/api/dashboard/autonomy",{method:"POST",body:JSON.stringify({enabled:byId("autonomyEnabled").checked,statusAutoPublish:byId("autonomyStatus").checked})});await refresh();setStatus("Autonomy settings saved.",true);}catch(error){setStatus(error.message,false);}});
byId("connect").addEventListener("click",async()=>{try{await refresh();}catch(error){setStatus(error.message,false);}});
byId("refresh").addEventListener("click",async()=>{try{await refresh();}catch(error){setStatus(error.message,false);}});
byId("saveSettings").addEventListener("click",async()=>{try{await api("/api/dashboard/settings",{method:"POST",body:JSON.stringify({groupsEnabled:byId("groupsEnabled").checked,privateEnabled:byId("privateEnabled").checked,aiMode:byId("aiMode").value})});await refresh();setStatus("Settings saved.",true);}catch(error){setStatus(error.message,false);}});
 byId("refreshArchive").addEventListener("click",async()=>{try{await loadArchive();}catch(error){setStatus(error.message,false);}});
 byId("archivePersona").addEventListener("change",async()=>{try{await loadArchive();}catch(error){setStatus(error.message,false);}});
 byId("loadOlder").addEventListener("click",async()=>{try{await loadArchive(true);}catch(error){setStatus(error.message,false);}});
 byId("deleteSelected").addEventListener("click",async()=>{const ids=[...document.querySelectorAll(".archive-select:checked")].map((node)=>node.value);if(!ids.length){setStatus("Select at least one message to delete.",false);return;}if(!confirm("Permanently delete "+ids.length+" selected archived message(s)?"))return;try{const result=await api("/api/dashboard/mine/archive",{method:"DELETE",body:JSON.stringify({ids})});await refresh();setStatus("Deleted "+result.deleted+" archived message(s).",true);}catch(error){setStatus(error.message,false);}});

})();
</script>
</body></html>`;

export function registerDashboardRoutes(app, getRuntimeState, getGroups) {
  app.get('/dashboard', (req, res) => {
    const token = process.env.OWNER_DASHBOARD_TOKEN || '';
    if (token.length < 32) return res.status(404).send('Dashboard is not configured.');
    res.set({
      'Cache-Control': 'no-store',
      'Content-Security-Policy': "default-src 'none'; style-src 'unsafe-inline'; script-src 'unsafe-inline'; connect-src 'self'; base-uri 'none'; frame-ancestors 'none'",
      'X-Content-Type-Options': 'nosniff',
      'X-Frame-Options': 'DENY',
      'Referrer-Policy': 'no-referrer'
    });
    return res.type('html').send(DASHBOARD_HTML);
  });

  // Dashboard API responses contain owner-only state and must never be
  // stored by browsers, shared proxies or intermediary caches.
  app.use('/api/dashboard', (req, res, next) => {
    res.set({
      'Cache-Control': 'no-store, private',
      'Pragma': 'no-cache',
      'Vary': 'Authorization',
      'X-Content-Type-Options': 'nosniff',
      'Referrer-Policy': 'no-referrer'
    });
    next();
  });

  const authorize = (req, res, next) => {
    const expected = process.env.OWNER_DASHBOARD_TOKEN || '';
    const supplied = String(req.get('authorization') || '').replace(/^Bearer\s+/i, '');
    if (expected.length < 32 || !dashboardTokenMatches(supplied, expected)) {
      return res.status(401).json({ error: 'Dashboard access denied.' });
    }
    return next();
  };

  app.get('/api/dashboard/summary', authorize, async (req, res) => {
    try {
      const runtime = getRuntimeState();
      const settings = await getBotSettings();
      const mineMonitoring = await getMineMonitoringSummary();
      const mineArchive = await getMineArchiveSummary();
      const mineTotals = mineMonitoring.totals || {};
      let groupsObject = null;
      try { groupsObject = await getGroups(); } catch { groupsObject = null; }
      const entries = Object.entries(groupsObject || {});
      const groups = await Promise.all(entries.map(async ([id, group]) => {
        const participants = group.participants || [];
        const aliases = participants.map((participant) => [
          participant.id, participant.jid, participant.lid, participant.phoneNumber
        ].filter(Boolean));
        const [stats, profile, enabled] = await Promise.all([
          getGroupActivityStats(id, aliases),
          getGroupProfile(id),
          isGroupEnabled(id)
        ]);
        return {
          id,
          name: String(group.subject || 'Unnamed group').slice(0, 100),
          members: participants.length,
          activeMembers: stats.activeMembers,
          messages: stats.messages,
          tone: profile.tone || 'adaptive',
          enabled
        };
      }));
      groups.sort((a, b) => a.name.localeCompare(b.name));
      return res.json({
        service: 'Spi_tech',
        whatsapp: runtime.isConnected ? 'connected' : 'disconnected',
        starting: Boolean(runtime.isStarting),
        uptimeSeconds: Math.max(0, Math.floor(process.uptime())),
        memoryMb: Math.max(0, Number(runtime.memoryMb) || 0),
        runtimeErrorCount: Math.max(0, Number(runtime.runtimeErrorCount) || 0),
        lastError: runtime.lastRuntimeError || null,
        lastConnectionUpdate: runtime.lastConnectionUpdate,
        lastIncomingMessageAt: runtime.lastIncomingMessageAt,
        groupCount: groups.length,
        groupsAvailable: Boolean(groupsObject),
        groups,
        mine: {
          testModeActive: isMineTestModeActive(settings.mineTestMode || {}),
          girlfriendEnabled: settings.mineExperience?.enabled === true && settings.mineExperience?.optedOut !== true,
          replyCount: (mineTotals.test_reply_sent || 0) + (mineTotals.girlfriend_reply_sent || 0),
          appreciationCount: mineTotals.appreciation_delivered || 0,
          checkinCount: mineTotals.checkin_sent || 0,
          eventCount: Object.values(mineTotals).reduce((sum, value) => sum + (Number(value) || 0), 0),
          lastEvent: mineMonitoring.lastEvent,
          recentEvents: mineMonitoring.recentEvents,
          archive: mineArchive
        },
        settings: {
          groupsEnabled: settings.groupsEnabled !== false,
          privateEnabled: settings.privateEnabled === true,
          aiMode: ['auto', 'groq', 'gemini'].includes(settings.aiMode) ? settings.aiMode : 'auto'
        }
      });
    } catch (error) {
      console.error('Spi_tech dashboard summary failed:', error.message);
      return res.status(503).json({ error: 'Dashboard data is temporarily unavailable.' });
    }
  });


  app.get('/api/dashboard/mine/archive', authorize, async (req, res) => {
    try {
      const persona = String(req.query.persona || 'girlfriend');
      if (!['girlfriend', 'test'].includes(persona)) return res.status(400).json({ error: 'Invalid archive conversation.' });
      const beforeAt = req.query.beforeAt ? String(req.query.beforeAt) : null;
      const beforeId = req.query.beforeId ? String(req.query.beforeId) : null;
      if (Boolean(beforeAt) !== Boolean(beforeId)) return res.status(400).json({ error: 'Invalid archive pagination cursor.' });
      const messages = await listMineArchiveMessages({ persona, limit: 100, beforeAt, beforeId });
      return res.json({ messages, hasMore: messages.length === 100 });
    } catch (error) {
      console.error('Mine archive listing failed:', error.message);
      return res.status(503).json({ error: 'Mine archive could not be loaded. Check database and encryption-key configuration.' });
    }
  });

  app.delete('/api/dashboard/mine/archive', authorize, async (req, res) => {
    const ids = req.body?.ids;
    if (!Array.isArray(ids) || !ids.length || ids.length > 100 || ids.some((id) => typeof id !== 'string')) {
      return res.status(400).json({ error: 'Select between 1 and 100 archived messages.' });
    }
    try {
      const deleted = await deleteMineArchiveMessages(ids);
      return res.json({ deleted });
    } catch (error) {
      console.error('Mine archive deletion failed:', error.message);
      return res.status(503).json({ error: 'Selected archive messages could not be deleted.' });
    }
  });

  app.get('/api/dashboard/mine/archive/:id/media', authorize, async (req, res) => {
    try {
      const media = await getMineArchiveMedia(String(req.params.id || ''));
      if (!media) return res.status(404).json({ error: 'Archived attachment not found.' });
      const safeName = media.fileName.replace(/[^a-zA-Z0-9._-]/g, '_').slice(0, 100) || 'mine-attachment';
      res.set('Content-Type', media.mimeType);
      res.set('Content-Length', String(media.bytes.length));
      res.set('Content-Disposition', `attachment; filename="${safeName}"`);
      return res.send(media.bytes);
    } catch (error) {
      console.error('Mine archive media retrieval failed:', error.message);
      return res.status(503).json({ error: 'Archived media could not be decrypted.' });
    }
  });

  app.post('/api/dashboard/settings', authorize, async (req, res) => {
    const patch = validateDashboardSettings(req.body);
    if (!patch) return res.status(400).json({ error: 'Invalid settings payload.' });
    try {
      await updateBotSettings((settings) => ({ ...settings, ...patch }));
      return res.json({ saved: true });
    } catch (error) {
      console.error('Spi_tech dashboard settings update failed:', error.message);
      return res.status(503).json({ error: 'Settings could not be saved.' });
    }
  });

  app.get('/api/dashboard/autonomy', authorize, async (req, res) => {
    try { return res.json(await getAutonomyStatus()); }
    catch (error) { return res.status(503).json({ error: 'Autonomy status is temporarily unavailable.' }); }
  });

  app.post('/api/dashboard/autonomy', authorize, async (req, res) => {
    try {
      await updateAutonomyControls(req.body || {});
      return res.json({ saved: true, autonomy: await getAutonomyStatus() });
    } catch (error) {
      return res.status(400).json({ error: error.message || 'Autonomy settings could not be saved.' });
    }
  });

  app.post('/api/dashboard/groups/:groupId', authorize, async (req, res) => {
    const groupId = String(req.params.groupId || '');
    if (!/^\d+-\d+@g\.us$/.test(groupId) || typeof req.body?.enabled !== 'boolean') {
      return res.status(400).json({ error: 'Invalid group settings request.' });
    }
    try {
      const groups = await getGroups();
      if (!groups || !Object.hasOwn(groups, groupId)) {
        return res.status(404).json({ error: 'Group not found in the connected WhatsApp account.' });
      }
      await updateBotSettings((settings) => ({
        ...settings,
        groupOverrides: { ...(settings.groupOverrides || {}), [groupId]: req.body.enabled }
      }));
      return res.json({ saved: true });
    } catch (error) {
      console.error('Spi_tech dashboard group update failed:', error.message);
      return res.status(503).json({ error: 'Group setting could not be saved.' });
    }
  });
}
