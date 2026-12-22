// ISO calendar dates compare lexically. Use the browser's local calendar date,
// not UTC: converting midnight to UTC can move it onto the previous day.
export function canCompleteBooking(booking, today = new Date()) {
  const date = [today.getFullYear(), String(today.getMonth() + 1).padStart(2, '0'),
    String(today.getDate()).padStart(2, '0')].join('-');
  return booking.status === 'CONFIRMED' && Boolean(booking.checkOut)
    && booking.checkOut <= date;
}
