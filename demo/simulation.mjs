// Deterministic virtual receivers. All positions are synthetic, in WGS-84.
export function checksum(body) {
  return '$' + body + '*' + [...body].reduce((sum, char) => sum ^ char.charCodeAt(0), 0).toString(16).toUpperCase().padStart(2, '0');
}
export function score(fix) {
  return !fix || !fix.quality ? -1 : fix.quality * 10000 + fix.used * 100 - Math.trunc(fix.hdop) * 10;
}
export function winner(phone, usb) {
  return score(usb) >= score(phone) ? usb : phone;
}
export function coordinate(value, format, latitude = true) {
  const absolute = Math.abs(value);
  const suffix = latitude ? (value < 0 ? 'S' : 'N') : (value < 0 ? 'W' : 'E');
  if (format === 'd') return `${absolute.toFixed(6)}° ${suffix}`;
  // Round before splitting so no component displays 60 minutes/seconds.
  const units = format === 'dm' ? Math.round(absolute * 60 * 10000) : Math.round(absolute * 3600 * 100);
  const perDegree = format === 'dm' ? 600000 : 360000;
  const degrees = Math.floor(units / perDegree);
  const remainder = units % perDegree;
  if (format === 'dm') return `${degrees}° ${(remainder / 10000).toFixed(4)}′ ${suffix}`;
  return `${degrees}° ${Math.floor(remainder / 6000)}′ ${((remainder % 6000) / 100).toFixed(2)}″ ${suffix}`;
}
function nmeaCoordinate(value, latitude) {
  const minutes = Math.round(Math.abs(value) * 60 * 100000);
  return String(Math.floor(minutes / 6000000)).padStart(latitude ? 2 : 3, '0') + ((minutes % 6000000) / 100000).toFixed(5).padStart(8, '0');
}
export function receiver(source, seconds, enabled, date = new Date()) {
  const usb = source === 'usb';
  const variation = Math.floor(seconds / 7) % 3;
  const counts = usb ? [14, 8, 12, 10, 2, 0] : [12, 7, 10, 9, 2, 0];
  const satellites = counts.map((visible, index) => ({ visible: enabled ? visible : 0, used: enabled ? Math.min(12, Math.max(0, visible - (index === 0 ? variation + 2 : 1))) : 0 }));
  const used = satellites.reduce((sum, satellite) => sum + satellite.used, 0);
  const fix = {
    source, seconds, quality: enabled ? 1 : 0, satellites, used,
    hdop: usb ? 0.7 : 1.4,
    lat: 54.658703 + seconds * 0.000012 + (usb ? 0.000004 : 0),
    lon: 19.934126 + seconds * 0.000018 + (usb ? -0.000006 : 0),
    speed: 3.34, course: 40.94, altitude: usb ? 8.2 : 9.1,
  };
  const time = date.toISOString().slice(11, 19).replaceAll(':', '') + '.00';
  const day = String(date.getUTCDate()).padStart(2, '0') + String(date.getUTCMonth() + 1).padStart(2, '0') + String(date.getUTCFullYear()).slice(-2);
  const position = enabled ? `${nmeaCoordinate(fix.lat, true)},N,${nmeaCoordinate(fix.lon, false)},E` : ',,,';
  fix.sentences = [
    checksum(`GNRMC,${time},${enabled ? 'A' : 'V'},${position},${enabled ? fix.speed.toFixed(2) : ''},${enabled ? fix.course.toFixed(2) : ''},${day},,,${enabled ? 'A' : 'N'}`),
    checksum(`GNGGA,${time},${position},${fix.quality},${String(used).padStart(2, '0')},${enabled ? fix.hdop.toFixed(1) : ''},${enabled ? fix.altitude.toFixed(1) : ''},M,0.0,M,,`),
  ];
  fix.sentences.push(...fullEpoch(fix, date, time, position));
  return fix;
}

