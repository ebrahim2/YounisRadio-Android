(function(global) {
  'use strict';
  const DB_NAME = 'YounisRadioDB_v10', DB_STORE = 'offline_media';
  const RESUME_KEY = 'younis_v10_resume', QUEUE_KEY = 'younis_v10_queue';
  const isAndroid = () => !!(global.YounisAndroid && typeof global.YounisAndroid.playAudio === 'function');
  const isDesktop = () => !!(global.chrome && global.chrome.webview && typeof global.chrome.webview.postMessage === 'function');

  function openDB() {
    return new Promise((resolve, reject) => {
      const req = indexedDB.open(DB_NAME, 1);
      req.onupgradeneeded = e => { if (!e.target.result.objectStoreNames.contains(DB_STORE)) e.target.result.createObjectStore(DB_STORE, { keyPath: 'id' }); };
      req.onsuccess = () => resolve(req.result);
      req.onerror = () => reject(req.error);
    });
  }
  async function saveMediaRecord(record) {
    const db = await openDB();
    return new Promise((res, rej) => { const tx = db.transaction(DB_STORE, 'readwrite'); tx.objectStore(DB_STORE).put(record); tx.oncomplete = () => res(true); tx.onerror = () => rej(tx.error); });
  }
  async function getMediaRecord(id) {
    const db = await openDB();
    return new Promise((res, rej) => { const req = db.transaction(DB_STORE, 'readonly').objectStore(DB_STORE).get(id); req.onsuccess = () => res(req.result || null); req.onerror = () => rej(req.error); });
  }
  async function listMediaRecords() {
    const db = await openDB();
    return new Promise((res, rej) => { const req = db.transaction(DB_STORE, 'readonly').objectStore(DB_STORE).getAll(); req.onsuccess = () => res((req.result || []).sort((a, b) => (b.createdAt || 0) - (a.createdAt || 0))); req.onerror = () => rej(req.error); });
  }
  async function deleteMediaRecord(id) {
    const db = await openDB();
    return new Promise((res, rej) => { const tx = db.transaction(DB_STORE, 'readwrite'); tx.objectStore(DB_STORE).delete(id); tx.oncomplete = () => res(true); tx.onerror = () => rej(tx.error); });
  }

  const audioEl = new Audio();
  audioEl.preload = 'none';
  const state = {
    current: null, playing: false, buffering: false,
    volume: parseFloat(localStorage.getItem('younis_v10_vol') || '0.9'),
    muted: false, currentTime: 0, duration: 0,
    visualizerStyle: localStorage.getItem('younis_v10_viz') || 'aura',
    eqEnabled: false, eqBands: [0, 0, 0, 0, 0],
    queue: [], sleepEndAt: 0, recording: false, recordStartAt: 0
  };
  try { state.queue = JSON.parse(localStorage.getItem(QUEUE_KEY) || '[]'); } catch (e) { state.queue = []; }

  const listeners = new Set();
  function emit() { listeners.forEach(fn => { try { fn(state); } catch (e) {} }); syncHost(); }
  function syncHost() {
    if (isDesktop()) {
      try {
        global.chrome.webview.postMessage(JSON.stringify({
          type: 'playerState',
          title: state.current ? state.current.title : 'يونس راديو',
          subtitle: state.current ? (state.buffering ? 'جارٍ الاتصال...' : (state.playing ? (state.current.subtitle || 'بث مباشر شغال الآن') : 'متوقف مؤقتاً')) : 'اختر محطة للاستماع',
          playing: state.playing, muted: state.muted, recording: state.recording
        }));
      } catch (e) {}
    }
  }
  function notifyIsland(kind, title, body, actionUrl) {
    if (isAndroid() && typeof global.YounisAndroid.notifyIsland === 'function') {
      try { global.YounisAndroid.notifyIsland(kind || 'info', title || '', body || '', actionUrl || ''); } catch (e) {}
    } else if (isDesktop()) {
      try { global.chrome.webview.postMessage(JSON.stringify({ type: 'islandNotify', kind: kind || 'info', title: title || '', body: body || '', actionUrl: actionUrl || '' })); } catch (e) {}
    }
  }

  function loadResumeMap() { try { return JSON.parse(localStorage.getItem(RESUME_KEY) || '{}'); } catch (e) { return {}; } }
  function saveResumePos(id, sec) {
    if (!id || !sec || sec < 5) return;
    const map = loadResumeMap();
    map[id] = { sec: Math.floor(sec), at: Date.now() };
    const keys = Object.keys(map);
    if (keys.length > 80) keys.sort((a, b) => map[a].at - map[b].at).slice(0, keys.length - 80).forEach(k => delete map[k]);
    localStorage.setItem(RESUME_KEY, JSON.stringify(map));
  }
  function getResumePos(id) { const m = loadResumeMap(); return m[id] ? m[id].sec : 0; }

  let audioCtx = null, sourceNode = null, analyser = null, eqFilters = [], eqConnected = false;
  const EQ_FREQS = [60, 230, 910, 3600, 14000];
  function tryAttachWebEQ() {
    if (isAndroid() || eqConnected) return false;
    try {
      const AC = global.AudioContext || global.webkitAudioContext;
      if (!AC) return false;
      audioCtx = audioCtx || new AC();
      if (audioCtx.state === 'suspended') audioCtx.resume();
      sourceNode = audioCtx.createMediaElementSource(audioEl);
      analyser = audioCtx.createAnalyser(); analyser.fftSize = 64;
      eqFilters = EQ_FREQS.map((freq, idx) => {
        const f = audioCtx.createBiquadFilter();
        f.type = idx === 0 ? 'lowshelf' : (idx === EQ_FREQS.length - 1 ? 'highshelf' : 'peaking');
        f.frequency.value = freq; f.gain.value = state.eqBands[idx] || 0; return f;
      });
      let chain = sourceNode;
      eqFilters.forEach(f => { chain.connect(f); chain = f; });
      chain.connect(analyser); analyser.connect(audioCtx.destination);
      eqConnected = true; return true;
    } catch (e) { return false; }
  }
  function setEQEnabled(enabled) {
    state.eqEnabled = !!enabled;
    if (enabled && !isAndroid() && audioEl.src && audioEl.src.startsWith('blob:')) tryAttachWebEQ();
    if (eqFilters.length) eqFilters.forEach((f, i) => { f.gain.value = state.eqEnabled ? (state.eqBands[i] || 0) : 0; });
    emit();
  }
  function setEQBand(idx, db) {
    state.eqBands[idx] = Math.max(-12, Math.min(12, db));
    if (eqFilters[idx] && state.eqEnabled) eqFilters[idx].gain.value = state.eqBands[idx];
    emit();
  }

  let activeBlobUrl = null, resumeTimer = null;
  async function playTrack(track) {
    if (!track || !track.url) return;
    state.current = Object.assign({ isLive: false, kind: 'radio', badge: 'MP3 HD' }, track);
    state.buffering = true; state.playing = false; state.currentTime = 0; state.duration = 0;
    emit();

    let finalUrl = track.url;
    if (!track.isLive && track.id) {
      try {
        const cached = await getMediaRecord(track.id);
        if (cached && cached.blob) {
          if (activeBlobUrl) URL.revokeObjectURL(activeBlobUrl);
          activeBlobUrl = URL.createObjectURL(cached.blob);
          finalUrl = activeBlobUrl; state.current.offline = true;
        }
      } catch (e) {}
    }
    const savedPos = (!track.isLive && track.id) ? getResumePos(track.id) : 0;

    if (isAndroid() && !finalUrl.startsWith('blob:')) {
      try {
        audioEl.pause();
        global.YounisAndroid.playAudio(finalUrl, track.title || 'يونس راديو', track.subtitle || 'بث مباشر', !!track.isLive, savedPos * 1000);
        state.playing = true; state.buffering = false; emit(); return;
      } catch (e) {}
    }

    try {
      audioEl.pause();
      audioEl.volume = state.muted ? 0 : state.volume;
      audioEl.src = finalUrl; audioEl.load();
      if (savedPos > 5) {
        const onMeta = () => { if (audioEl.duration && savedPos < audioEl.duration - 10) audioEl.currentTime = savedPos; audioEl.removeEventListener('loadedmetadata', onMeta); };
        audioEl.addEventListener('loadedmetadata', onMeta);
      }
      await audioEl.play();
      state.playing = true; state.buffering = false; updateMediaSession(); emit();
    } catch (err) {
      if (track.fallbackUrl && track.fallbackUrl !== finalUrl) {
        playTrack(Object.assign({}, track, { url: track.fallbackUrl, fallbackUrl: null })); return;
      }
      state.buffering = false; state.playing = false; emit();
      if (global.YounisApp && global.YounisApp.toast) global.YounisApp.toast('تعذّر تشغيل هذا الرابط حالياً — جرّب محطة أخرى', 'warn');
    }
  }

  function pause() { if (isAndroid()) { try { global.YounisAndroid.pauseAudio(); } catch (e) {} } audioEl.pause(); state.playing = false; state.buffering = false; emit(); }
  function resume() {
    if (!state.current) return;
    if (isAndroid() && !(audioEl.src && audioEl.src.startsWith('blob:'))) { try { global.YounisAndroid.resumeAudio(); } catch (e) {} state.playing = true; emit(); return; }
    if (!audioEl.src) { playTrack(state.current); return; }
    audioEl.play().then(() => { state.playing = true; emit(); }).catch(() => playTrack(state.current));
  }
  function togglePlay() {
    if (state.playing) pause();
    else if (state.current) resume();
    else if (global.YOUNIS_DATA && global.YOUNIS_DATA.radios.length) {
      const r = global.YOUNIS_DATA.radios[0];
      playTrack({ id: r.id, title: r.name, subtitle: r.desc, url: r.url, isLive: true, kind: 'radio', badge: r.badge });
    }
  }
  function stop() { if (isAndroid()) { try { global.YounisAndroid.stopAudio(); } catch (e) {} } audioEl.pause(); audioEl.removeAttribute('src'); state.playing = false; state.buffering = false; state.current = null; emit(); }
  function setVolume(v) {
    state.volume = Math.max(0, Math.min(1, v)); state.muted = state.volume === 0;
    localStorage.setItem('younis_v10_vol', String(state.volume));
    audioEl.volume = state.volume;
    if (isAndroid() && typeof global.YounisAndroid.setVolume === 'function') { try { global.YounisAndroid.setVolume(state.volume); } catch (e) {} }
    emit();
  }
  function toggleMute() {
    state.muted = !state.muted; audioEl.volume = state.muted ? 0 : state.volume;
    if (isAndroid() && typeof global.YounisAndroid.setVolume === 'function') { try { global.YounisAndroid.setVolume(state.muted ? 0 : state.volume); } catch (e) {} }
    emit();
  }
  function seekTo(sec) {
    if (!state.current || state.current.isLive) return;
    if (isAndroid() && !(audioEl.src && audioEl.src.startsWith('blob:'))) { try { global.YounisAndroid.seekTo(Math.floor(sec * 1000)); } catch (e) {} }
    else if (isFinite(audioEl.duration)) audioEl.currentTime = Math.max(0, Math.min(audioEl.duration, sec));
    state.currentTime = sec; emit();
  }

  function saveQueue() { localStorage.setItem(QUEUE_KEY, JSON.stringify(state.queue)); emit(); }
  function addToQueue(track) { state.queue.push(track); saveQueue(); }
  function removeFromQueue(idx) { state.queue.splice(idx, 1); saveQueue(); }
  function clearQueue() { state.queue = []; saveQueue(); }
  function playNextInQueue() { if (state.queue.length > 0) { const n = state.queue.shift(); saveQueue(); playTrack(n); return true; } return false; }

  async function downloadTrackOffline(track, onProgress) {
    try {
      const resp = await fetch(track.url);
      if (!resp.ok) throw new Error('HTTP ' + resp.status);
      const blob = await resp.blob();
      await saveMediaRecord({ id: track.id, title: track.title, subtitle: track.subtitle || '', kind: track.kind || 'surah', size: blob.size, createdAt: Date.now(), blob });
      notifyIsland('download', 'اكتمل التنزيل أوفلاين', track.title, '');
      if (onProgress) onProgress(100);
      return true;
    } catch (e) {
      if (isAndroid() && typeof global.YounisAndroid.openExternalUrl === 'function') global.YounisAndroid.openExternalUrl(track.url);
      else { const a = document.createElement('a'); a.href = track.url; a.download = (track.title || 'younis-audio') + '.mp3'; a.target = '_blank'; a.click(); }
      return false;
    }
  }

  let recAbort = null, recChunks = [];
  async function toggleRecording() {
    if (state.recording) { stopRecording(); return; }
    if (!state.current || !state.current.url) return;
    state.recording = true; state.recordStartAt = Date.now(); recChunks = [];
    notifyIsland('record', 'بدأ التسجيل المباشر', state.current.title, ''); emit();
    try {
      recAbort = new AbortController();
      const resp = await fetch(state.current.url, { signal: recAbort.signal });
      const reader = resp.body.getReader();
      (async () => {
        try { while (state.recording) { const { done, value } = await reader.read(); if (done) break; if (value) recChunks.push(value); if (recChunks.length > 2000) { stopRecording(); break; } } } catch (e) {}
      })();
    } catch (e) {
      if (global.YounisApp && global.YounisApp.toast) global.YounisApp.toast('ملاحظة: بعض الإذاعات تمنع تسجيل البث الخام عبر المتصفح.', 'info');
    }
  }
  async function stopRecording() {
    if (!state.recording) return;
    state.recording = false;
    if (recAbort) { try { recAbort.abort(); } catch (e) {} recAbort = null; }
    const durSec = Math.max(1, Math.round((Date.now() - state.recordStartAt) / 1000));
    const title = (state.current ? state.current.title : 'تسجيل') + ' — ' + new Date().toLocaleTimeString('ar-EG', { hour: '2-digit', minute: '2-digit' });
    if (recChunks.length > 0) {
      const blob = new Blob(recChunks, { type: 'audio/mpeg' });
      await saveMediaRecord({ id: 'clip_' + Date.now(), title, subtitle: `تسجيل مباشر (${durSec} ثانية)`, kind: 'clip', size: blob.size, createdAt: Date.now(), blob });
      notifyIsland('download', 'تم حفظ المقطع المسجّل', title, '');
      if (global.YounisApp && global.YounisApp.toast) global.YounisApp.toast('تم حفظ التسجيل في صفحة التنزيلات', 'ok');
    } else if (global.YounisApp && global.YounisApp.toast) {
      global.YounisApp.toast('تم إيقاف التسجيل', 'info');
    }
    recChunks = []; emit();
  }

  let sleepInterval = null;
  function setSleepTimer(minutes) {
    if (sleepInterval) { clearInterval(sleepInterval); sleepInterval = null; }
    if (!minutes || minutes <= 0) { state.sleepEndAt = 0; emit(); return; }
    state.sleepEndAt = Date.now() + minutes * 60000;
    const origVol = state.volume;
    sleepInterval = setInterval(() => {
      const rem = state.sleepEndAt - Date.now();
      if (rem <= 0) {
        clearInterval(sleepInterval); sleepInterval = null; state.sleepEndAt = 0;
        pause(); setVolume(origVol);
        notifyIsland('sleep', 'انتهى مؤقت النوم', 'تم إيقاف الصوت بهدوء — تصبح على خير', '');
        emit();
      } else if (rem <= 8000 && state.playing) {
        const f = Math.max(0.05, rem / 8000);
        audioEl.volume = origVol * f;
        if (isAndroid() && typeof global.YounisAndroid.setVolume === 'function') { try { global.YounisAndroid.setVolume(origVol * f); } catch (e) {} }
      }
    }, 500);
    emit();
  }

  audioEl.addEventListener('playing', () => { state.playing = true; state.buffering = false; emit(); });
  audioEl.addEventListener('waiting', () => { state.buffering = true; emit(); });
  audioEl.addEventListener('pause', () => { state.playing = false; state.buffering = false; emit(); });
  audioEl.addEventListener('timeupdate', () => {
    state.currentTime = audioEl.currentTime || 0;
    state.duration = isFinite(audioEl.duration) ? audioEl.duration : 0;
    if (state.current && !state.current.isLive && state.current.id && !resumeTimer) {
      resumeTimer = setTimeout(() => { saveResumePos(state.current.id, state.currentTime); resumeTimer = null; }, 4000);
    }
  });
  audioEl.addEventListener('ended', () => { state.playing = false; if (!playNextInQueue()) emit(); });

  function updateMediaSession() {
    if ('mediaSession' in navigator && state.current) {
      try {
        navigator.mediaSession.metadata = new MediaMetadata({ title: state.current.title, artist: state.current.subtitle || 'يونس راديو', album: 'يونس راديو v10', artwork: [{ src: 'assets/icon-192.png', sizes: '192x192', type: 'image/png' }] });
        navigator.mediaSession.setActionHandler('play', resume);
        navigator.mediaSession.setActionHandler('pause', pause);
        navigator.mediaSession.setActionHandler('nexttrack', () => global.YounisApp && global.YounisApp.nextStation());
        navigator.mediaSession.setActionHandler('previoustrack', () => global.YounisApp && global.YounisApp.prevStation());
      } catch (e) {}
    }
  }

  global.YounisNativeSync = function(playing, buffering, posMs, durMs) {
    state.playing = !!playing; state.buffering = !!buffering;
    state.currentTime = (posMs || 0) / 1000; state.duration = (durMs || 0) / 1000;
    if (state.current && !state.current.isLive && state.current.id && state.currentTime > 5) saveResumePos(state.current.id, state.currentTime);
    emit();
  };
  global.YounisHostCommand = function(cmd) {
    if (cmd === 'toggle') togglePlay();
    else if (cmd === 'play') resume();
    else if (cmd === 'pause') pause();
    else if (cmd === 'stop') stop();
    else if (cmd === 'mute') toggleMute();
    else if (cmd === 'next' && global.YounisApp) global.YounisApp.nextStation();
    else if (cmd === 'prev' && global.YounisApp) global.YounisApp.prevStation();
  };

  const vizCanvases = new Set(); let vizTime = 0;
  const stars = Array.from({ length: 26 }, () => ({ x: Math.random(), y: Math.random(), r: 1 + Math.random() * 2.2, sp: 0.3 + Math.random() * 0.9, ph: Math.random() * 6.28 }));
  function sampleSpectrum(bins) {
    const out = new Float32Array(bins);
    if (analyser && state.playing) {
      const raw = new Uint8Array(analyser.frequencyBinCount); analyser.getByteFrequencyData(raw);
      let sum = 0; for (let i = 0; i < raw.length; i++) sum += raw[i];
      if (sum > 20) { for (let i = 0; i < bins; i++) out[i] = raw[Math.min(raw.length - 1, Math.floor((i / bins) * raw.length))] / 255; return out; }
    }
    for (let i = 0; i < bins; i++) {
      if (!state.playing) out[i] = 0.06;
      else {
        const w = 0.42 + Math.sin(vizTime * 3.1 + i * 0.55) * 0.32 + Math.cos(vizTime * 5.3 - i * 0.35) * 0.22 + Math.sin(vizTime * 1.7 + i * 0.9) * 0.18;
        out[i] = Math.max(0.12, Math.min(1, w * (1 - Math.abs((i / (bins - 1)) - 0.5) * 0.7)));
      }
    }
    return out;
  }
  function drawViz(canvas, style) {
    const ctx = canvas.getContext('2d'), w = canvas.width, h = canvas.height;
    ctx.clearRect(0, 0, w, h);
    const accent = getComputedStyle(document.documentElement).getPropertyValue('--accent').trim() || '#10b981';
    const gold = getComputedStyle(document.documentElement).getPropertyValue('--gold').trim() || '#f59e0b';
    const spec = sampleSpectrum(20), avg = spec.reduce((a, b) => a + b, 0) / spec.length;
    if (style === 'bars') {
      const gap = 3, bw = Math.max(2, (w - gap * (spec.length - 1)) / spec.length);
      const grad = ctx.createLinearGradient(0, h, 0, 0); grad.addColorStop(0, accent); grad.addColorStop(1, gold);
      ctx.fillStyle = grad;
      for (let i = 0; i < spec.length; i++) { const bh = Math.max(3, spec[i] * (h * 0.88)); ctx.fillRect(i * (bw + gap), (h - bh) / 2, bw, bh); }
    } else if (style === 'silk') {
      for (let layer = 0; layer < 3; layer++) {
        ctx.beginPath(); ctx.strokeStyle = layer === 0 ? gold : accent; ctx.globalAlpha = layer === 0 ? 0.9 : (0.55 - layer * 0.15); ctx.lineWidth = layer === 0 ? 2.4 : 1.5;
        for (let x = 0; x <= w; x += 3) { const p = x / w, y = h / 2 + Math.sin(p * 10 + vizTime * (3.2 + layer) + layer * 1.4) * (h * 0.34) * (0.25 + avg * 0.9) * Math.sin(p * Math.PI); if (x === 0) ctx.moveTo(x, y); else ctx.lineTo(x, y); }
        ctx.stroke();
      }
      ctx.globalAlpha = 1;
    } else if (style === 'stars') {
      stars.forEach((st, idx) => {
        const pulse = state.playing ? (0.4 + spec[idx % spec.length] * 1.1) : 0.3;
        ctx.beginPath(); ctx.fillStyle = idx % 3 === 0 ? gold : accent;
        ctx.globalAlpha = Math.min(1, 0.25 + Math.abs(Math.sin(vizTime * 2 + st.ph)) * pulse);
        ctx.arc(((st.x + (state.playing ? vizTime * 0.02 * st.sp : 0)) % 1) * w, st.y * h, st.r * (0.65 + pulse * 0.55), 0, Math.PI * 2); ctx.fill();
      });
      ctx.globalAlpha = 1;
    } else if (style === 'pulse') {
      ctx.beginPath(); ctx.strokeStyle = accent; ctx.lineWidth = 2.2; ctx.lineCap = 'round';
      for (let x = 0; x <= w; x += 2) { const p = x / w, y = h / 2 + Math.sin(p * 26 - vizTime * 7) * (h * 0.42 * avg * Math.pow(Math.sin(p * Math.PI), 2)); if (x === 0) ctx.moveTo(x, y); else ctx.lineTo(x, y); }
      ctx.stroke();
    } else {
      const cx = w / 2, cy = h / 2, maxR = Math.min(w, h) * 0.46;
      for (let ring = 0; ring < 3; ring++) {
        ctx.beginPath(); ctx.strokeStyle = ring === 1 ? gold : accent; ctx.globalAlpha = state.playing ? (0.85 - ring * 0.22) : 0.28; ctx.lineWidth = 2.2 - ring * 0.4;
        ctx.arc(cx, cy, Math.max(4, maxR * (0.35 + ring * 0.26) * (0.78 + avg * 0.38)), 0, Math.PI * 2); ctx.stroke();
      }
      for (let i = 0; i < 12; i++) {
        const ang = (i / 12) * Math.PI * 2 + vizTime * 0.7, rr = maxR * (0.55 + spec[i % spec.length] * 0.42);
        ctx.beginPath(); ctx.fillStyle = i % 2 === 0 ? gold : accent; ctx.globalAlpha = state.playing ? 0.85 : 0.25;
        ctx.arc(cx + Math.cos(ang) * rr, cy + Math.sin(ang) * rr, 2.2, 0, Math.PI * 2); ctx.fill();
      }
      ctx.globalAlpha = 1;
    }
  }
  (function vizLoop() { vizTime += 0.035; vizCanvases.forEach(c => { if (c.isConnected && c.offsetParent !== null) drawViz(c, state.visualizerStyle); }); requestAnimationFrame(vizLoop); })();

  global.YounisAudio = {
    state, subscribe: fn => { listeners.add(fn); return () => listeners.delete(fn); },
    playTrack, pause, resume, togglePlay, stop, setVolume, toggleMute, seekTo,
    addToQueue, removeFromQueue, clearQueue, playNextInQueue, setSleepTimer,
    setEQEnabled, setEQBand, setVisualizerStyle: s => { state.visualizerStyle = s; localStorage.setItem('younis_v10_viz', s); emit(); },
    registerVisualizer: c => { if (c) vizCanvases.add(c); },
    downloadTrackOffline, toggleRecording, stopRecording, listMediaRecords, deleteMediaRecord, getMediaRecord,
    notifyIsland, isAndroid, isDesktop
  };
})(window);
