# PROGRESS

Claude đọc file này khi bạn gõ `/next` và đánh dấu `[x]` sau khi `/check` đạt.
Cột **Phụ trách** quyết định `/next` sẽ đưa bước nào cho ai. Muốn đổi người phụ trách thì sửa trực tiếp file này.

| Xong | Bước | Nội dung | Phụ trách | Cần xong trước |
|---|---|---|---|---|
| [x] | 00 | Làm quen dự án, build | Hương (base) | — |
| [x] | 01 | Base64URL + Validators | Hương (base) | 00 |
| [x] | 02 | Command, MessageCodec, WireLog | Hương (base) | 01 |
| [ ] | 03 | Server TCP: bind, accept, thread | Hương (base) | 02 |
| [ ] | 04 | Dispatcher, phiên, PING, 128 KB, 45 s | Hương (base) | 03 |
| [ ] | 05 | Connection phía client + console client | Hương (base) | 04 |
| [ ] | 06 | Database + schema | Hương (base) | 05 |
| [ ] | 07 | UC-01, UC-02 server + OnlineRegistry (event) | Hương (base) | 06 |
| [ ] | 08 | JavaFX, đăng nhập, UC-03 heartbeat, khung màn hình | Hương (base) | 07 |
| [ ] | 09 | UC-04, UC-05 dự án | Hương | 08 |
| [ ] | 10 | UC-06, UC-07, UC-08 thành viên + lời mời | Hương | 09 |
| [ ] | 11 | UC-09, UC-10 tạo + giao task | Ngọc | 09 (giao cho người khác: 10) |
| [ ] | 12 | UC-11 Gantt | Ngọc | 11 |
| [ ] | 13 | UC-12, UC-13, UC-14 chi tiết, trạng thái, bình luận | Ngọc | 11 |
| [ ] | 14 | UC-15 upload file | Ngọc | 13 |
| [ ] | 15 | UC-16 download file | Ngọc | 14 |
| [ ] | 16 | UC-17 chat | Hương | 10 |
| [ ] | 17 | UC-18 báo hiệu cuộc gọi (TCP) | Hương | 10 |
| [ ] | 18 | UC-18 relay UDP | Hương | 17 |
| [ ] | 19 | UC-18 âm thanh + hình ảnh | Hương | 18 |
| [ ] | 20 | UC-19 đăng xuất | Hương | 17 |
| [ ] | 21 | Demo LAN 2 máy + tập review | Chung | tất cả |

Chia use case: **Hương** UC-04, 05, 06, 07, 08, 17, 18, 19 · **Ngọc** UC-09, 10, 11, 12, 13, 14, 15, 16 (mỗi người 8).
Trong lúc Hương làm base, Ngọc review từng Pull Request bằng `/explain` và `/quiz`.

## Nhật ký
<!-- Claude thêm một dòng sau mỗi bước: ngày · bước · ai làm · ghi chú ngắn -->
- 2026-12-02 · 00 · Hương · Orientation done; build OK (install/test exit 0, no tests yet); nc TCP/UDP + Base64URL padding tried
- 2026-12-02 · 01 · Hương · Base64Url + Validators (+password, not trimmed); 22 tests pass. Decided: plain integers keep leading zeros allowed (design literal); long text accepts LF only, client normalizes CRLF→LF in step 08
- 2026-12-02 · 02 · Hương · Command params for all 27 commands, MessageCodec (split keeps empty fields, RES|0 only for ERROR), WireLog (B64 decoded, password masked also in raw line, chunk length, cut at 200); 54 tests pass. Open for step 04: enum allowed values not stored in Command; LOGIN password 1–64 vs REGISTER 8–64
