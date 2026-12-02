---
description: Hướng dẫn chạy 3 terminal để xem tính năng và các dòng log socket tương ứng
argument-hint: <tên tính năng hoặc số bước, trống = các bước đã xong>
---
Hướng dẫn người dùng tự demo: $ARGUMENTS

1. Liệt kê lệnh cho Terminal 1 (server), Terminal 2 (client A) và Terminal 3 (client B), kèm cách chạy trên 2 máy LAN nếu cần.
2. Với từng thao tác trên giao diện (theo bảng ở Phần C của PLAYBOOK.md, chỉ gồm các tính năng đã xong trong PROGRESS.md): viết các dòng log **mong đợi** ở từng terminal theo thứ tự thời gian, và một câu giải thích cho mỗi dòng.
3. Thêm 1–2 thao tác "cố tình làm sai" (ví dụ gửi qua console client một request sai) để thấy server từ chối với đúng mã lỗi.

Không tự chạy server hay client. Người dùng tự chạy và đối chiếu.
