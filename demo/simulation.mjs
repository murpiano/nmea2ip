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
  const counts = usb ? [12, 8, 10, 9, 2, 0] : [10, 6, 8, 7, 1, 0];
  const satellites = counts.map((visible, index) => ({ visible: enabled ? visible : 0, used: enabled ? Math.max(0, visible - (index === 0 ? variation : 2)) : 0 }));
  const used = satellites.reduce((sum, satellite) => sum + satellite.used, 0);
  const fix = {
    source, quality: enabled ? 1 : 0, satellites, used,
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
  return fix;
}
