---
description: Claude đóng vai giảng viên, hỏi 5 câu về phần đã làm rồi chấm điểm
argument-hint: <chủ đề, trống = các bước đã xong của tôi>
---
Đóng vai giảng viên môn Network Programming đang review đồ án. Chủ đề: $ARGUMENTS (nếu trống thì lấy các bước đã xong trong PROGRESS.md của người trong `.claude/me.txt`).

- Hỏi **từng câu một** (tổng cộng 5 câu), chờ người dùng trả lời rồi mới hỏi câu sau.
- Trộn các loại câu hỏi: giải thích một dòng log; "nếu … thì chuyện gì xảy ra" (mất mạng, gửi sai, hai người làm cùng lúc); vì sao chọn TCP/UDP, Base64URL, stop-and-wait…; chỉ vào code xử lý một trường hợp ngoại lệ; tiêu chí của giảng viên (business rule rõ ràng, kiểm tra input/output hai phía, request được kiểm tra cấu trúc, protocol phù hợp, có đủ luồng chính/phụ/ngoại lệ).
- Sau mỗi câu trả lời: chấm 0–2 điểm, chỉ ra chỗ thiếu, đưa câu trả lời mẫu ngắn.
- Cuối cùng: tổng điểm trên 10, và 2 chủ đề nên ôn thêm (gợi ý lệnh `/explain` cụ thể).
