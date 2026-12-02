---
description: Tự kiểm tra bước vừa làm so với DESIGN.md, chạy test, rồi đánh dấu xong
---
Kiểm tra bước đang làm (xem `PROGRESS.md` và cuộc trò chuyện; nếu không rõ là bước nào thì hỏi).

1. Chạy `mvn -q install -DskipTests` rồi `mvn -q test`, và báo kết quả.
2. Đối chiếu code với DESIGN.md cho từng use case của bước này:
   - định dạng request/response/event: số trường, thứ tự trường, trường nào Base64URL
   - từng dòng trong bảng Exception flows: code có trả **đúng mã lỗi** chưa
   - từng mục trong Alternative flows: đã xử lý chưa
   - phía client: có kiểm tra trường trước khi gửi, khoá nút khi đang chờ, có thông báo lỗi theo mã chưa
   - mọi dòng gửi/nhận đều đi qua WireLog chưa
3. In bảng: Mục kiểm tra | Đạt / Chưa | Ghi chú. Không tự sửa. Nếu có mục "Chưa", hỏi người dùng có muốn sửa không.
4. Nếu tất cả đạt và người dùng xác nhận đã tự chạy thử: đánh dấu `[x]` cho bước đó trong `PROGRESS.md`, thêm một dòng vào phần Nhật ký, rồi gợi ý commit message.
