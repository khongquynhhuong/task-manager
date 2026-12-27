# Kịch bản test demo (bước 08–20)

Phạm vi: đăng ký, đăng nhập, heartbeat, dự án, thành viên, lời mời, chat, gọi video (TCP + UDP), đăng xuất,
tạo và giao task (mục 9), biểu đồ Gantt (mục 10), chi tiết task / trạng thái / bình luận (mục 11),
upload file (mục 12), download file (mục 13).

Mỗi mục có: thao tác → dòng log cần thấy ở **T1 (server)** → câu cần giải thích được. Đánh dấu `[x]` khi chạy đúng.

---

## 0. Chuẩn bị (1 lần)

| Việc | Lệnh / cách làm |
|---|---|
| Tắt AirPlay Receiver (macOS chiếm cổng 5000) | System Settings → General → AirDrop & Handoff → AirPlay Receiver: Off |
| Cho Terminal dùng micro (để gọi có tiếng) | System Settings → Privacy & Security → Microphone → bật cho Terminal / VS Code / iTerm / IntelliJ (ứng dụng mà bạn gõ lệnh chạy client) |
| Cho Terminal dùng camera (để gọi có hình) | System Settings → Privacy & Security → Camera → bật cho cùng ứng dụng đó. Bật xong phải **tắt hẳn và mở lại** ứng dụng terminal |
| Xoá dữ liệu cũ (tuỳ chọn, để id bắt đầu từ 1) | `rm -f data/taskmanager.db` (khi server đang tắt) |
| Build | `mvn -q install -DskipTests` |

Mở 3 terminal ở thư mục dự án:

