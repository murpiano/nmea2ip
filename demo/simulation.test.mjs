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
