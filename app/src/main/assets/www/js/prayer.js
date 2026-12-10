(function(global) {
  'use strict';
  const D2R = Math.PI / 180, R2D = 180 / Math.PI;
  const sinD = d => Math.sin(d * D2R), cosD = d => Math.cos(d * D2R), tanD = d => Math.tan(d * D2R);
  const asinD = x => Math.asin(Math.max(-1, Math.min(1, x))) * R2D;
  const acosD = x => Math.acos(Math.max(-1, Math.min(1, x))) * R2D;
  const atan2D = (y, x) => Math.atan2(y, x) * R2D;
  const acotD = x => Math.atan(1 / x) * R2D;
  const fixAngle = a => (a % 360 + 360) % 360;
  const fixHour = h => (h % 24 + 24) % 24;

  const METHODS = {
    Makkah: { name: 'أم القرى (السعودية)', fajr: 18.5, isha: '90 min' },
    Egypt:  { name: 'الهيئة المصرية العامة للمساحة', fajr: 19.5, isha: 17.5 },
    MWL:    { name: 'رابطة العالم الإسلامي', fajr: 18, isha: 17 },
    ISNA:   { name: 'الجمعية الإسلامية بأمريكا', fajr: 15, isha: 15 },
    Karachi:{ name: 'جامعة كراتشي', fajr: 18, isha: 18 },
    Dubai:  { name: 'دبي / الإمارات', fajr: 18.2, isha: 18.2 }
  };

  function julianDate(year, month, day) {
    if (month <= 2) { year -= 1; month += 12; }
    const A = Math.floor(year / 100), B = 2 - A + Math.floor(A / 4);
    return Math.floor(365.25 * (year + 4716)) + Math.floor(30.6001 * (month + 1)) + day + B - 1524.5;
  }

  function sunPosition(jd) {
    const D = jd - 2451545.0;
    const g = fixAngle(357.529 + 0.98560028 * D);
    const q = fixAngle(280.459 + 0.98564736 * D);
    const L = fixAngle(q + 1.915 * sinD(g) + 0.020 * sinD(2 * g));
    const e = 23.439 - 0.00000036 * D;
    const RA = atan2D(cosD(e) * sinD(L), cosD(L)) / 15;
    return { decl: asinD(sinD(e) * sinD(L)), eqT: q / 15 - fixHour(RA) };
  }

  function midDay(jDate, t) { return fixHour(12 - sunPosition(jDate + t).eqT); }

  function sunAngleTime(jDate, lat, angle, t, direction) {
    const decl = sunPosition(jDate + t).decl;
    const noon = midDay(jDate, t);
    const cosVal = (-sinD(angle) - sinD(decl) * sinD(lat)) / (cosD(decl) * cosD(lat));
    if (cosVal < -1 || cosVal > 1) return direction === 'ccw' ? 5 : 19;
    const offset = acosD(cosVal) / 15;
    return noon + (direction === 'ccw' ? -offset : offset);
  }

  function asrTime(jDate, lat, factor, t) {
    const decl = sunPosition(jDate + t).decl;
    return sunAngleTime(jDate, lat, -acotD(factor + tanD(Math.abs(lat - decl))), t, 'cw');
  }

  function computePrayerTimes(date, lat, lng, tzOffsetHours, methodKey) {
    const m = METHODS[methodKey] || METHODS.Makkah;
    const jDate = julianDate(date.getFullYear(), date.getMonth() + 1, date.getDate()) - lng / (15 * 24);
    let times = { fajr: 5/24, sunrise: 6/24, dhuhr: 12/24, asr: 13/24, maghrib: 18/24, isha: 18/24 };
    for (let i = 0; i < 2; i++) {
      const fajr = sunAngleTime(jDate, lat, m.fajr, times.fajr, 'ccw');
      const sunrise = sunAngleTime(jDate, lat, 0.833, times.sunrise, 'ccw');
      const dhuhr = midDay(jDate, times.dhuhr);
      const asr = asrTime(jDate, lat, 1, times.asr);
      const maghrib = sunAngleTime(jDate, lat, 0.833, times.maghrib, 'cw');
      const isha = typeof m.isha === 'string' ? maghrib + parseFloat(m.isha) / 60 : sunAngleTime(jDate, lat, m.isha, times.isha, 'cw');
      times = { fajr: fajr/24, sunrise: sunrise/24, dhuhr: dhuhr/24, asr: asr/24, maghrib: maghrib/24, isha: isha/24 };
    }
    const tz = (typeof tzOffsetHours === 'number' && !isNaN(tzOffsetHours)) ? tzOffsetHours : (-date.getTimezoneOffset() / 60);
    const out = {};
    for (const k of Object.keys(times)) {
      let h = fixHour(times[k] * 24 + tz - lng / 15);
      if (k === 'dhuhr' || k === 'maghrib') h = fixHour(h + 1 / 60);
      out[k] = h;
    }
    return out;
  }

  function formatArabicTime(decimalHours) {
    const totalMins = Math.round(fixHour(decimalHours) * 60) % (24 * 60);
    const h24 = Math.floor(totalMins / 60), m = totalMins % 60;
    return `${(h24 % 12) || 12}:${String(m).padStart(2, '0')} ${h24 >= 12 ? 'م' : 'ص'}`;
  }

  function formatCountdown(ms) {
    const totalSec = Math.max(0, Math.floor(ms / 1000));
    const h = Math.floor(totalSec / 3600), m = Math.floor((totalSec % 3600) / 60), s = totalSec % 60;
    return `${String(h).padStart(2, '0')}:${String(m).padStart(2, '0')}:${String(s).padStart(2, '0')}`;
  }

  function hoursToDate(baseDate, decimalHours) {
    const d = new Date(baseDate.getFullYear(), baseDate.getMonth(), baseDate.getDate(), 0, 0, 0, 0);
    d.setMinutes(Math.round(fixHour(decimalHours) * 60));
    return d;
  }

  function getNextPrayer(now, lat, lng, tz, methodKey) {
    const todayTimes = computePrayerTimes(now, lat, lng, tz, methodKey);
    const order = [{key:'fajr',name:'الفجر'},{key:'dhuhr',name:'الظهر'},{key:'asr',name:'العصر'},{key:'maghrib',name:'المغرب'},{key:'isha',name:'العشاء'}];
    for (const p of order) {
      const target = hoursToDate(now, todayTimes[p.key]);
      if (target.getTime() > now.getTime()) {
        return { key: p.key, name: p.name, timeStr: formatArabicTime(todayTimes[p.key]), targetDate: target, remainingMs: target.getTime() - now.getTime(), times: todayTimes };
      }
    }
    const tomorrow = new Date(now.getTime() + 86400000);
    const tmrTimes = computePrayerTimes(tomorrow, lat, lng, tz, methodKey);
    const fajrTmr = hoursToDate(tomorrow, tmrTimes.fajr);
    return { key: 'fajr', name: 'الفجر', timeStr: formatArabicTime(tmrTimes.fajr), targetDate: fajrTmr, remainingMs: fajrTmr.getTime() - now.getTime(), times: todayTimes };
  }

  function calculateQibla(lat, lng) {
    const kLat = 21.422487 * D2R, kLng = 39.826206 * D2R, uLat = lat * D2R, dLng = kLng - lng * D2R;
    return fixAngle(Math.atan2(Math.sin(dLng), Math.cos(uLat) * Math.tan(kLat) - Math.sin(uLat) * Math.cos(dLng)) * R2D);
  }

  function formatDualDate(date) {
    const days = ['الأحد', 'الإثنين', 'الثلاثاء', 'الأربعاء', 'الخميس', 'الجمعة', 'السبت'];
    const dayName = days[date.getDay()];
    let hijri = '';
    try { hijri = new Intl.DateTimeFormat('ar-SA-u-ca-islamic-umalqura', { day: 'numeric', month: 'long', year: 'numeric' }).format(date); }
    catch (e) { try { hijri = new Intl.DateTimeFormat('ar-SA-u-ca-islamic', { day: 'numeric', month: 'long', year: 'numeric' }).format(date); } catch (e2) {} }
    let greg = '';
    try { greg = new Intl.DateTimeFormat('ar-EG', { day: 'numeric', month: 'long', year: 'numeric' }).format(date) + ' م'; }
    catch (e) { greg = date.toLocaleDateString('ar'); }
    return { dayName, hijri, greg, full: hijri ? `${dayName} • ${hijri} | ${greg}` : `${dayName} • ${greg}` };
  }

  global.YounisPrayer = { METHODS, computePrayerTimes, formatArabicTime, formatCountdown, getNextPrayer, calculateQibla, formatDualDate };
})(window);