```bash
# T1 - server (TCP 5000, UDP 5001)
./scripts/run-server.sh

# T2 - client A (alice)
./scripts/run-client.sh

# T3 - client B (bob). Bỏ bước build vì T2 vừa build xong:
./scripts/run-client.sh --no-build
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

- [ ] (Chỉ khi server chạy với `WIRELOG_PING=1`) Trước 1.1 có `[SOCK] accept() -> new connection ..., thread client-N`: mỗi client một thread.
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

> Hình lấy từ **webcam** (thư viện `webcam-capture` + driver native). Không có camera hoặc macOS chưa cho quyền
> thì tự chuyển sang **hình mẫu thử** (nền màu + tên + đồng hồ + bóng chạy); dòng trạng thái của cửa sổ gọi ghi rõ
> `video: camera: ...` hay `video: test pattern (...)`. Âm thanh dùng micro thật.
> Các dòng hệ thống của macOS (`getApplicationProperty`, `IMKCFRunLoopWakeUpReliable`, `objc[...]`) đã được `run-client.sh` lọc bỏ.

| # | Thao tác | Log T1 |
|---|---|---|
| 6.1 | T2 (alice) tab Members → nút **Call** cạnh bob | `<< CALL_INVITE\|1\|bob` → `>> RES\|..\|OK\|1` và `>> EVT\|CALL_INCOMING\|1\|1\|alice` cho bob; `[CALL] call 1 RINGING alice -> bob` |
| 6.2 | T3 (bob) cửa sổ "alice is calling you" → **Accept** | `<< CALL_RESPOND\|1\|ACCEPT` → `>> RES\|..\|OK\|1\|<token bob>\|5001`, `>> EVT\|CALL_ACCEPTED\|1\|<token alice>\|5001` cho alice |
| 6.3 | (tự động) mỗi client mở UDP socket, gửi REGISTER | `[UDP] ... alice << REGISTER\|1\|<token>` → `[UDP] ... >> REGISTER_OK\|1` (2 lần: alice, bob) |
| 6.4 | (tự động) media chạy | rất nhiều dòng `[UDP] << MEDIA\|1\|<token>\|AUDIO\|...` và `\|VIDEO\|seq\|ts\|part\|total\|...  (≈1100 bytes)` rồi `>> ... relay` |
| 6.5 | Mỗi cửa sổ thấy hình người kia (to) và hình mình (nhỏ, góc phải). Bấm Mute / Camera off | log AUDIO hoặc VIDEO của bên đó dừng |
| 6.6 | bob bấm **Hang up** | `<< CALL_END\|1\|HANG_UP` → `>> RES\|..\|OK\|1`, `>> EVT\|CALL_ENDED\|1\|HANG_UP` cho alice; `[CALL] call 1 removed (...), media tokens no longer valid` |

Các nhánh phụ (mỗi nhánh gọi lại từ đầu):

| # | Thao tác | Kết quả |
|---|---|---|
| 6.7 | bob bấm **Reject** | alice nhận `EVT\|CALL_REJECTED\|n`, cửa sổ "bob rejected the call" |
| 6.8 | alice bấm **Cancel** khi đang đổ chuông | bob nhận `EVT\|CALL_ENDED\|n\|CANCELLED` |
| 6.9 | Không ai nghe trong 30 s | cả hai nhận `EVT\|CALL_ENDED\|n\|NO_ANSWER` |
| 6.10 | Đang gọi, bấm **Ctrl+C ở T3** (bob mất kết nối đột ngột) | T1: `read() returned -1` hoặc `read error`, alice nhận `EVT\|CALL_ENDED\|n\|PEER_DISCONNECTED` |
| 6.11 | Nút Call bị khoá với người offline và với chính mình | — |

### Test âm thanh trên **một** máy Mac

Hai client trên cùng máy dùng chung **một micro và một loa**: tiếng bạn nói vào micro → client alice gửi UDP →
server relay → client bob phát ra loa. Bạn sẽ nghe **lại chính giọng mình, trễ khoảng 0,1–0,3 s**.

1. **Đeo tai nghe** (nếu không, loa phát → micro thu lại → tiếng hú/vọng liên tục).
2. Gọi alice → bob, bob Accept.
3. Ở cửa sổ gọi của **bob** bấm **Mute** (chỉ còn micro của alice gửi đi, tránh nghe 2 lần).
4. Nói vào micro: nghe tiếng mình trễ một chút trong tai nghe = âm thanh đi đúng đường alice → server → bob.
5. Bấm Mute ở alice: tiếng dừng, T1 không còn dòng `|AUDIO|` từ alice.

Nếu có log `|AUDIO|` mà không nghe gì: thường là macOS chưa cho quyền Microphone (Java nhận được toàn số 0 = im lặng).
2 máy thật (bước 21) vẫn nên thử thêm một lần trước buổi review.

### Test webcam trên **một** máy Mac

1. Cấp quyền: System Settings → Privacy & Security → **Camera** → bật cho ứng dụng bạn dùng để chạy client
   (Terminal / VS Code). Bật xong **Cmd+Q ứng dụng đó rồi mở lại** (quyền chỉ áp dụng cho tiến trình mới).
2. Chạy T1 server, T2 alice, T3 bob như bình thường; alice gọi bob, bob Accept.
3. Đèn xanh cạnh camera MacBook sáng = chương trình đã mở camera.
4. Đọc dòng trạng thái dưới tiêu đề mỗi cửa sổ gọi:

   | Dòng trạng thái | Ý nghĩa |
   |---|---|
   | `video: camera: Camera MacBook Pro` | lấy hình từ webcam |
   | `video: test pattern (camera busy or access denied)` | camera đang bị client kia giữ, hoặc chưa có quyền |
   | `video: test pattern (no camera found)` | không thấy camera nào |
   | `video: test pattern (TimeoutException ...)` | liệt kê camera quá 5 s (thường là chờ hộp thoại xin quyền) |

5. Cách nhìn hình: trong cửa sổ của **bob**, hình **lớn** là hình của **alice** đi qua mạng
   (alice → UDP → server → UDP → bob); hình **nhỏ** góc phải là hình của chính bob (không qua mạng).
6. Kiểm tra đúng là đi qua mạng: alice bấm **Camera off** → hình lớn bên bob đứng yên,
   T1 không còn dòng `|VIDEO|` từ alice. Bấm lại → hình chạy tiếp.

Lưu ý khi chỉ có 1 máy: hai client cùng mở **một** camera. Nếu cả hai đều ghi `camera: ...` thì cả hai cửa sổ
đều thấy mặt bạn. Nếu một bên ghi `test pattern (camera busy ...)` thì bình thường: bên đó gửi hình mẫu,
bên kia vẫn gửi webcam thật, đủ để chứng minh đường đi của video. Khi demo 2 máy thì mỗi máy một camera.

Lỡ bấm "Don't Allow" ở hộp thoại xin quyền: bật lại trong System Settings như bước 1.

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

## 9. Tạo và giao task (UC-09, UC-10) — bước 11

Chuẩn bị: alice (owner) và bob (member) cùng mở dự án "Đồ án mạng" → tab **Tasks**.

| # | Thao tác | Log T1 |
|---|---|---|
| 9.1 | Mở tab Tasks (cả hai) | `<< GET_TASKS\|1` → `>> RES\|..\|OK\|0` → "No tasks yet" (alice thấy thêm form "New task") |
| 9.2 | alice: "Thiết kế DB", bỏ trống mô tả, Start 01/12, Due 05/12 → **Create task** | `<< CREATE_TASK\|1\|<b64>\|\|2026-12-01\|2026-12-05 {title="Thiết kế DB", description=""}` → `>> RES\|..\|OK\|1` và `>> EVT\|TASK_CREATED\|1\|1\|<b64>\|2026-12-01\|2026-12-05\|NOT_STARTED\|-` cho **bob** |
| 9.3 | bob: task tự hiện trong danh sách | không có request mới (event) |
| 9.4 | alice: chọn task → ô "Choose a member" → bob → **Assign** | `<< ASSIGN_TASK\|1\|bob` → `>> RES\|..\|OK\|1`, `>> EVT\|TASK_ASSIGNED\|1\|1\|bob` cho bob; cả hai thấy `@bob` |
| 9.5 | alice giao lại cho bob lần nữa | `OK\|1`, **không** có EVT (A3: không có gì thay đổi) |
| 9.6 | alice tạo task ngày trong quá khứ (vd 01/01 → 05/01) | được nhận (A3), danh sách hiện nhãn đỏ **Overdue** |
| 9.7 | Ô Due không chọn được ngày trước Start; tiêu đề toàn dấu cách | client chặn, **không gửi gì** |
| 9.8 | bob: không thấy form tạo / giao task | — |

Kiểm tra server chặn khi client bị bỏ qua (`./scripts/run-console.sh`, đăng nhập bob):
```
> CREATE_TASK|1|VA||2026-12-09|2026-12-01     -> ERROR|102 (start sau due)
> CREATE_TASK|1|VA||2026-02-30|2026-03-01     -> ERROR|102 (ngày không tồn tại)
> CREATE_TASK|1|VA||2026-12-01|2026-12-02     -> ERROR|302 (bob không phải owner)
> ASSIGN_TASK|99|bob                           -> ERROR|403
```
(alice: `ASSIGN_TASK|1|nobody` → `401`, giao cho người không trong dự án → `304`.)

- [ ] Giải thích: ngày đi dưới dạng `yyyy-MM-dd` (dễ đọc trong log, không lệch múi giờ); event chứa đủ dữ liệu để vẽ Gantt, client khác không phải hỏi lại.
- [ ] Giải thích: người gửi nhận RES, **người khác** nhận EVT; event gửi sau khi commit DB.

---

## 10. Biểu đồ Gantt (UC-11) — bước 12

Chuẩn bị: làm xong mục 9 (có vài task, một task đã giao cho bob, một task quá hạn).

| # | Thao tác | Log T1 / kết quả |
|---|---|---|
| 10.1 | bob mở tab **Gantt** | `<< GET_TASKS\|1` → `>> RES\|..\|OK\|n\|<taskId>,<b64>,<start>,<due>,<status>,<assignee>\|...` (mỗi lần mở tab gửi lại 1 lần) |
| 10.2 | Quan sát | mỗi task 1 thanh từ ngày bắt đầu đến hạn (tính cả 2 đầu); màu theo trạng thái (xám / xanh dương / xanh lá), **đỏ** = quá hạn; tên người được giao ghi trên thanh; vạch đỏ đứt = hôm nay; thanh tiến độ "x/n completed" |
| 10.3 | Để bob ở tab Gantt, alice tạo thêm task ở tab Tasks | bob nhận `EVT\|TASK_CREATED\|...`, thanh mới **tự hiện**, **không** có `GET_TASKS` mới |
| 10.4 | alice giao task đó cho bob | `EVT\|TASK_ASSIGNED\|...` → chữ trên thanh đổi thành `@bob` |
| 10.5 | Di chuột lên một thanh | tooltip: tên, ngày, số ngày, trạng thái, người được giao |
| 10.6 | Thu nhỏ cửa sổ | cột ngày co lại, quá hẹp thì chỉ hiện số ngày thứ Hai và có thanh cuộn ngang |
| 10.7 | Dự án chưa có task | "No tasks yet"; owner thấy nút **Create task** (chuyển sang tab Tasks) |

- [ ] Giải thích: server chỉ gửi **dữ liệu** (ngày, trạng thái, người được giao); trục thời gian, vẽ thanh, tính tiến độ là việc của client → giao thức nhỏ gọn.
- [ ] Giải thích: GET_TASKS không gửi mô tả (có thể dài); Gantt giữ cập nhật nhờ event, không hỏi lại server.

---

## 11. Chi tiết task, trạng thái, bình luận (UC-12, UC-13, UC-14) — bước 13

Chuẩn bị: 3 client: alice (owner), bob (được giao task 1), dave (member, **không** được giao). Có thể chạy thêm
`scripts/run-client.sh --no-build` lần thứ ba cho dave (mời và Accept như mục 4).

| # | Thao tác | Log T1 / kết quả |
|---|---|---|
| 11.1 | bob: tab Tasks → nháy đúp task 1 (hoặc **Open task**, hoặc bấm thanh trong Gantt) | 3 request: `<< GET_TASK_DESCRIPTION\|1` → `>> RES\|..\|OK\|<b64 mô tả>` (mô tả hiện dưới ngày, giữ xuống dòng; task không có mô tả → `OK\|` rỗng → "No description"), `<< GET_COMMENTS\|1` → `>> RES\|..\|OK\|0` và `<< GET_ATTACHMENTS\|1` → `>> RES\|..\|OK\|0` ("No comments yet", "No files") |
| 11.2 | bob: Status → **In progress** | `<< UPDATE_TASK_STATUS\|1\|IN_PROGRESS` → `>> RES\|..\|OK\|1\|IN_PROGRESS`, `>> EVT\|TASK_STATUS_CHANGED\|1\|1\|IN_PROGRESS\|bob` cho alice, dave; thanh Gantt đổi sang xanh dương |
| 11.3 | dave mở task 1 | ô Status **bị khoá** ("Only @bob or the owner can change the status") |
| 11.4 | alice (owner) đổi task 1 → Completed, rồi mở lại → In progress | cả hai đều OK (owner đổi được mọi task; A1 mở lại task đã xong) |
| 11.5 | alice chọn lại đúng trạng thái đang có | không gửi gì (client); qua console: `OK`, **không** có EVT (A2) |
| 11.6 | bob gõ bình luận có dấu `\|`, xuống dòng, tiếng Việt → Send (hoặc Ctrl+Enter) | `<< ADD_COMMENT\|1\|<b64> {content="..."}` → `>> RES\|..\|OK\|<commentId>\|<timestamp>`, `>> EVT\|COMMENT_ADDED\|1\|1\|<id>\|bob\|<b64>\|<timestamp>` cho người khác |
| 11.7 | dave đang mở task 1 | bình luận tự hiện, không có request mới |
| 11.8 | alice đang ở danh sách task | task 1 hiện nhãn **"1 new comment"**; mở task thì nhãn mất |
| 11.9 | Ô bình luận trống / toàn dấu cách | nút Send bị khoá |
| 11.10 | Đang gõ thì tắt server (Ctrl+C T1) rồi Send | bình luận đỏ "not sent - click to retry"; bật lại server, chờ "Reconnected", bấm vào để gửi lại (E5) |

Kiểm tra server qua console (đăng nhập dave):
```
> UPDATE_TASK_STATUS|1|COMPLETED     -> ERROR|303 (dave không phải người được giao, không phải owner)
> UPDATE_TASK_STATUS|1|DONE          -> ERROR|102
> UPDATE_TASK_STATUS|99|COMPLETED    -> ERROR|403
> ADD_COMMENT|1|ICAg                 -> ERROR|101 (ICAg = 3 dấu cách)
> GET_COMMENTS|1                     -> OK|n|<commentId>,<author>,<b64>,<timestamp>|...  (cũ nhất trước)
> GET_TASK_DESCRIPTION|1             -> OK|<b64 mô tả>   (task không có mô tả -> OK| với trường rỗng)
> GET_TASK_DESCRIPTION|99            -> ERROR|403
```

- [ ] Giải thích: trạng thái là chữ (`IN_PROGRESS`) không phải số → log dễ đọc; RES lặp lại trạng thái đã lưu để client luôn hiện đúng giá trị server giữ.
- [ ] Giải thích: quyền đổi trạng thái kiểm tra **ở server** (303), ô bị khoá trên giao diện chỉ là phụ; thời gian bình luận do server đặt.
- [ ] Giải thích: mô tả, bình luận và file là 3 request riêng → mở task nhanh, mỗi phần tải lại độc lập; mô tả (tối đa 2000 ký tự) không nằm trong GET_TASKS để danh sách task nhỏ gọn, chỉ tải khi mở task.

---

## 12. Đính kèm file (UC-15) — bước 14

Chuẩn bị: alice, bob đều là member dự án, cả hai đang mở task 1. Chuẩn bị sẵn 1 file vài MB (ví dụ PDF ~2,5 MB
→ 39 chunk), 1 file > 10 MB và 1 file rỗng (0 byte).

| # | Thao tác | Log T1 / kết quả |
|---|---|---|
| 12.1 | bob: **Attach file** → chọn file ~2,5 MB (tên có dấu, có dấu cách) | `<< UPLOAD_START\|1\|<b64>\|2500000\|39 {fileName="..."}` → `>> RES\|..\|OK\|<uploadId>`; sau đó 39 dòng `<< UPLOAD_CHUNK\|<uploadId>\|i\|...` → `>> RES\|..\|OK\|i` lần lượt (gửi 1 chunk, đợi OK rồi mới gửi chunk sau) |
| 12.2 | Trong lúc upload | thanh tiến trình chạy, chữ "Uploading ...: i/39 chunks"; nút Attach bị khoá |
| 12.3 | Hết chunk | `<< UPLOAD_END\|<uploadId>\|<sha256 64 ký tự>` → `>> RES\|..\|OK\|<fileId>`; bob thấy "Uploaded ..." và file trong danh sách |
| 12.4 | alice đang mở task 1 | `>> EVT\|FILE_ATTACHED\|1\|1\|<fileId>\|<b64>\|2500000\|bob` → file tự hiện, không có request mới |
| 12.5 | Kiểm tra ổ đĩa server | `data/files/<fileId>.bin` (không dùng tên người dùng), thư mục `data/files/tmp` trống |
| 12.6 | bob: upload lại, bấm **Cancel** giữa chừng | `<< UPLOAD_ABORT\|<uploadId>` → `>> RES\|..\|OK`, `[SOCK] upload .. discarded: aborted by the client`; "Upload cancelled" (A1) |
| 12.7 | Upload lại **cùng tên** | được fileId mới, danh sách có 2 dòng cùng tên (A3) |
| 12.8 | Chọn file > 10 MB / file rỗng | client báo "File is larger than 10 MB" / "The file is empty", **không gửi gì** (E1, E2) |
| 12.9 | Trong lúc upload, chat bên tab Chat | tin nhắn vẫn gửi/nhận bình thường xen giữa các chunk (A4) |
| 12.10 | Đang upload thì bấm **Log out** | hỏi "Cancel the upload and log out?" (UC-19); OK → server ghi `discarded: session ended`, `tmp` trống (E8) |
| 12.11 | Đang upload thì tắt server (Ctrl+C T1) | client báo lỗi kết nối + nút **Retry upload**; bật lại server, chờ "Reconnected", bấm Retry → upload lại từ đầu |

Kiểm tra server qua console (đăng nhập bob; `eC5iaW4` = "x.bin"):
```
> UPLOAD_START|1|eC5iaW4|10485761|161 -> ERROR|601 (lớn hơn 10 MB)
> UPLOAD_START|1|eC5iaW4|70000|1      -> ERROR|102 (totalChunks phải = ceil(70000/65536) = 2)
> UPLOAD_START|99|eC5iaW4|3|1         -> ERROR|403
> UPLOAD_START|1|eC5iaW4|3|1          -> OK|<uploadId>
> UPLOAD_CHUNK|<uploadId>|1|AQID      -> ERROR|602 (chỉ có chunk 0)
> UPLOAD_CHUNK|<uploadId>|0|AQI       -> ERROR|602 (chunk cuối phải đúng 3 byte)
> UPLOAD_END|<uploadId>|039058c6f2c0cb492c533b0a4d14ef77cc0f78abccced5287d84a1a2011cfb81 -> ERROR|604 (thiếu chunk, upload vẫn giữ)
> UPLOAD_CHUNK|<uploadId>|0|AQID      -> OK|0
> UPLOAD_END|<uploadId>|039058c6...cfb81 (đủ 64 ký tự như trên) -> OK|<fileId>
(Thử lại với 1 upload mới nhưng gửi UPLOAD_END với mã SHA khác -> ERROR|603, upload bị xoá, lệnh sau -> 406)
```
Để im 60 s sau UPLOAD_START → server ghi `discarded: no chunk for 60 s`, lệnh sau trả `ERROR|406` (E5).

- [ ] Giải thích: file đi trong chính kết nối TCP, chia 64 KB, Base64URL → mỗi dòng ~87 400 ký tự, dưới giới hạn 128 KB.
- [ ] Giải thích: stop-and-wait (đợi OK từng chunk) + SHA-256 ở cuối → không cần giao thức riêng mà vẫn đảm bảo file đúng.
- [ ] Giải thích: server lưu `<fileId>.bin`, không bao giờ dùng tên người dùng gửi lên → không thể ghi ra ngoài thư mục (`../../x`).
- [ ] Giải thích: upload gắn với phiên; mất kết nối / logout / 60 s im lặng → xoá file tạm.

---

## 13. Tải file về (UC-16) — bước 15

Chuẩn bị: file ~2,5 MB đã upload ở mục 12 (39 chunk). alice tải file bob gửi lên.

| # | Thao tác | Log T1 / kết quả |
|---|---|---|
| 13.1 | alice mở task 1 → bấm **Download** ở dòng file → chọn nơi lưu (tên mặc định = tên file) | `<< DOWNLOAD_START\|<fileId>` → `>> RES\|..\|OK\|<b64 tên>\|2500000\|39\|<sha256>` |
| 13.2 | Trong lúc tải | 39 dòng `<< DOWNLOAD_CHUNK\|<fileId>\|i` → `>> RES\|..\|OK\|i\|<b64 data>` lần lượt; thanh tiến trình "i/39 chunks"; các nút Download bị khoá (tải 1 file một lúc) |
| 13.3 | Tải xong | "Saved <đường dẫn>"; trong thư mục chỉ có file đúng tên, **không** còn `<tên>.part`; mở được file, giống hệt file gốc |
| 13.4 | Tải lại, bấm **Cancel** giữa chừng | client ngừng gửi DOWNLOAD_CHUNK, xoá `<tên>.part`, "Download cancelled"; **không** gửi gì cho server (A2) |
| 13.5 | Đang tải thì tắt server (Ctrl+C T1), bật lại | client báo lỗi + "n/39 chunks kept"; sau "Reconnected" **tự tải tiếp**: `DOWNLOAD_START` rồi chỉ các `DOWNLOAD_CHUNK` từ chunk n trở đi (A1); cũng có thể bấm **Retry download** |
| 13.6 | Xoá file `data/files/<fileId>.bin` trên server rồi bấm Download | `>> RES\|..\|ERROR\|900\|...`, "Server error, please try again" (E4) |
| 13.7 | Trong lúc tải, chat ở tab Chat | tin nhắn vẫn đi lại bình thường xen giữa các chunk |

Kiểm tra server qua console (đăng nhập alice; `<id>` = fileId của file `x.bin` 3 byte upload qua console ở mục 12; carol không phải member):
```
> DOWNLOAD_START|<id>       -> OK|eC5iaW4|3|1|039058c6f2c0cb492c533b0a4d14ef77cc0f78abccced5287d84a1a2011cfb81
> DOWNLOAD_CHUNK|<id>|0     -> OK|0|AQID
> DOWNLOAD_CHUNK|<id>|0     -> OK|0|AQID   (hỏi lại bao nhiêu lần cũng được: server không giữ trạng thái)
> DOWNLOAD_CHUNK|<id>|1     -> ERROR|602 (chỉ có chunk 0)
> DOWNLOAD_START|99         -> ERROR|405
carol> DOWNLOAD_START|<id>  -> ERROR|301
```

- [ ] Giải thích: client **kéo** từng chunk (stop-and-wait) → client tự điều khiển tốc độ, sự kiện vẫn đến xen giữa, và tải tiếp được sau khi mất kết nối vì server không giữ trạng thái tải.
- [ ] Giải thích: ghi vào `<tên>.part`, kiểm tra SHA-256 xong mới đổi tên → không bao giờ có file hỏng mang tên thật; SHA sai → xoá file tạm, "Download corrupted" (E5).
- [ ] Giải thích: mỗi DOWNLOAD_CHUNK đều kiểm tra lại quyền (member) và chỉ số chunk.

---

## Lỗi hay gặp

| Hiện tượng | Cách xử lý |
|---|---|
| T1 không in gì / client "Connection refused" | AirPlay chiếm cổng 5000, hoặc server chưa build xong (lần đầu Maven tải thư viện lâu) |
| Thấy dòng dạng `2026-12-03 00:37:35.627 java[66145:31909833] ...` (`getApplicationProperty`, `IMKCFRunLoopWakeUpReliable`) hoặc `objc[...]` | Do macOS in ra, vô hại. Client đang **không** chạy qua `./scripts/run-client.sh` (script lọc bỏ các dòng này). Tắt client và chạy lại bằng script |
| Gọi được nhưng status "no microphone" | Cấp quyền Microphone cho ứng dụng terminal rồi chạy lại client |
| "Call failed (no answer from the UDP relay)" | UDP 5001 bị chặn (firewall), hoặc nhập địa chỉ server sai |
| Terminal chạy rất nhiều dòng `[UDP]` khi gọi | Bình thường: mọi datagram đều được log (quy định của dự án) |
