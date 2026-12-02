# Kịch bản test demo (bước 08–10, 16–20)

Phạm vi: đăng ký, đăng nhập, heartbeat, dự án, thành viên, lời mời, chat, gọi video (TCP + UDP), đăng xuất.
Các bước 11–15 (task, Gantt, file) là phần của Ngọc, **chưa có** trong bản này.

Mỗi mục có: thao tác → dòng log cần thấy ở **T1 (server)** → câu cần giải thích được. Đánh dấu `[x]` khi chạy đúng.

---

## 0. Chuẩn bị (1 lần)

| Việc | Lệnh / cách làm |
|---|---|
| Tắt AirPlay Receiver (macOS chiếm cổng 5000) | System Settings → General → AirDrop & Handoff → AirPlay Receiver: Off |
| Cho Terminal dùng micro (để gọi có tiếng) | System Settings → Privacy & Security → Microphone → bật cho Terminal / iTerm / IntelliJ |
| Xoá dữ liệu cũ (tuỳ chọn, để id bắt đầu từ 1) | `rm -f data/taskmanager.db` (khi server đang tắt) |
| Build | `mvn -q install -DskipTests` |

Mở 3 terminal ở thư mục dự án:

```bash
# T1 - server (TCP 5000, UDP 5001)
./scripts/run-server.sh

# T2 - client A (alice)
./scripts/run-client.sh

# T3 - client B (bob). Không chạy lại install cùng lúc với T2:
mvn -q -pl client javafx:run
```

