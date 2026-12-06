/** Mỗi người uống khoảng 2 lít/ngày; một tháng tính 30 ngày. */
const LITERS_PER_PERSON_DAY = 2
const DAYS = 30

/** Số bình cần mỗi tháng cho số người dùng, theo dung tích bình (lít); ít nhất 1 bình. */
export const jugsPerMonth = (people: number, jugLiters: number) =>
  Math.max(1, Math.ceil((people * LITERS_PER_PERSON_DAY * DAYS) / jugLiters))
