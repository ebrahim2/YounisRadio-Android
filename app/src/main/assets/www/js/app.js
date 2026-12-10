(function(global) {
  'use strict';
  const D = global.YOUNIS_DATA, P = global.YounisPrayer, A = global.YounisAudio;
  const LS = { city:'younis_v10_city', theme:'younis_v10_theme', backdrop:'younis_v10_backdrop', customBg:'younis_v10_custom_bg', dim:'younis_v10_dim', blur:'younis_v10_blur', favs:'younis_v10_favs', customRadios:'younis_v10_custom_radios', liveOverrides:'younis_v10_live_ovr', notepad:'younis_v10_notepad', quranPage:'younis_v10_quran_page', tasbih:'younis_v10_tasbih' };
  const BACKDROPS = [
    { id: 'default', name: 'تدرج زمردي هادئ', css: 'radial-gradient(circle at 20% 15%, rgba(16,185,129,0.22), transparent 45%), radial-gradient(circle at 80% 85%, rgba(245,158,11,0.14), transparent 48%), linear-gradient(160deg, var(--bg-1), var(--bg-0))' },
    { id: 'kaaba_night', name: 'ليلة الحرمين', css: 'radial-gradient(circle at 50% 0%, rgba(245,158,11,0.28), transparent 55%), radial-gradient(circle at 15% 80%, rgba(16,185,129,0.2), transparent 50%), linear-gradient(180deg, #071315 0%, #020809 100%)' },
    { id: 'andalus', name: 'أقواس أندلسية', css: 'repeating-radial-gradient(circle at 50% 120%, rgba(245,158,11,0.08) 0 28px, transparent 28px 56px), linear-gradient(155deg, var(--bg-2), var(--bg-0))' },
    { id: 'stars_sky', name: 'سماء الفجر', css: 'radial-gradient(2px 2px at 18% 22%, #fef08a, transparent), radial-gradient(2px 2px at 74% 16%, #fff, transparent), radial-gradient(1.5px 1.5px at 42% 35%, #34d399, transparent), radial-gradient(2px 2px at 86% 42%, #fde68a, transparent), linear-gradient(180deg, #071b2b 0%, #030c14 100%)' },
    { id: 'dune_gold', name: 'غروب صحراوي', css: 'radial-gradient(circle at 75% 20%, rgba(251,146,60,0.3), transparent 50%), linear-gradient(170deg, #271810 0%, #100906 100%)' }
  ];

  const state = {
    view: 'home', radioTab: 'radios', radioCat: 'الكل', reciterGroup: 'الكل', selectedReciter: null,
    selectedLiveId: D.liveChannels[0].id, worshipTab: 'stories', storyTab: 'prophets', selectedStory: null,
    adhkarTab: 'morning', libraryTab: 'downloads', gemIdx: new Date().getDate() % D.gems.length,
    city: null, favs: [], customRadios: [], liveOverrides: {},
    quranSurah: parseInt(localStorage.getItem(LS.quranPage) || '1', 10) || 1,
    tasbihCount: parseInt(localStorage.getItem(LS.tasbih) || '0', 10) || 0,
    carWatchId: null, lastPrayerNotified: ''
  };
  try { state.city = JSON.parse(localStorage.getItem(LS.city) || 'null'); } catch (e) {}
  if (!state.city || !state.city.lat) state.city = D.cities[0];
  try { state.favs = JSON.parse(localStorage.getItem(LS.favs) || '[]'); } catch (e) {}
  try { state.customRadios = JSON.parse(localStorage.getItem(LS.customRadios) || '[]'); } catch (e) {}
  try { state.liveOverrides = JSON.parse(localStorage.getItem(LS.liveOverrides) || '{}'); } catch (e) {}

  const $ = sel => document.querySelector(sel), $$ = sel => Array.from(document.querySelectorAll(sel));
  let toastTimer = null;
  function toast(msg, kind) {
    const el = $('#toast'); if (!el) return;
    el.textContent = msg;
    el.style.borderColor = kind === 'warn' ? '#ef4444' : (kind === 'ok' ? '#10b981' : 'var(--border-strong)');
    el.classList.add('show'); clearTimeout(toastTimer); toastTimer = setTimeout(() => el.classList.remove('show'), 3200);
  }

  function applyVisuals() {
    document.documentElement.setAttribute('data-theme', localStorage.getItem(LS.theme) || 'emerald');
    document.documentElement.style.setProperty('--bg-dim', localStorage.getItem(LS.dim) || '0.45');
    document.documentElement.style.setProperty('--glass-blur', (localStorage.getItem(LS.blur) || '14') + 'px');
    const bgEl = $('#bg-layer'), customImg = localStorage.getItem(LS.customBg), presetId = localStorage.getItem(LS.backdrop) || 'default';
    if (presetId === 'custom' && customImg) bgEl.style.backgroundImage = `url("${customImg}")`;
    else bgEl.style.backgroundImage = (BACKDROPS.find(b => b.id === presetId) || BACKDROPS[0]).css;
  }

  function setView(viewName) {
    state.view = viewName;
    $$('.view').forEach(v => v.classList.toggle('active', v.id === 'view-' + viewName));
    $$('[data-nav]').forEach(b => b.classList.toggle('active', b.getAttribute('data-nav') === viewName));
    closeDrawer(); window.scrollTo({ top: 0, behavior: 'smooth' });
    if (viewName === 'radio') renderRadioView();
    else if (viewName === 'quran') renderQuranView();
    else if (viewName === 'worship') renderWorshipView();
    else if (viewName === 'library') renderLibraryView();
  }

  function tickPrayerAndClock() {
    const now = new Date(), dual = P.formatDualDate(now);
    const dateEl = $('#hero-date'); if (dateEl) dateEl.textContent = dual.full;
    const cityLbl = $('#topbar-city-name'); if (cityLbl) cityLbl.textContent = state.city.name;
    const info = P.getNextPrayer(now, state.city.lat, state.city.lng, state.city.tz, state.city.method);
    const cdStr = P.formatCountdown(info.remainingMs);
    if ($('#hero-next-label')) $('#hero-next-label').textContent = `الصلاة القادمة: ${info.name} (${info.timeStr})`;
    if ($('#hero-countdown')) $('#hero-countdown').textContent = cdStr;
    const stripEl = $('#prayer-strip');
    if (stripEl) {
      stripEl.innerHTML = [['fajr','الفجر'],['dhuhr','الظهر'],['asr','العصر'],['maghrib','المغرب'],['isha','العشاء']].map(([k,l]) =>
        `<div class="prayer-cell ${info.key===k?'next':''}"><div class="p-name">${l}</div><div class="p-time">${P.formatArabicTime(info.times[k])}</div></div>`).join('');
    }
    if ($('#car-prayer-pill')) $('#car-prayer-pill').textContent = `${info.name} بعد ${cdStr} • ${state.city.name}`;
    if ($('#desk-clock-time')) {
      $('#desk-clock-time').textContent = now.toLocaleTimeString('en-GB', { hour:'2-digit', minute:'2-digit', second:'2-digit' });
      if ($('#desk-clock-date')) $('#desk-clock-date').textContent = dual.full;
      if ($('#desk-clock-prayer')) $('#desk-clock-prayer').textContent = `الصلاة القادمة: ${info.name} (${info.timeStr}) — متبقي ${cdStr}`;
    }
    const minsLeft = Math.floor(info.remainingMs / 60000), stamp = `${now.toDateString()}_${info.key}_${minsLeft}`;
    if ((minsLeft === 10 || minsLeft === 0) && state.lastPrayerNotified !== stamp) {
      state.lastPrayerNotified = stamp;
      if (minsLeft === 10) A.notifyIsland('prayer', `اقترب موعد صلاة ${info.name}`, `متبقي 10 دقائق على أذان ${info.name} في ${state.city.name}`, '');
      else A.notifyIsland('prayer', `حان الآن موعد أذان ${info.name}`, `حسب التوقيت المحلي لمدينة ${state.city.name}`, '');
    }
  }

  function renderSmartMood() {
    const el = $('#smart-mood-slot'); if (!el) return;
    const now = new Date(), day = now.getDay(), hr = now.getHours();
    if (day === 5) el.innerHTML = `<div class="smart-banner"><div class="sb-text">🕌 جمعة مباركة — لا تنسَ نور ما بين الجمعتين: سورة الكهف</div><div class="sb-actions"><button class="btn btn-gold btn-sm" onclick="YounisApp.openSurah(18)">قراءة الكهف</button><button class="btn btn-primary btn-sm" onclick="YounisApp.playQuickSurah('minshawi',18)">استماع</button></div></div>`;
    else if (hr >= 4 && hr < 11) el.innerHTML = `<div class="smart-banner"><div class="sb-text">🌅 صباح الخير — ابدأ يومك بالطمأنينة مع أذكار الصباح</div><div class="sb-actions"><button class="btn btn-primary btn-sm" onclick="YounisApp.openAdhkar('morning')">فتح أذكار الصباح</button></div></div>`;
    else if (hr >= 15 && hr < 20) el.innerHTML = `<div class="smart-banner"><div class="sb-text">🌇 أمسينا وأمسى الملك لله — حصّن نفسك بأذكار المساء</div><div class="sb-actions"><button class="btn btn-primary btn-sm" onclick="YounisApp.openAdhkar('evening')">فتح أذكار المساء</button></div></div>`;
    else el.innerHTML = '';
  }

  function renderGem() {
    const gem = D.gems[state.gemIdx % D.gems.length];
    $('#gem-badge').textContent = `✨ نفحة اليوم • ${gem.cat}`;
    $('#gem-text').textContent = gem.text;
    $('#gem-source').textContent = gem.source;
  }
  function nextGem() { state.gemIdx = (state.gemIdx + 1) % D.gems.length; renderGem(); }
  function copyText(txt) {
    if (navigator.clipboard && navigator.clipboard.writeText) navigator.clipboard.writeText(txt).then(() => toast('تم النسخ إلى الحافظة', 'ok')).catch(() => fallbackCopy(txt));
    else fallbackCopy(txt);
  }
  function fallbackCopy(txt) { const ta = document.createElement('textarea'); ta.value = txt; document.body.appendChild(ta); ta.select(); try { document.execCommand('copy'); toast('تم النسخ', 'ok'); } catch (e) {} ta.remove(); }

  function generateShareCard(title, mainText, sourceText) {
    const canvas = document.createElement('canvas'); canvas.width = 1080; canvas.height = 1350;
    const ctx = canvas.getContext('2d');
    const grad = ctx.createLinearGradient(0, 0, 1080, 1350);
    grad.addColorStop(0, '#093833'); grad.addColorStop(0.5, '#041f1d'); grad.addColorStop(1, '#02100f');
    ctx.fillStyle = grad; ctx.fillRect(0, 0, 1080, 1350);
    const rg = ctx.createRadialGradient(540, 260, 40, 540, 260, 480);
    rg.addColorStop(0, 'rgba(245,158,11,0.22)'); rg.addColorStop(1, 'transparent');
    ctx.fillStyle = rg; ctx.fillRect(0, 0, 1080, 1350);
    ctx.strokeStyle = '#f59e0b'; ctx.lineWidth = 5; ctx.strokeRect(48, 48, 984, 1254);
    ctx.strokeStyle = 'rgba(52,211,153,0.35)'; ctx.lineWidth = 2; ctx.strokeRect(68, 68, 944, 1214);

    const logoImg = new Image();
    logoImg.onload = () => finishCard(logoImg); logoImg.onerror = () => finishCard(null);
    logoImg.src = 'assets/icon-192.png';

    function wrapArabic(text, maxW, fontSize) {
      ctx.font = `bold ${fontSize}px Cairo, Tahoma, Arial, sans-serif`;
      const words = text.replace(/\s+/g, ' ').trim().split(' '), lines = []; let line = '';
      for (const w of words) { const t = line ? (line + ' ' + w) : w; if (ctx.measureText(t).width > maxW && line) { lines.push(line); line = w; } else line = t; }
      if (line) lines.push(line); return lines;
    }
    function finishCard(img) {
      ctx.direction = 'rtl'; ctx.textAlign = 'center';
      if (img) ctx.drawImage(img, 540 - 72, 110, 144, 144);
      ctx.fillStyle = '#fde68a'; ctx.font = 'bold 46px Cairo, Tahoma, sans-serif'; ctx.fillText('يونس راديو', 540, 315);
      ctx.fillStyle = 'rgba(16,185,129,0.22)'; ctx.fillRect(320, 355, 440, 56);
      ctx.strokeStyle = 'rgba(52,211,153,0.5)'; ctx.lineWidth = 2; ctx.strokeRect(320, 355, 440, 56);
      ctx.fillStyle = '#34d399'; ctx.font = 'bold 28px Cairo, Tahoma, sans-serif'; ctx.fillText(title || 'نفحة اليوم', 540, 392);
      const lines = wrapArabic(mainText, 820, 48), startY = 520 + Math.max(0, (6 - lines.length) * 32);
      ctx.fillStyle = '#ffffff'; ctx.font = 'bold 48px Amiri, Cairo, Tahoma, serif';
      lines.slice(0, 10).forEach((ln, i) => ctx.fillText(ln, 540, startY + i * 74));
      ctx.strokeStyle = 'rgba(245,158,11,0.5)'; ctx.lineWidth = 2; ctx.beginPath(); ctx.moveTo(300, 1120); ctx.lineTo(780, 1120); ctx.stroke();
      ctx.fillStyle = '#fde68a'; ctx.font = 'bold 30px Cairo, Tahoma, sans-serif'; ctx.fillText(sourceText || '', 540, 1175);
      ctx.fillStyle = '#94a3b8'; ctx.font = '24px Cairo, Tahoma, sans-serif'; ctx.fillText('تطبيق يونس راديو • القرآن الكريم والإذاعات', 540, 1235);
      const dataUrl = canvas.toDataURL('image/png');
      $('#share-card-img').src = dataUrl;
      $('#share-card-download').href = dataUrl; $('#share-card-download').download = 'younis-radio-card.png';
      $('#share-card-native').onclick = async () => {
        try {
          const blob = await (await fetch(dataUrl)).blob(), file = new File([blob], 'younis-radio-card.png', { type: 'image/png' });
          if (navigator.canShare && navigator.canShare({ files: [file] })) { await navigator.share({ files: [file], title: title || 'يونس راديو' }); return; }
        } catch (e) {}
        $('#share-card-download').click(); toast('تم حفظ تذكرة المشاركة كصورة', 'ok');
      };
      openModal('modal-share-card');
    }
  }

  function getAllRadios() { return [...D.radios, ...state.customRadios]; }
  function playRadioById(id) {
    const r = getAllRadios().find(x => x.id === id);
    if (r) A.playTrack({ id: r.id, title: r.name, subtitle: r.desc || 'بث مباشر', url: r.url, isLive: true, kind: 'radio', badge: r.badge || 'مباشر' });
  }
  function nextStation() { const list = getAllRadios(), idx = list.findIndex(r => r.id === (A.state.current ? A.state.current.id : '')); playRadioById(list[(idx + 1) % list.length].id); }
  function prevStation() { const list = getAllRadios(), idx = list.findIndex(r => r.id === (A.state.current ? A.state.current.id : '')); playRadioById(list[(idx - 1 + list.length) % list.length].id); }
  function toggleFav(id) {
    const idx = state.favs.indexOf(id); if (idx >= 0) state.favs.splice(idx, 1); else state.favs.push(id);
    localStorage.setItem(LS.favs, JSON.stringify(state.favs)); renderRadioView(); if (state.view === 'library') renderLibraryView();
  }

  function setRadioTab(tab) { state.radioTab = tab; state.selectedReciter = null; renderRadioView(); }
  function renderRadioView() {
    const host = $('#radio-content'); if (!host) return;
    $$('[data-rtab]').forEach(b => b.classList.toggle('active', b.getAttribute('data-rtab') === state.radioTab));
    if (state.radioTab === 'radios') {
      const all = getAllRadios(), cats = ['الكل', ...Array.from(new Set(all.map(r => r.cat)))];
      const filtered = state.radioCat === 'الكل' ? all : all.filter(r => r.cat === state.radioCat);
      const curId = A.state.current ? A.state.current.id : '';
      host.innerHTML = `<div class="chips-row">${cats.map(c => `<button class="chip ${state.radioCat===c?'active':''}" onclick="YounisApp.setRadioCat('${c}')">${c}</button>`).join('')}<button class="chip" onclick="YounisApp.openAddStation()">+ أضف محطة</button></div>
        <div class="list-grid">${filtered.map(r => `<div class="media-card ${curId===r.id?'playing':''}"><div class="media-info" style="cursor:pointer" onclick="YounisApp.playRadio('${r.id}')"><div class="media-title">${r.name}</div><div class="media-sub">${r.desc} • <span style="color:var(--gold-soft)">${r.badge||'مباشر'}</span></div></div><div class="media-actions"><button class="btn btn-sm" onclick="YounisApp.toggleFav('${r.id}')">${state.favs.includes(r.id)?'★':'☆'}</button><button class="btn btn-primary btn-sm" onclick="YounisApp.playRadio('${r.id}')">${curId===r.id&&A.state.playing?'⏸':'▶'}</button></div></div>`).join('')}</div>`;
    } else if (state.radioTab === 'reciters') {
      if (state.selectedReciter) {
        const rec = D.reciters.find(r => r.id === state.selectedReciter), feat = rec.featuredSurahs || [];
        host.innerHTML = `<div class="card"><div style="display:flex;align-items:center;justify-content:space-between;gap:10px;flex-wrap:wrap"><div><h3 style="margin:0;color:var(--gold-soft)">${rec.name}</h3><div style="font-size:0.84rem;color:var(--text-2);margin-top:4px">${rec.desc}</div></div><div style="display:flex;gap:8px;flex-wrap:wrap">${rec.radioUrl?`<button class="btn btn-gold btn-sm" onclick="YounisApp.playReciterRadio('${rec.id}')">📻 بث مباشر للقارئ</button>`:''}<button class="btn btn-sm" onclick="YounisApp.backToReciters()">← جميع القراء</button></div></div></div>
          <div class="list-grid">${[...D.surahs].sort((a,b)=>(feat.includes(b[0])?1:0)-(feat.includes(a[0])?1:0)).map(s => {
            const tid = `rec_${rec.id}_${s[0]}`, pl = A.state.current && A.state.current.id === tid;
            return `<div class="media-card ${pl?'playing':''}"><div class="media-info" style="cursor:pointer" onclick="YounisApp.playQuickSurah('${rec.id}',${s[0]})"><div class="media-title">${s[0]}. سورة ${s[1]} ${feat.includes(s[0])?'<span style="color:var(--gold)">★</span>':''}</div><div class="media-sub">${s[3]} • ${s[2]} آية</div></div><div class="media-actions"><button class="btn btn-sm" onclick="YounisApp.queueSurah('${rec.id}',${s[0]})">+ طابور</button><button class="btn btn-sm" onclick="YounisApp.downloadSurah('${rec.id}',${s[0]})">⬇</button><button class="btn btn-primary btn-sm" onclick="YounisApp.playQuickSurah('${rec.id}',${s[0]})">${pl&&A.state.playing?'⏸':'▶'}</button></div></div>`;
          }).join('')}</div>`;
      } else {
        const groups = ['الكل', 'دولة التلاوة المصرية', 'قراء الحرمين والعرب'];
        const list = state.reciterGroup === 'الكل' ? D.reciters : D.reciters.filter(r => r.group === state.reciterGroup);
        host.innerHTML = `<div class="chips-row">${groups.map(g => `<button class="chip ${state.reciterGroup===g?'active':''}" onclick="YounisApp.setReciterGroup('${g}')">${g}</button>`).join('')}</div>
          <div class="list-grid">${list.map(r => `<div class="media-card" style="cursor:pointer" onclick="YounisApp.openReciter('${r.id}')"><div class="media-info"><div class="media-title">${r.name}</div><div class="media-sub">${r.desc}</div><div style="margin-top:5px"><span class="hub-pill">${r.group} • ${r.tag}</span></div></div><div class="media-actions"><button class="btn btn-primary btn-sm">السور ←</button></div></div>`).join('')}</div>`;
      }
    } else if (state.radioTab === 'live') {
      const ch = D.liveChannels.find(c => c.id === state.selectedLiveId) || D.liveChannels[0], ovr = state.liveOverrides[ch.id] || {};
      const videoUrl = ovr.videoUrl || ch.videoUrl;
      host.innerHTML = `<div class="list-grid" style="margin-bottom:14px">${D.liveChannels.map(c => `<div class="media-card ${c.id===ch.id?'playing':''}" style="cursor:pointer" onclick="YounisApp.selectLive('${c.id}')"><div class="media-info"><div style="font-size:0.74rem;color:var(--accent-bright);font-weight:700">${c.badge}</div><div class="media-title">${c.name}</div><div class="media-sub">${c.desc}</div></div></div>`).join('')}</div>
        <div class="live-stage"><div class="hub-pill" style="display:inline-block;margin-bottom:8px">${ch.badge}</div><h3 style="margin:0;font-size:1.25rem;color:var(--gold-soft)">${ch.name}</h3><p>${ch.desc}</p>${videoUrl?`<div style="margin:10px 0"><video src="${videoUrl}" controls playsinline style="width:100%;max-height:320px;border-radius:12px;background:#000"></video></div>`:''}
        <div class="stage-btns"><button class="btn btn-primary" onclick="YounisApp.playLive('${ch.id}')">▶ تشغيل / إعادة اتصال</button><button class="btn btn-danger" onclick="YounisAudio.pause()">⏹ إيقاف</button><button class="btn" onclick="YounisAudio.toggleRecording()">⏺ ${A.state.recording?'إيقاف وحفظ التسجيل':'تسجيل مقطع'}</button><button class="btn" onclick="YounisApp.editLiveUrl('${ch.id}')">⚙ تعديل الرابط</button><button class="btn" onclick="YounisApp.openExternal('${ch.youtubeUrl}')">↗ يوتيوب</button></div></div>`;
    }
  }

  function buildSurahTrack(recId, surahNum) {
    const rec = D.reciters.find(r => r.id === recId) || D.reciters[0], s = D.surahs.find(x => x[0] === surahNum) || D.surahs[0], pad = String(surahNum).padStart(3, '0');
    return { id: `rec_${rec.id}_${surahNum}`, title: `سورة ${s[1]} — ${rec.name}`, subtitle: `${rec.group} • سورة ${s[1]}`, url: `${rec.server}${pad}.mp3`, fallbackUrl: rec.fallbackServer ? `${rec.fallbackServer}${pad}.mp3` : rec.radioUrl, isLive: false, kind: 'surah', badge: 'تلاوة MP3' };
  }
  function playQuickSurah(recId, surahNum) { A.playTrack(buildSurahTrack(recId, surahNum)); }
  function queueSurah(recId, surahNum) { A.addToQueue(buildSurahTrack(recId, surahNum)); toast('أُضيفت السورة إلى طابور التشغيل', 'ok'); }
  async function downloadSurah(recId, surahNum) { toast('جارٍ تنزيل السورة للاستماع أوفلاين...', 'info'); if (await A.downloadTrackOffline(buildSurahTrack(recId, surahNum))) toast('تم حفظ السورة أوفلاين في صفحة التنزيلات!', 'ok'); }

  async function renderQuranView() {
    const host = $('#quran-content'); if (!host) return;
    const sInfo = D.surahs.find(x => x[0] === state.quranSurah) || D.surahs[0];
    localStorage.setItem(LS.quranPage, String(sInfo[0]));
    if ($('#home-quran-sub')) $('#home-quran-sub').textContent = `أكمل من ص ${sInfo[4]} • سورة ${sInfo[1]}`;
    host.innerHTML = `<div class="card" style="display:flex;align-items:center;justify-content:space-between;gap:10px;flex-wrap:wrap"><select class="input" style="max-width:260px" onchange="YounisApp.openSurah(parseInt(this.value,10))">${D.surahs.map(s=>`<option value="${s[0]}" ${s[0]===state.quranSurah?'selected':''}>${s[0]}. سورة ${s[1]} (ص ${s[4]})</option>`).join('')}</select><div style="display:flex;gap:8px;flex-wrap:wrap"><button class="btn btn-primary btn-sm" onclick="YounisApp.playQuickSurah('minshawi',${sInfo[0]})">🎧 استمع للسورة</button><button class="btn btn-sm" onclick="YounisApp.openSurah(${Math.max(1,sInfo[0]-1)})">السابقة</button><button class="btn btn-sm" onclick="YounisApp.openSurah(${Math.min(114,sInfo[0]+1)})">التالية</button></div></div><div id="quran-ayahs-box" class="quran-page">جارٍ تحميل آيات سورة ${sInfo[1]}...</div>`;
    const box = $('#quran-ayahs-box'), cacheKey = 'younis_quran_s_' + sInfo[0];
    let ayahs = null; try { ayahs = JSON.parse(localStorage.getItem(cacheKey) || 'null'); } catch (e) {}
    if (!ayahs && D.offlineSurahs[sInfo[0]]) ayahs = D.offlineSurahs[sInfo[0]];
    if (!ayahs) {
      try { const j = await (await fetch(`https://api.alquran.cloud/v1/surah/${sInfo[0]}/quran-uthmani`)).json(); if (j && j.data && j.data.ayahs) { ayahs = j.data.ayahs.map(a => a.text); try { localStorage.setItem(cacheKey, JSON.stringify(ayahs)); } catch (e) {} } } catch (e) {}
    }
    if (ayahs && ayahs.length) {
      const bas = (sInfo[0] !== 1 && sInfo[0] !== 9) ? `<div style="text-align:center;color:var(--gold-soft);margin-bottom:14px;font-size:1.15em">بِسْمِ اللَّهِ الرَّحْمَٰنِ الرَّحِيمِ</div>` : '';
      box.innerHTML = bas + ayahs.map((t, i) => `${t} <span class="ayah-num">${i + 1}</span>`).join(' ');
    } else box.innerHTML = `<div style="text-align:center;font-family:var(--font-main);font-size:0.98rem;color:var(--text-2)">تحتاج هذه السورة اتصالاً بالإنترنت لأول مرة فقط ثم تُحفظ تلقائياً.<br><br><button class="btn btn-primary" onclick="YounisApp.openSurah(${sInfo[0]})">إعادة المحاولة</button></div>`;
  }
  function openSurah(num) { state.quranSurah = num; setView('quran'); }

  function setWorshipTab(tab) { state.worshipTab = tab; state.selectedStory = null; renderWorshipView(); }
  function renderWorshipView() {
    const host = $('#worship-content'); if (!host) return;
    $$('[data-wtab]').forEach(b => b.classList.toggle('active', b.getAttribute('data-wtab') === state.worshipTab));
    if (state.worshipTab === 'stories') {
      if (state.selectedStory) {
        const st = [...D.stories.prophets, ...D.stories.companions].find(x => x.id === state.selectedStory);
        if (!st) { state.selectedStory = null; renderWorshipView(); return; }
        host.innerHTML = `<div class="card"><div style="display:flex;align-items:center;justify-content:space-between;gap:10px;flex-wrap:wrap;margin-bottom:10px"><div><h2 style="margin:0;font-size:1.25rem;color:var(--gold-soft)">${st.title}</h2><div style="font-size:0.84rem;color:var(--text-3)">${st.subtitle}</div></div><button class="btn btn-sm" onclick="YounisApp.closeStory()">← العودة للقصص</button></div>
          <div style="display:flex;gap:8px;flex-wrap:wrap;margin-bottom:12px"><button class="btn btn-primary btn-sm" onclick="YounisApp.playStory('${st.id}')">🎧 استمع للقصة صوتياً</button><button class="btn btn-sm" onclick="YounisApp.queueStory('${st.id}')">+ إضافة للطابور</button><button class="btn btn-gold btn-sm" onclick="YounisApp.shareStoryLesson('${st.id}')">🖼 مشاركة العِبرة كتذكرة</button></div>
          <div class="story-body">${st.body}</div><div class="lesson-box"><strong>✨ العِبرة المستفادة:</strong><div>${st.lesson}</div></div></div>`;
      } else {
        const list = state.storyTab === 'prophets' ? D.stories.prophets : D.stories.companions;
        host.innerHTML = `<div class="chips-row"><button class="chip ${state.storyTab==='prophets'?'active':''}" onclick="YounisApp.setStoryTab('prophets')">📖 قصص الأنبياء (${D.stories.prophets.length})</button><button class="chip ${state.storyTab==='companions'?'active':''}" onclick="YounisApp.setStoryTab('companions')">⚔ قصص الصحابة (${D.stories.companions.length})</button></div>
          <div class="list-grid">${list.map(st => `<div class="media-card"><div class="media-info" style="cursor:pointer" onclick="YounisApp.openStory('${st.id}')"><div class="media-title">${st.title}</div><div class="media-sub">${st.subtitle} • <span style="color:var(--accent-bright)">مقروء أوفلاين + صوتي</span></div></div><div class="media-actions"><button class="btn btn-sm" onclick="YounisApp.playStory('${st.id}')">🎧</button><button class="btn btn-primary btn-sm" onclick="YounisApp.openStory('${st.id}')">اقرأ</button></div></div>`).join('')}</div>`;
      }
    } else if (state.worshipTab === 'adhkar') {
      const tabs = [['morning','أذكار الصباح'],['evening','أذكار المساء'],['afterPrayer','بعد الصلاة'],['sleep','أذكار النوم']];
      host.innerHTML = `<div class="chips-row">${tabs.map(([k,l])=>`<button class="chip ${state.adhkarTab===k?'active':''}" onclick="YounisApp.openAdhkar('${k}')">${l}</button>`).join('')}</div>` +
        (D.adhkar[state.adhkarTab] || D.adhkar.morning).map(d => `<div class="card"><div style="font-family:var(--font-quran);font-size:1.2rem;line-height:1.85;color:#fff;margin-bottom:10px">${d.text}</div><div style="display:flex;align-items:center;justify-content:space-between;gap:8px;flex-wrap:wrap"><span style="font-size:0.8rem;color:var(--text-3)">${d.ref}</span><button class="btn btn-primary btn-sm" data-rem="${d.count}" onclick="YounisApp.tapDhikr(this)">التكرار المتبقي: ${d.count}</button></div></div>`).join('');
    } else if (state.worshipTab === 'tasbih') {
      host.innerHTML = `<div class="card" style="text-align:center;padding:28px 16px"><div style="color:var(--text-2);font-size:0.9rem;margin-bottom:6px">المسبحة الإلكترونية (قسم العبادة فقط)</div><div id="tasbih-num" style="font-size:4.2rem;font-weight:900;color:var(--gold);margin:10px 0">${state.tasbihCount}</div><div style="display:flex;justify-content:center;gap:10px;flex-wrap:wrap"><button class="btn btn-primary" style="padding:14px 36px;font-size:1.1rem;border-radius:99px" onclick="YounisApp.incTasbih()">سبّح (+1)</button><button class="btn btn-danger" onclick="YounisApp.resetTasbih()">تصفير</button></div></div>`;
    } else if (state.worshipTab === 'qibla') {
      const deg = Math.round(P.calculateQibla(state.city.lat, state.city.lng));
      host.innerHTML = `<div class="card" style="text-align:center"><h3 style="margin:0 0 6px;color:var(--gold-soft)">اتجاه القبلة من ${state.city.name}</h3><div style="font-size:2.4rem;font-weight:900;color:var(--accent-bright)">${deg}°</div><div style="font-size:0.86rem;color:var(--text-2);margin-bottom:16px">زاوية الكعبة المشرفة مع عقارب الساعة من الشمال</div><div style="width:170px;height:170px;margin:0 auto;border-radius:50%;border:3px solid var(--border-strong);display:flex;align-items:center;justify-content:center;position:relative;background:rgba(0,0,0,0.3)"><span style="position:absolute;top:8px;font-size:0.78rem;color:var(--text-3)">ش</span><div style="width:4px;height:74px;background:linear-gradient(to top,transparent,var(--gold));transform:rotate(${deg}deg);transform-origin:center 55px;border-radius:4px"></div><div style="position:absolute;font-size:1.5rem">🕋</div></div></div>`;
    } else if (state.worshipTab === 'notepad') {
      host.innerHTML = `<div class="card"><h3 style="margin:0 0 8px;color:var(--gold-soft)">📝 المفكرة والخواطر الإيمانية</h3><textarea id="notepad-area" class="input" rows="8" placeholder="اكتب خواطرك وملاحظاتك هنا...">${localStorage.getItem(LS.notepad)||''}</textarea><div style="display:flex;gap:8px;margin-top:10px"><button class="btn btn-primary btn-sm" onclick="YounisApp.saveNotepad()">حفظ الملاحظات</button><button class="btn btn-sm" onclick="YounisApp.copyText(document.getElementById('notepad-area').value)">نسخ</button></div></div>`;
    }
  }

  async function renderLibraryView() {
    const host = $('#library-content'); if (!host) return;
    $$('[data-ltab]').forEach(b => b.classList.toggle('active', b.getAttribute('data-ltab') === state.libraryTab));
    if (state.libraryTab === 'downloads') {
      const items = await A.listMediaRecords();
      if (!items.length) { host.innerHTML = `<div class="card" style="text-align:center;color:var(--text-2)">لا توجد تنزيلات أو تسجيلات محفوظة بعد.<br>اضغط زر <strong>⬇</strong> بجانب أي سورة أو زر <strong>⏺ تسجيل</strong> لحفظها أوفلاين هنا.</div>`; return; }
      host.innerHTML = `<div class="list-grid">${items.map(it => `<div class="media-card"><div class="media-info"><div class="media-title">${it.title}</div><div class="media-sub">${it.kind==='clip'?'🎙 تسجيل مباشر':'⬇ محفوظ أوفلاين'} • ${(it.size/1048576).toFixed(2)} MB</div></div><div class="media-actions"><button class="btn btn-primary btn-sm" onclick="YounisApp.playOfflineItem('${it.id}')">▶</button><button class="btn btn-sm" onclick="YounisApp.exportOfflineItem('${it.id}')">💾</button><button class="btn btn-danger btn-sm" onclick="YounisApp.deleteOfflineItem('${it.id}')">✕</button></div></div>`).join('')}</div>`;
    } else if (state.libraryTab === 'queue') {
      const q = A.state.queue;
      if (!q.length) { host.innerHTML = `<div class="card" style="text-align:center;color:var(--text-2)">طابور التشغيل فارغ حالياً.</div>`; return; }
      host.innerHTML = `<div style="display:flex;justify-content:space-between;align-items:center;margin-bottom:10px"><span style="color:var(--gold-soft);font-weight:700">التالي في الطابور (${q.length})</span><div style="display:flex;gap:8px"><button class="btn btn-primary btn-sm" onclick="YounisAudio.playNextInQueue();YounisApp.renderLibraryView()">▶ شغّل التالي</button><button class="btn btn-danger btn-sm" onclick="YounisAudio.clearQueue();YounisApp.renderLibraryView()">مسح الطابور</button></div></div><div class="list-grid">${q.map((t,idx)=>`<div class="media-card"><div class="media-info"><div class="media-title">${idx+1}. ${t.title}</div><div class="media-sub">${t.subtitle||''}</div></div><div class="media-actions"><button class="btn btn-danger btn-sm" onclick="YounisAudio.removeFromQueue(${idx});YounisApp.renderLibraryView()">✕</button></div></div>`).join('')}</div>`;
    } else {
      const list = getAllRadios().filter(r => state.favs.includes(r.id));
      host.innerHTML = list.length ? `<div class="list-grid">${list.map(r=>`<div class="media-card"><div class="media-info" style="cursor:pointer" onclick="YounisApp.playRadio('${r.id}')"><div class="media-title">${r.name}</div><div class="media-sub">${r.desc}</div></div><div class="media-actions"><button class="btn btn-sm" onclick="YounisApp.toggleFav('${r.id}')">★</button><button class="btn btn-primary btn-sm" onclick="YounisApp.playRadio('${r.id}')">▶</button></div></div>`).join('')}</div>` : `<div class="card" style="text-align:center;color:var(--text-2)">لم تضف إذاعات للمفضلة بعد.</div>`;
    }
  }

  function runGlobalSearch(q) {
    const resEl = $('#global-search-results'), term = (q || '').trim().toLowerCase();
    if (!term) { resEl.innerHTML = `<div style="color:var(--text-3);text-align:center;padding:18px">ابحث عن إذاعة، قارئ (الصياد، البهتيمي، السيد سعيد...)، سورة، قصة نبي أو صحابي...</div>`; return; }
    const radios = getAllRadios().filter(r => r.name.includes(term) || (r.desc && r.desc.includes(term))).slice(0, 6);
    const reciters = D.reciters.filter(r => r.name.includes(term) || r.group.includes(term)).slice(0, 6);
    const surahs = D.surahs.filter(s => s[1].includes(term) || String(s[0]) === term).slice(0, 6);
    const stories = [...D.stories.prophets, ...D.stories.companions].filter(st => st.title.includes(term) || st.subtitle.includes(term) || st.body.includes(term)).slice(0, 6);
    let html = '';
    if (radios.length) html += `<div style="font-size:0.82rem;color:var(--gold-soft);font-weight:800;margin:8px 0">📻 الإذاعات</div>` + radios.map(r=>`<div class="media-card" style="margin-bottom:6px;cursor:pointer" onclick="YounisApp.closeModal('modal-search');YounisApp.playRadio('${r.id}')"><div class="media-info"><div class="media-title">${r.name}</div></div><button class="btn btn-primary btn-sm">▶</button></div>`).join('');
    if (reciters.length) html += `<div style="font-size:0.82rem;color:var(--gold-soft);font-weight:800;margin:10px 0 8px">🎙 القراء</div>` + reciters.map(r=>`<div class="media-card" style="margin-bottom:6px;cursor:pointer" onclick="YounisApp.closeModal('modal-search');YounisApp.openReciterDirect('${r.id}')"><div class="media-info"><div class="media-title">${r.name}</div><div class="media-sub">${r.group}</div></div><button class="btn btn-sm">فتح</button></div>`).join('');
    if (surahs.length) html += `<div style="font-size:0.82rem;color:var(--gold-soft);font-weight:800;margin:10px 0 8px">📖 السور</div>` + surahs.map(s=>`<div class="media-card" style="margin-bottom:6px"><div class="media-info"><div class="media-title">سورة ${s[1]} (${s[2]} آية)</div></div><div class="media-actions"><button class="btn btn-sm" onclick="YounisApp.closeModal('modal-search');YounisApp.openSurah(${s[0]})">قراءة</button><button class="btn btn-primary btn-sm" onclick="YounisApp.closeModal('modal-search');YounisApp.playQuickSurah('minshawi',${s[0]})">🎧</button></div></div>`).join('');
    if (stories.length) html += `<div style="font-size:0.82rem;color:var(--gold-soft);font-weight:800;margin:10px 0 8px">✨ قصص الأنبياء والصحابة</div>` + stories.map(st=>`<div class="media-card" style="margin-bottom:6px;cursor:pointer" onclick="YounisApp.closeModal('modal-search');YounisApp.openStoryDirect('${st.id}')"><div class="media-info"><div class="media-title">${st.title}</div><div class="media-sub">${st.subtitle}</div></div><button class="btn btn-sm">اقرأ</button></div>`).join('');
    resEl.innerHTML = html || `<div style="text-align:center;color:var(--text-3);padding:18px">لم يتم العثور على نتائج لـ «${term}»</div>`;
  }

  let carTouchStartX = 0, carLastTap = 0;
  function openCarMode() {
    $('#car-overlay').classList.add('open'); document.body.style.overflow = 'hidden'; updateCarUI();
    if ('geolocation' in navigator) {
      try { state.carWatchId = navigator.geolocation.watchPosition(pos => { const spd = pos.coords.speed; $('#car-speed-num').textContent = String((typeof spd === 'number' && !isNaN(spd) && spd >= 0) ? Math.round(spd * 3.6) : 0); }, () => { $('#car-speed-num').textContent = '0'; }, { enableHighAccuracy: true, maximumAge: 1500 }); } catch (e) {}
    }
  }
  function closeCarMode() { $('#car-overlay').classList.remove('open'); document.body.style.overflow = ''; if (state.carWatchId !== null && 'geolocation' in navigator) { navigator.geolocation.clearWatch(state.carWatchId); state.carWatchId = null; } }
  function updateCarUI() { $('#car-station-name').textContent = A.state.current ? A.state.current.title : 'إذاعة القرآن الكريم'; $('#car-play-btn').textContent = A.state.playing ? '⏸ إيقاف' : '▶ تشغيل'; }
  function openClockMode() { $('#clock-overlay').classList.add('open'); tickPrayerAndClock(); }
  function closeClockMode() { $('#clock-overlay').classList.remove('open'); }

  async function checkUpdates(silent) {
    const repo = A.isAndroid() ? D.repos.android : (A.isDesktop() ? D.repos.desktop : D.repos.web), statusEl = $('#update-status');
    if (statusEl) statusEl.textContent = 'جارٍ التحقق من آخر إصدار على GitHub...';
    try {
      const resp = await fetch(`https://api.github.com/repos/${repo}/releases/latest`);
      if (!resp.ok) throw new Error('no release');
      const data = await resp.json(), latestTag = (data.tag_name || '').replace(/^v/i, ''), url = data.html_url || `https://github.com/${repo}/releases`;
      if (latestTag && latestTag !== D.version && parseFloat(latestTag) > parseFloat(D.version)) {
        const msg = `تحديث جديد متاح: الإصدار v${latestTag}`;
        if (statusEl) statusEl.innerHTML = `<span style="color:var(--gold-soft)">${msg}</span> <button class="btn btn-gold btn-sm" onclick="YounisApp.openExternal('${url}')">تحميل التحديث</button>`;
        A.notifyIsland('update', 'تحديث جديد ليونس راديو!', `الإصدار v${latestTag} متاح الآن — اضغط للتحميل`, url);
        if (!silent) toast(msg, 'ok');
      } else {
        if (statusEl) statusEl.textContent = `أنت على أحدث إصدار متاح (v${D.version}) ✓`;
        if (!silent) toast(`أنت تستخدم أحدث إصدار (v${D.version})`, 'ok');
      }
    } catch (e) {
      if (statusEl) statusEl.textContent = `الإصدار الحالي v${D.version} — يمكنك مراجعة Releases على GitHub.`;
      if (!silent) toast('تعذّر الاتصال بـ GitHub حالياً', 'warn');
    }
  }

  function handleIslandToggle() {
    if (A.isAndroid()) {
      const hasPerm = typeof global.YounisAndroid.hasOverlayPermission === 'function' && global.YounisAndroid.hasOverlayPermission();
      if (!hasPerm) { openModal('modal-android-guide'); return; }
      global.YounisAndroid.toggleIsland(); toast('تم تبديل الجزيرة الذكية العائمة', 'ok');
    } else if (A.isDesktop()) {
      global.chrome.webview.postMessage(JSON.stringify({ type: 'toggleIsland' })); toast('تم تبديل الجزيرة العائمة لسطح المكتب', 'ok');
    } else toast('الجزيرة العائمة الذكية مخصصة لتطبيق الأندرويد ونسخة الويندوز', 'info');
  }

  function syncPlayerUI(st) {
    const title = st.current ? st.current.title : 'يونس راديو — اختر محطة';
    const sub = st.current ? (st.buffering ? 'جارٍ الاتصال...' : (st.playing ? (st.current.offline ? 'تشغيل أوفلاين' : 'بث مباشر شغال الآن • ' + (st.current.badge || 'MP3 HD')) : 'متوقف مؤقتاً')) : 'اضغط ▶ للاستماع لإذاعة القرآن الكريم';
    $('#mini-title').textContent = title; $('#mini-sub').textContent = sub;
    $('#mini-play-icon').innerHTML = st.playing ? '<rect x="6" y="4" width="4" height="16" rx="1"/><rect x="14" y="4" width="4" height="16" rx="1"/>' : '<polygon points="6,4 20,12 6,20"/>';
    if ($('#fp-title')) { $('#fp-title').textContent = title; $('#fp-sub').textContent = sub; $('#fp-play-btn').textContent = st.playing ? '⏸ إيقاف مؤقت' : '▶ تشغيل'; $('#fp-rec-btn').textContent = st.recording ? '⏹ إيقاف وحفظ التسجيل' : '⏺ تسجيل مقطع'; }
    if ($('#desk-clock-now')) $('#desk-clock-now').textContent = st.current ? `🎧 ${st.current.title}` : '';
    updateCarUI();
  }

  function openModal(id) { const el = $('#' + id); if (el) el.classList.add('open'); }
  function closeModal(id) { const el = $('#' + id); if (el) el.classList.remove('open'); }
  function openDrawer() { $('#mobile-drawer').classList.add('open'); }
  function closeDrawer() { $('#mobile-drawer').classList.remove('open'); }
  function openExternal(url) {
    if (A.isAndroid() && typeof global.YounisAndroid.openExternalUrl === 'function') global.YounisAndroid.openExternalUrl(url);
    else if (A.isDesktop()) global.chrome.webview.postMessage(JSON.stringify({ type: 'openExternal', url }));
    else window.open(url, '_blank', 'noopener');
  }

  document.addEventListener('DOMContentLoaded', () => {
    applyVisuals(); renderSmartMood(); renderGem(); tickPrayerAndClock(); setInterval(tickPrayerAndClock, 1000);
    if ($('#city-select')) $('#city-select').innerHTML = D.cities.map(c => `<option value="${c.id}" ${c.id===state.city.id?'selected':''}>${c.name} (${c.country})</option>`).join('');
    if ($('#backdrop-presets')) $('#backdrop-presets').innerHTML = BACKDROPS.map(b => `<button class="chip" onclick="YounisApp.setBackdrop('${b.id}')">${b.name}</button>`).join('');
    if (A.isAndroid() && $('#web-eq-section')) $('#web-eq-section').style.display = 'none';
    A.registerVisualizer($('#mini-viz')); A.registerVisualizer($('#fp-viz'));
    A.subscribe(syncPlayerUI); syncPlayerUI(A.state);
    const carEl = $('#car-overlay');
    if (carEl) {
      carEl.addEventListener('touchstart', e => { if (!e.target.closest('button')) carTouchStartX = e.touches[0].clientX; }, { passive: true });
      carEl.addEventListener('touchend', e => {
        if (e.target.closest('button')) return;
        const dx = e.changedTouches[0].clientX - carTouchStartX;
        if (Math.abs(dx) > 65) { if (dx > 0) nextStation(); else prevStation(); toast('تم تغيير الإذاعة', 'ok'); return; }
        const now = Date.now(); if (now - carLastTap < 320) { A.togglePlay(); carLastTap = 0; } else carLastTap = now;
      }, { passive: true });
    }
    setTimeout(() => checkUpdates(true), 4000);
  });

  global.YounisApp = {
    toast, setView, openModal, closeModal, openDrawer, closeDrawer, openExternal, nextGem, copyText,
    shareCurrentGem: () => { const g = D.gems[state.gemIdx % D.gems.length]; generateShareCard(`نفحة اليوم • ${g.cat}`, g.text, g.source); },
    copyCurrentGem: () => { const g = D.gems[state.gemIdx % D.gems.length]; copyText(`${g.text}\n— ${g.source}`); },
    setRadioTab, setRadioCat: c => { state.radioCat = c; renderRadioView(); }, setReciterGroup: g => { state.reciterGroup = g; renderRadioView(); },
    openReciter: id => { state.selectedReciter = id; renderRadioView(); }, openReciterDirect: id => { state.radioTab = 'reciters'; state.selectedReciter = id; setView('radio'); },
    backToReciters: () => { state.selectedReciter = null; renderRadioView(); }, playRadio: playRadioById,
    playReciterRadio: id => { const rec = D.reciters.find(r => r.id === id); if (rec && rec.radioUrl) A.playTrack({ id: 'rr_' + rec.id, title: `بث مباشر — ${rec.name}`, subtitle: rec.group, url: rec.radioUrl, isLive: true, kind: 'radio', badge: 'مباشر' }); },
    playQuickSurah, queueSurah, downloadSurah, nextStation, prevStation, toggleFav,
    selectLive: id => { state.selectedLiveId = id; renderRadioView(); },
    playLive: id => { const ch = D.liveChannels.find(c => c.id === id), ovr = state.liveOverrides[id] || {}; A.playTrack({ id: ch.id, title: ch.name, subtitle: ch.badge, url: ovr.audioUrl || ch.audioUrl, isLive: true, kind: 'live', badge: 'مباشر' }); },
    editLiveUrl: id => { const ch = D.liveChannels.find(c => c.id === id), ovr = state.liveOverrides[id] || {}, v = prompt(`أدخل رابط بث فيديو HLS (.m3u8) لقناة ${ch.name}:`, ovr.videoUrl || ''); if (v !== null) { state.liveOverrides[id] = Object.assign({}, ovr, { videoUrl: v.trim() }); localStorage.setItem(LS.liveOverrides, JSON.stringify(state.liveOverrides)); renderRadioView(); toast('تم تحديث الرابط', 'ok'); } },
    openAddStation: () => { const name = prompt('اسم المحطة:'); if (!name) return; const url = prompt('رابط البث المباشر (HTTPS):'); if (!url) return; state.customRadios.push({ id: 'cust_' + Date.now(), name: name.trim(), cat: 'محطاتي المضافة', badge: 'مخصص', url: url.trim(), desc: 'محطة مضافة بواسطة المستخدم' }); localStorage.setItem(LS.customRadios, JSON.stringify(state.customRadios)); renderRadioView(); toast('تمت إضافة المحطة', 'ok'); },
    openSurah, setWorshipTab, setStoryTab: t => { state.storyTab = t; renderWorshipView(); },
    openStory: id => { state.selectedStory = id; renderWorshipView(); }, openStoryDirect: id => { state.worshipTab = 'stories'; state.selectedStory = id; setView('worship'); },
    closeStory: () => { state.selectedStory = null; renderWorshipView(); },
    playStory: id => { const st = [...D.stories.prophets, ...D.stories.companions].find(x => x.id === id); if (st) A.playTrack({ id: 'st_' + st.id, title: st.title, subtitle: st.subtitle, url: st.audioUrl, isLive: false, kind: 'story', badge: 'قصة صوتية' }); },
    queueStory: id => { const st = [...D.stories.prophets, ...D.stories.companions].find(x => x.id === id); if (st) { A.addToQueue({ id: 'st_' + st.id, title: st.title, subtitle: st.subtitle, url: st.audioUrl, isLive: false, kind: 'story', badge: 'قصة صوتية' }); toast('أُضيفت القصة للطابور', 'ok'); } },
    shareStoryLesson: id => { const st = [...D.stories.prophets, ...D.stories.companions].find(x => x.id === id); if (st) generateShareCard('العِبرة المستفادة', st.lesson, st.title); },
    openAdhkar: k => { state.worshipTab = 'adhkar'; state.adhkarTab = k; setView('worship'); },
    tapDhikr: btn => { let n = parseInt(btn.getAttribute('data-rem'), 10); if (n > 1) { n--; btn.setAttribute('data-rem', String(n)); btn.textContent = 'التكرار المتبقي: ' + n; } else { btn.setAttribute('data-rem', '0'); btn.textContent = '✓ تم بحمد الله'; btn.classList.remove('btn-primary'); } },
    incTasbih: () => { state.tasbihCount++; localStorage.setItem(LS.tasbih, String(state.tasbihCount)); if ($('#tasbih-num')) $('#tasbih-num').textContent = state.tasbihCount; },
    resetTasbih: () => { state.tasbihCount = 0; localStorage.setItem(LS.tasbih, '0'); if ($('#tasbih-num')) $('#tasbih-num').textContent = '0'; },
    saveNotepad: () => { localStorage.setItem(LS.notepad, ($('#notepad-area') || {}).value || ''); toast('تم حفظ الملاحظات', 'ok'); },
    setLibraryTab: t => { state.libraryTab = t; renderLibraryView(); }, renderLibraryView,
    playOfflineItem: async id => { const rec = await A.getMediaRecord(id); if (rec && rec.blob) A.playTrack({ id: rec.id, title: rec.title, subtitle: rec.subtitle, url: URL.createObjectURL(rec.blob), isLive: false, kind: rec.kind, badge: 'أوفلاين', offline: true }); },
    exportOfflineItem: async id => { const rec = await A.getMediaRecord(id); if (rec && rec.blob) { const a = document.createElement('a'); a.href = URL.createObjectURL(rec.blob); a.download = (rec.title || 'younis').replace(/[^\u0600-\u06FFa-zA-Z0-9_-]/g, '_') + '.mp3'; a.click(); } },
    deleteOfflineItem: async id => { await A.deleteMediaRecord(id); renderLibraryView(); toast('تم الحذف', 'ok'); },
    runGlobalSearch,
    setCityById: id => { const c = D.cities.find(x => x.id === id); if (c) { state.city = c; localStorage.setItem(LS.city, JSON.stringify(c)); tickPrayerAndClock(); toast(`تم ضبط المدينة: ${c.name}`, 'ok'); } },
    detectGPSCity: () => {
      if (!('geolocation' in navigator)) { toast('المتصفح لا يدعم GPS', 'warn'); return; }
      toast('جارٍ تحديد موقعك...', 'info');
      navigator.geolocation.getCurrentPosition(pos => {
        state.city = { id: 'gps', name: 'موقعي الحالي', country: 'GPS', lat: pos.coords.latitude, lng: pos.coords.longitude, tz: -new Date().getTimezoneOffset() / 60, method: 'Makkah' };
        localStorage.setItem(LS.city, JSON.stringify(state.city)); tickPrayerAndClock(); toast('تم ضبط المواقيت حسب موقعك أوفلاين!', 'ok');
      }, () => toast('تعذّر الحصول على الموقع — اختر المدينة من القائمة', 'warn'));
    },
    setTheme: t => { localStorage.setItem(LS.theme, t); applyVisuals(); },
    setBackdrop: id => { localStorage.setItem(LS.backdrop, id); applyVisuals(); },
    uploadCustomBg: input => {
      const file = input.files && input.files[0]; if (!file) return;
      const reader = new FileReader();
      reader.onload = () => { try { localStorage.setItem(LS.customBg, reader.result); localStorage.setItem(LS.backdrop, 'custom'); applyVisuals(); toast('تم تطبيق الخلفية المخصصة', 'ok'); } catch (e) { toast('الصورة كبيرة جداً', 'warn'); } };
      reader.readAsDataURL(file);
    },
    setDim: v => { localStorage.setItem(LS.dim, v); applyVisuals(); },
    setBlur: v => { localStorage.setItem(LS.blur, v); applyVisuals(); },
    openCarMode, closeCarMode, openClockMode, closeClockMode, checkUpdates, handleIslandToggle,
    androidOpenAppInfo: () => { if (A.isAndroid() && global.YounisAndroid.openAppInfoSettings) global.YounisAndroid.openAppInfoSettings(); },
    androidOpenOverlay: () => { if (A.isAndroid() && global.YounisAndroid.openOverlaySettings) global.YounisAndroid.openOverlaySettings(); }
  };
})(window);
