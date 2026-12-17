// "Tomorrow 6:00 PM", "Sat 6:00 PM", "Sat, Dec 19 6:00 PM": the label the
// server's pushes read (it doesn't know time zones). Same as MeetTimes.label in the app.
export function meetTimeLabel(date, now = new Date()) {
  const time = date.toLocaleTimeString("en-US", { hour: "numeric", minute: "2-digit" });
  const day = (d) => new Date(d.getFullYear(), d.getMonth(), d.getDate()).getTime();
  const days = Math.round((day(date) - day(now)) / 86400000);
  if (days === 0) return time;
  if (days === 1) return `Tomorrow ${time}`;
  if (days >= 2 && days <= 6) return `${date.toLocaleDateString("en-US", { weekday: "short" })} ${time}`;
  return `${date.toLocaleDateString("en-US", { weekday: "short", month: "short", day: "numeric" })} ${time}`;
}

/** "2026-12-19" and "18:30" for date and time inputs, in local time. */
export function inputDate(d) {
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, "0")}-${String(d.getDate()).padStart(2, "0")}`;
}
export function inputTime(d) {
  return `${String(d.getHours()).padStart(2, "0")}:${String(d.getMinutes()).padStart(2, "0")}`;
}
