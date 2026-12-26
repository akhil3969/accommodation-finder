// ISO calendar dates compare lexically. Use the browser's local calendar date,
// not UTC: converting midnight to UTC can move it onto the previous day.
export function canCompleteBooking(booking, today = new Date()) {
  const date = [today.getFullYear(), String(today.getMonth() + 1).padStart(2, '0'),
    String(today.getDate()).padStart(2, '0')].join('-');
  return booking.status === 'CONFIRMED' && Boolean(booking.checkOut)
    && booking.checkOut <= date;
}

/** "2027-01-31" plus one month is "2027-02-28": the last day when the month is shorter, as on the server. */
export function addMonths(iso, months) {
  const [year, month, day] = iso.split('-').map(Number);
  const lastDay = new Date(Date.UTC(year, month + months, 0)).getUTCDate();
  return new Date(Date.UTC(year, month - 1 + months, Math.min(day, lastDay))).toISOString().slice(0, 10);
}

/** Earliest move-out a landlord's minimum stay allows, or null when there is no minimum. */
export function earliestMoveOut(checkIn, minStayMonths) {
  if (!checkIn || !minStayMonths) return null;
  const end = new Date(`${addMonths(checkIn, minStayMonths)}T00:00:00Z`);
  end.setUTCDate(end.getUTCDate() - 1);
  return end.toISOString().slice(0, 10);
}