// Port of app/src/main/java/com/fixpipe/nmea2ip/Datum.kt.
export function wgs84ToSk42(lat, lon) {
  const a = 6378137, f = 1 / 298.257223563, b = a * (1 - f), e2 = f * (2 - f);
  const da = 6378245 - a, df = 1 / 298.3 - f;
  const phi = lat * Math.PI / 180, lambda = lon * Math.PI / 180;
  const sp = Math.sin(phi), cp = Math.cos(phi), sl = Math.sin(lambda), cl = Math.cos(lambda);
  const m = a * (1 - e2) / Math.pow(1 - e2 * sp * sp, 1.5);
  const n = a / Math.sqrt(1 - e2 * sp * sp);
  const dPhi = (23.92 * sp * cl - 141.27 * sp * sl + 80.9 * cp + da * n * e2 * sp * cp / a + df * (m * a / b + n * b / a) * sp * cp) / m;
  const dLambda = (23.92 * sl + 141.27 * cl) / (n * cp);
  return [lat + dPhi * 180 / Math.PI, lon + dLambda * 180 / Math.PI];
}

export function appCoordinate(value, format) {
  return (value < 0 ? '-' : '') + coordinate(Math.abs(value), format).replace(/ [NSEW]$/, '').replaceAll(' ', '');
}

// One full multi-GNSS epoch: navigation messages, one GSA per constellation,
// and paginated GSV (at most four satellites per sentence).
function fullEpoch(fix, date, time, position) {
  const valid = fix.quality > 0;
  const quality = valid ? 'A' : 'N';
  const speed = valid ? fix.speed.toFixed(2) : '';
  const course = valid ? fix.course.toFixed(2) : '';
  const bodies = [
    `GNVTG,${course},T,,M,${speed},N,${valid ? (fix.speed * 1.852).toFixed(2) : ''},K,${quality}`,
    `GNGLL,${position},${time},${valid ? 'A' : 'V'},${quality}`,
    `GNGNS,${time},${position},${quality.repeat(5)},${String(fix.used).padStart(2, '0')},${valid ? fix.hdop.toFixed(1) : ''},${valid ? fix.altitude.toFixed(1) : ''},0.0,,`,
    `GNZDA,${time},${String(date.getUTCDate()).padStart(2, '0')},${String(date.getUTCMonth() + 1).padStart(2, '0')},${date.getUTCFullYear()},00,00`,
    `GNGST,${time},${valid ? '1.2,0.9,0.6,40.9,0.7,0.8,1.1' : ',,,,,,'}`,
    'GNDTM,W84,,0.0,N,0.0,E,0.0,W84',
  ];
  const systems = [['GP', 1, 1], ['GL', 65, 2], ['GB', 201, 4], ['GA', 301, 3], ['GQ', 193, 5]];
  systems.forEach(([talker, start, system], index) => {
    const satellite = fix.satellites[index];
    const ids = Array.from({length: 12}, (_, i) => i < satellite.used ? String(start + i).padStart(2, '0') : '');
    bodies.push(`GNGSA,A,${valid ? 3 : 1},${ids.join(',')},${valid ? (fix.hdop * 1.4).toFixed(1) : ''},${valid ? fix.hdop.toFixed(1) : ''},${valid ? (fix.hdop * 1.1).toFixed(1) : ''},${system}`);
    const pages = Math.max(1, Math.ceil(satellite.visible / 4));
    for (let page = 0; page < pages; page++) {
      const entries = [];
      for (let i = page * 4; i < Math.min(page * 4 + 4, satellite.visible); i++) {
        entries.push(String(start + i).padStart(2, '0'), String(15 + (i * 13 + index * 7) % 70).padStart(2, '0'), String((i * 37 + index * 53) % 360).padStart(3, '0'), String(28 + (i * 3 + Math.floor(fix.seconds / 3)) % 20));
      }
      bodies.push(`${talker}GSV,${pages},${page + 1},${String(satellite.visible).padStart(2, '0')}${entries.length ? ',' + entries.join(',') : ''},1`);
    }
  });
  return bodies.map(checksum);
}
