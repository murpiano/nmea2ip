import { checksum, receiver, winner, coordinate } from './simulation.mjs';
function assert(value, message) { if (!value) throw new Error(message); }
const date = new Date('2026-12-13T10:00:00Z');
assert(checksum('GPGLL,4916.45,N,12311.12,W,225444,A,') === '$GPGLL,4916.45,N,12311.12,W,225444,A,*1D', 'Known NMEA checksum');
const phone = receiver('phone', 0, true, date);
const usb = receiver('usb', 0, true, date);
assert(winner(phone, usb).source === 'usb', 'Better receiver wins');
assert(winner(phone, receiver('usb', 0, false, date)).source === 'phone', 'Phone takes over after USB loss');
assert(winner({ ...phone, source: 'phone' }, { ...phone, source: 'usb' }).source === 'usb', 'USB wins equal scores');
for (const source of ['phone', 'usb']) {
  for (const enabled of [true, false]) {
    const fix = receiver(source, 15, enabled, date);
    for (const sentence of fix.sentences) {
      const body = sentence.slice(1, sentence.indexOf('*'));
      assert(checksum(body) === sentence, 'Every sentence has correct checksum');
    }
    const rmc = fix.sentences[0].split(',');
    const gga = fix.sentences[1].split(',');
    assert(rmc[1] === '100000.00' && rmc[9] === '131226', 'NMEA uses UTC date and time');
    assert(rmc[2] === (enabled ? 'A' : 'V'), 'Validity follows signal');
    assert(gga[6] === (enabled ? '1' : '0'), 'GGA quality follows signal');
    assert(Number(gga[7]) === fix.satellites.reduce((sum, s) => sum + s.used, 0), 'Satellite counts match GGA');
    if (enabled) {
      const latitude = Number(rmc[3].slice(0, 2)) + Number(rmc[3].slice(2)) / 60;
      assert(Math.abs(latitude - fix.lat) < 0.000001, 'NMEA latitude matches displayed fix');
      assert(rmc[3] === gga[2] && rmc[5] === gga[4], 'Atomic epoch has consistent position');
    } else assert(rmc[3] === '' && gga[2] === '', 'Invalid fix never leaks a stale position');
  }
}
assert(coordinate(54.999999999, 'dm') === '55° 0.0000′ N', 'Minutes carry correctly');
assert(coordinate(-19.999999999, 'dms', false) === '20° 0′ 0.00″ W', 'Seconds carry and west hemisphere');
assert(receiver('phone', 1, true, date).lat !== phone.lat, 'Simulation moves');
console.log('Simulation checks passed: checksum, source selection, signal loss, UTC, coordinates, satellite totals, rounding.');

// A full cycle must agree with the displayed constellation counts, not repeat
// navigation lines just to fill the terminal.
for (const source of ['phone', 'usb']) {
  const fix = receiver(source, 0, true, date);
  assert(fix.sentences.length >= 20 && fix.sentences.length <= 30, 'Full epoch contains 20–30 distinct messages');
  assert(new Set(fix.sentences).size === fix.sentences.length, 'Epoch contains no duplicated filler sentences');
  assert(fix.sentences.every(s => s.length + 2 <= 82), 'NMEA sentences fit the 82-byte limit including CRLF');
  const systems = [['GP',1],['GL',2],['GB',4],['GA',3],['GQ',5]];
  systems.forEach(([talker, systemId], index) => {
    const pages = fix.sentences.filter(s => s.startsWith(`$${talker}GSV`)).map(s=>s.slice(1,s.indexOf('*')).split(','));
    const prns = pages.flatMap(p => p.slice(4,-1).filter((_,i)=>i%4===0));
    assert(pages.every((p,i)=>Number(p[1])===pages.length && Number(p[2])===i+1), 'GSV pages have consistent numbering');
    assert(new Set(prns).size===fix.satellites[index].visible, 'GSV satellites match the visible bar');
    const gsa=fix.sentences.find(s=>s.startsWith('$GNGSA')&&s.slice(1,s.indexOf('*')).split(',').at(-1)===String(systemId)).split(',');
    const used=gsa.slice(3,15).filter(Boolean);
    assert(used.length===fix.satellites[index].used, 'GSA satellite count matches the used bar');
    assert(used.every(prn=>prns.includes(prn)), 'Every used satellite exists in GSV');
  });
}
const {wgs84ToSk42,appCoordinate}=await import('./simulation.mjs');
const converted=wgs84ToSk42(54.658703,19.934126);
assert(Math.abs(converted[0]-54.658912268553216)<1e-10 && Math.abs(converted[1]-19.936310218431576)<1e-10, 'Datum conversion retains the Android model');
assert(appCoordinate(-19.5,'dm')==='-19°30.0000′','Display uses the Android signed coordinate format');
console.log('Full-epoch checks passed: GSA/GSV totals, pagination, unique sentences, length, datum and format.');