Hai cửa sổ JavaFX có thể chồng lên nhau, dùng Cmd+` để chuyển.

Log đầu tiên ở T1:
```
[SOCK] UDP relay bound 0.0.0.0:5001, waiting in receive()
[SOCK] ServerSocket bound to 0.0.0.0:5000, waiting in accept()
```
- [ ] Hiểu: vì sao bind `0.0.0.0` (mọi card mạng → máy khác trong LAN vào được); TCP và UDP là 2 socket riêng.

---

## 1. Đăng ký + đăng nhập (UC-01, UC-02)

| # | Thao tác | Log T1 mong đợi |
|---|---|---|
| 1.1 | T2: "No account yet? Register" → `alice` / `password123` / `Alice` | `<< REQ\|1\|REGISTER\|alice\|***\|QWxpY2U {password=***, displayName="Alice"}` → `>> RES\|1\|OK\|1` |
| 1.2 | T2: Log in alice | `<< REQ\|2\|LOGIN\|alice\|***` → `>> RES\|2\|OK\|1\|QWxpY2U` |
| 1.3 | T3: đăng ký + đăng nhập `bob` / `password123` / `Bob` | tương tự, userId = 2 |
| 1.4 | T3: đăng ký lại `alice` | `>> RES\|..\|ERROR\|201\|...` → giao diện báo "Username already taken" |
| 1.5 | T3: đăng nhập bob sai mật khẩu | `ERROR\|202`, ô mật khẩu bị xoá |

- [ ] Trước 1.1 có `[SOCK] accept() -> new connection ..., thread client-N`: mỗi client một thread.
- [ ] Giải thích: mật khẩu Base64URL ≠ mã hoá, log in `***`; server lưu PBKDF2 + salt.

## 2. Heartbeat (UC-03)

| # | Thao tác | Log T1 |
|---|---|---|
| 2.1 | Ngồi im 15 s sau khi đăng nhập. **Mặc định PING/PONG không được in**; muốn thấy thì chạy server bằng `WIRELOG_PING=1 ./scripts/run-server.sh` | `<< REQ\|n\|PING` → `>> RES\|n\|OK\|PONG` (mỗi 15 s, mỗi client) |
| 2.2 | (tuỳ chọn) Ctrl+C server rồi chạy lại trong vòng 30 s | client hiện "Reconnecting..." rồi "Reconnected", T1 thấy LOGIN lại |

- [ ] Giải thích: server `setSoTimeout(45 s)`; 45 s không nhận gì → đóng. PING 15 s giữ kết nối.

## 3. Dự án (UC-04, UC-05)

| # | Thao tác (T2 – alice) | Log T1 |
|---|---|---|
| 3.1 | Màn hình My projects mở | `<< GET_PROJECTS` → `>> RES\|..\|OK\|0` (danh sách rỗng, hiện "No projects yet") |
| 3.2 | Tạo "Đồ án mạng", bỏ trống mô tả | `<< CREATE_PROJECT\|xJDhu...\|` (trường cuối rỗng) → `>> RES\|..\|OK\|1` → tự mở dự án |
| 3.3 | Tạo dự án tên toàn dấu cách | Nút báo "Project name is required", **không gửi gì** (client kiểm tra trước) |

- [ ] Giải thích: tên là Base64URL vì có dấu `|` hoặc tiếng Việt; trường rỗng vẫn giữ dấu `|`.

## 4. Thành viên + lời mời (UC-06, UC-07, UC-08)

| # | Thao tác | Log T1 |
|---|---|---|
| 4.1 | T2 (alice) trong dự án → tab **Members** | `<< GET_MEMBERS\|1` → `>> RES\|..\|OK\|1\|alice,QWxpY2U,OWNER,1` |
| 4.2 | Ô "Invite member": `bob` → Invite | `<< INVITE_MEMBER\|1\|bob` → `>> RES\|..\|OK\|1` (cho alice) và `>> EVT\|INVITATION\|1\|1\|<b64 tên>\|alice` (cho **bob**, không có REQ) |
| 4.3 | Mời bob lần nữa | `ERROR\|502` "bob already has a pending invitation" |
| 4.4 | Mời `nobody` / mời `alice` | `ERROR\|401` / client chặn "You cannot invite yourself" |
| 4.5 | T3 (bob): thẻ lời mời bên phải → **Accept** | `<< RESPOND_INVITE\|1\|ACCEPT` → `>> RES\|..\|OK\|1`, và `>> EVT\|MEMBER_JOINED\|1\|bob\|Qm9i` cho alice |
| 4.6 | T2: danh sách Members tự thêm bob (chấm xanh = online) | không có request mới: event cập nhật |

- [ ] Giải thích: event = server **đẩy** xuống, không có requestId; gửi sau khi commit DB.
- [ ] (Tuỳ chọn) Cho bob offline rồi alice mời một người khác → người đó nhận INVITATION ngay sau LOGIN OK.

## 5. Chat (UC-17)

Cả hai mở dự án "Đồ án mạng" → tab **Chat**.

| # | Thao tác | Log T1 |
|---|---|---|
| 5.1 | Mở tab Chat | `<< GET_CHAT_HISTORY\|1\|0\|50` → `>> RES\|..\|OK\|0` |
| 5.2 | alice gõ "Xin chào" → Send (hoặc Cmd+Enter) | `<< SEND_CHAT\|1\|WGluIGNow6Bv {content="Xin chào"}` → `>> RES\|..\|OK\|1\|<timestamp>` → `>> EVT\|CHAT_MESSAGE\|1\|1\|alice\|WGluIGNow6Bv\|<timestamp>` cho bob |
| 5.3 | bob chuyển sang tab Members, alice gửi thêm 1 tin | Tab của bob đổi thành **Chat (1)** |
| 5.4 | Ô trống / chỉ dấu cách | Nút Send bị khoá |
| 5.5 | Đóng tab rồi mở lại dự án | lịch sử tải lại, tin cũ ở trên, tin của mình bên phải (xanh) |

- [ ] Giải thích: lưu rồi mới đẩy → người offline đọc lại qua lịch sử; thời gian do server đặt; phân trang theo messageId.

## 6. Gọi video (UC-18) — TCP báo hiệu, UDP media

> Hình ảnh là **mẫu thử** (nền màu + tên + đồng hồ + bóng chạy), vì `pom.xml` chưa có thư viện webcam.
> Phần nén JPEG, chia gói ≤ 1200 byte, relay, ghép lại là thật. Âm thanh dùng micro thật (nếu macOS cho phép).

| # | Thao tác | Log T1 |
|---|---|---|
| 6.1 | T2 (alice) tab Members → nút **Call** cạnh bob | `<< CALL_INVITE\|1\|bob` → `>> RES\|..\|OK\|1` và `>> EVT\|CALL_INCOMING\|1\|1\|alice` cho bob; `[SOCK] call 1 RINGING alice -> bob` |
| 6.2 | T3 (bob) cửa sổ "alice is calling you" → **Accept** | `<< CALL_RESPOND\|1\|ACCEPT` → `>> RES\|..\|OK\|1\|<token bob>\|5001`, `>> EVT\|CALL_ACCEPTED\|1\|<token alice>\|5001` cho alice |
| 6.3 | (tự động) mỗi client mở UDP socket, gửi REGISTER | `[UDP] ... alice << REGISTER\|1\|<token>` → `[UDP] ... >> REGISTER_OK\|1` (2 lần: alice, bob) |
| 6.4 | (tự động) media chạy | rất nhiều dòng `[UDP] << MEDIA\|1\|<token>\|AUDIO\|...` và `\|VIDEO\|seq\|ts\|part\|total\|...  (≈1100 bytes)` rồi `>> ... relay` |
| 6.5 | Mỗi cửa sổ thấy hình người kia (to) và hình mình (nhỏ, góc phải). Bấm Mute / Camera off | log AUDIO hoặc VIDEO của bên đó dừng |
| 6.6 | bob bấm **Hang up** | `<< CALL_END\|1\|HANG_UP` → `>> RES\|..\|OK\|1`, `>> EVT\|CALL_ENDED\|1\|HANG_UP` cho alice; `[SOCK] call 1 removed (...), media tokens no longer valid` |

Các nhánh phụ (mỗi nhánh gọi lại từ đầu):

| # | Thao tác | Kết quả |
|---|---|---|
| 6.7 | bob bấm **Reject** | alice nhận `EVT\|CALL_REJECTED\|n`, cửa sổ "bob rejected the call" |
| 6.8 | alice bấm **Cancel** khi đang đổ chuông | bob nhận `EVT\|CALL_ENDED\|n\|CANCELLED` |
| 6.9 | Không ai nghe trong 30 s | cả hai nhận `EVT\|CALL_ENDED\|n\|NO_ANSWER` |
| 6.10 | Đang gọi, bấm **Ctrl+C ở T3** (bob mất kết nối đột ngột) | T1: `read() returned -1` hoặc `read error`, alice nhận `EVT\|CALL_ENDED\|n\|PEER_DISCONNECTED` |
| 6.11 | Nút Call bị khoá với người offline và với chính mình | — |

- [ ] Giải thích: TCP cho báo hiệu vì cần tin cậy; UDP cho media vì cần nhanh, mất gói thì bỏ qua (không gửi lại).
- [ ] Giải thích: REGISTER để server biết ip:port UDP của client (UDP không có kết nối); gửi lại mỗi 1 s, tối đa 5 lần.
- [ ] Giải thích: gói ≤ 1200 byte để không bị phân mảnh IP; token riêng từng người + địa chỉ đã đăng ký → người lạ không chèn được media; gói sai bị **bỏ và ghi log**, không trả lời.

Thử gói UDP sai (terminal thứ 4, khi server đang chạy):
```bash
echo -n "REGISTER|1|saitoken" | nc -u -w1 127.0.0.1 5001
```
T1: `[UDP] 127.0.0.1:xxxxx - << REGISTER|1|saitoken   -> DROPPED: unknown call or wrong token`, nc không nhận được gì.

## 7. Đăng xuất (UC-19)

| # | Thao tác | Log T1 |
|---|---|---|
| 7.1 | T3 (bob) nút **Log out** trên thanh trên cùng | `<< REQ\|n\|LOGOUT` → `>> RES\|n\|OK`; bob về màn hình đăng nhập, **không** có dòng `close` (kết nối vẫn mở) |
| 7.2 | T2 (alice) mở lại Members | bob chấm xám (offline) |
| 7.3 | bob đăng nhập lại trên cùng cửa sổ | LOGIN trên **cùng** cổng client cũ (A2) |
| 7.4 | Đang gọi thì bob bấm Log out | hỏi "End the call and log out?" → OK → alice nhận `CALL_ENDED\|n\|PEER_DISCONNECTED` |

- [ ] Giải thích: một hàm dọn dẹp chung (`OnlineRegistry.logout`) cho 3 trường hợp: LOGOUT, đóng app (`read()` = -1), mất kết nối 45 s.

## 8. Server kiểm tra lại (console, tuỳ chọn)

```bash
./scripts/run-console.sh
> LOGIN|alice|cGFzc3dvcmQxMjM
> SEND_CHAT|1|
> CALL_INVITE|1|alice
> CALL_END|99|HANG_UP
> LOGOUT
> LOGOUT
```
Mong đợi lần lượt: `OK`, `ERROR|101`, `ERROR|503`, `ERROR|407`, `OK`, `ERROR|203`.
(`cGFzc3dvcmQxMjM` = Base64URL của `password123`.)

---

## Lỗi hay gặp

| Hiện tượng | Cách xử lý |
|---|---|
| T1 không in gì / client "Connection refused" | AirPlay chiếm cổng 5000, hoặc server chưa build xong (lần đầu Maven tải thư viện lâu) |
| `getApplicationProperty: called with invalid property` | Cảnh báo của macOS với JavaFX 21, bỏ qua |
| Gọi được nhưng status "no microphone" | Cấp quyền Microphone cho ứng dụng terminal rồi chạy lại client |
| "Call failed (no answer from the UDP relay)" | UDP 5001 bị chặn (firewall), hoặc nhập địa chỉ server sai |
| Terminal chạy rất nhiều dòng `[UDP]` khi gọi | Bình thường: mọi datagram đều được log (quy định của dự án) |
