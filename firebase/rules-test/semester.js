import { Timestamp } from 'firebase/firestore';

// When the semester a moment is in ends, as semesterEnd() in ../firestore.rules and semesterAt() in
// Semester.kt work it out: semesters end with May 15, Aug 31 and Dec 19 in Boston, which is 4, 4 and 5
// hours behind UTC on those nights.
export function semesterEnd(now = Date.now()) {
  const year = new Date(now).getUTCFullYear();
  const ends = [
    Date.UTC(year, 4, 16, 4),
    Date.UTC(year, 8, 1, 4),
    Date.UTC(year, 11, 20, 5),
    Date.UTC(year + 1, 4, 16, 4),
  ];
  return Timestamp.fromMillis(ends.find((end) => now < end));
}
