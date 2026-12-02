---
description: Giải thích một khái niệm, một đoạn code hoặc một dòng log (dễ hiểu, tiếng Việt)
argument-hint: <khái niệm | tên file/hàm | dòng log dán vào>
---
Người dùng cần hiểu: $ARGUMENTS

- Nếu đó là **dòng log** (có `<<`, `>>`, `[TCP]`, `[UDP]` hoặc `[SOCK]`): giải thích từng phần theo thứ tự: thời gian, kênh, địa chỉ ip:port của bên kia, user, chiều gửi, loại message (REQ/RES/EVT), requestId, lệnh hoặc event, từng trường (trường Base64URL thì giải mã ra luôn). Sau đó nói dòng này thuộc use case nào, bước nào trong Main flow hoặc mã lỗi nào trong DESIGN.md, và dòng log nào sẽ xuất hiện ngay sau nó ở terminal còn lại.
- Nếu đó là **khái niệm mạng**: giải thích bằng ví dụ đời thường, rồi chỉ chỗ dùng nó trong code của dự án (tên file, tên hàm), rồi nêu một câu giảng viên có thể hỏi kèm câu trả lời mẫu.
- Nếu đó là **code**: đọc file, giải thích luồng chạy, những chỗ chặn luồng (blocking), những thread liên quan và các trường hợp lỗi.

Không sửa code. Viết ngắn gọn, tối đa khoảng 40 dòng, trừ khi người dùng muốn chi tiết hơn.
