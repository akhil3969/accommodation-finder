import test from 'node:test';
import assert from 'node:assert/strict';
import { addMonths, canCompleteBooking, earliestMoveOut } from '../src/utils/bookings.js';

const today = new Date(2026, 10, 21, 12);

test('a confirmed stay cannot be completed before check-out', () => {
  assert.equal(canCompleteBooking({ status: 'CONFIRMED', checkOut: '2026-11-22' }, today), false);
});

test('a confirmed stay can complete on or after check-out', () => {
  for (const checkOut of ['2026-11-20', '2026-11-21']) {
    assert.equal(canCompleteBooking({ status: 'CONFIRMED', checkOut }, today), true);
  }
});

test('other states and missing dates do not offer completion', () => {
  for (const status of ['PENDING', 'REJECTED', 'CANCELLED', 'COMPLETED']) {
    assert.equal(canCompleteBooking({ status, checkOut: '2026-11-20' }, today), false);
  }
  assert.equal(canCompleteBooking({ status: 'CONFIRMED' }, today), false);
});

test('uses the local date at midnight and across year boundaries', () => {
  assert.equal(canCompleteBooking({ status: 'CONFIRMED', checkOut: '2027-01-01' },
    new Date(2027, 0, 1, 0, 0)), true);
});

test('minimum stay matches the server, including short months', () => {
  assert.equal(addMonths('2027-01-31', 1), '2027-02-28');
  assert.equal(addMonths('2026-12-15', 2), '2027-02-15');
  assert.equal(earliestMoveOut('2027-01-01', 6), '2027-06-30');
  assert.equal(earliestMoveOut('2027-01-01', 0), null);
});
