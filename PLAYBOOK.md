# PLAYBOOK — Làm từng bước với Claude Code

Tài liệu này dành cho cả hai thành viên. Chỉ cần làm theo đúng thứ tự dưới đây là xây xong ứng dụng và hiểu được từng phần.

---

## Phần A — Chuẩn bị (làm một lần)

1. Cài **JDK 21**, **Maven 3.9+**, **Git** và **Claude Code**. Kiểm tra bằng `java -version`, `mvn -v`, `claude --version`.
2. Giải nén thư mục `task-manager`, đưa lên một repo GitHub riêng của nhóm (private), rồi cả hai cùng clone về.
3. Mở terminal ở thư mục `task-manager`, gõ `claude`.
4. Gõ `/next`. Claude sẽ đọc `CLAUDE.md`, `PROGRESS.md`, rồi bắt đầu bước đầu tiên chưa xong.

### Các lệnh dùng trong Claude Code

| Lệnh | Tác dụng |
|---|---|
| `/next` | Làm bước tiếp theo **của bạn** trong `PROGRESS.md` (Claude hỏi bạn là ai ở lần đầu) |
| `/step 09` | Làm đúng bước 09 (dùng khi hai người làm song song) |
| `tiếp` | Chỉ dùng khi bước lớn bị chia đôi (STEP 14, 18, 19) |
| `/explain <chủ đề hoặc dòng log>` | Giải thích một khái niệm, một đoạn code hoặc **một dòng log** |
| `/check` | Claude tự kiểm tra bước vừa làm có đúng DESIGN.md không, chạy test, rồi đánh dấu xong |
| `/demo` | Hướng dẫn chạy 3 terminal để xem tính năng vừa làm và log tương ứng |
| `/quiz` | Claude đóng vai giảng viên, hỏi bạn 5 câu về phần đã làm rồi chấm điểm |

> Mỗi lần `/next`, Claude làm trọn một bước và giải thích ngắn gọn (mỗi lệnh socket một câu "vì sao"). Muốn hiểu sâu chỗ nào thì hỏi thêm hoặc dùng `/explain`.

### Cách mở 3 terminal khi chạy thử

```
┌──────────────── Terminal 1: SERVER ───────────────┐
│ ./scripts/run-server.sh                            │
│ 10:14:58.100 [SOCK] ServerSocket bound 0.0.0.0:5000│
│ 10:15:00.220 [SOCK] accept() -> 127.0.0.1:53122    │
│ 10:15:02.481 [TCP] 127.0.0.1:53122 alice << REQ|...│
└────────────────────────────────────────────────────┘
┌──── Terminal 2: CLIENT A ────┐ ┌──── Terminal 3: CLIENT B ────┐
│ ./scripts/run-client.sh      │ │ ./scripts/run-client.sh      │
│ ... alice >> REQ|5|...       │ │ ... bob << EVT|...           │
└──────────────────────────────┘ └──────────────────────────────┘
        + 2 cửa sổ JavaFX (alice, bob)
```
Quy ước log: `<<` = chương trình này **nhận** từ socket, `>>` = chương trình này **gửi** vào socket.

---

## Phần B — Lộ trình 22 bước

Mỗi bước gồm: mục tiêu, phần design liên quan, file cần sửa, khái niệm mạng cần hiểu, điều kiện xong, và câu hỏi giảng viên có thể hỏi.
Claude đọc phần này khi bạn gõ `/next` hoặc `/step`.

### Giai đoạn 1 — Base (Hương làm STEP 00–08)

Base gồm toàn bộ hạ tầng mạng, protocol, database, màn hình khung, cùng UC-01..03. Sau base, mỗi người chỉ còn cắm thêm use case của mình vào, không phải sửa lại nền.
Ngọc không gõ ở giai đoạn này nhưng **phải hiểu base**, vì giảng viên hỏi ai cũng được. Sau mỗi bước base, Hương mở Pull Request; Ngọc đọc diff, chạy `/explain` trên các đoạn socket, chạy `/quiz` về bước đó, rồi mới merge.

#### STEP 00 — Làm quen dự án
- **Mục tiêu:** hiểu cấu trúc 3 module (`common`, `server`, `client`), chạy `mvn -q install -DskipTests` thành công, đọc lướt DESIGN.md mục 8–10.
- **File:** không sửa code.
- **Khái niệm:** client/server, cổng (port) TCP 5000 và UDP 5001, vì sao client không bao giờ kết nối trực tiếp với nhau.
- **Xong khi:** build chạy được; giải thích được sơ đồ kiến trúc bằng lời của mình.
- **Giảng viên có thể hỏi:** Vì sao cần module `common`? (Client và server dùng chung một định dạng message và một bộ luật kiểm tra, nên không thể lệch nhau.)

#### STEP 01 — Base64URL và luật kiểm tra trường
- **Design:** mục 10 (trường nào mã hoá), mục 12 (Field formats, Field rules).
- **File:** `common/…/Base64Url.java`, `Validators.java` + test trong `common/src/test/java`.
- **Khái niệm:** vì sao văn bản tự do phải mã hoá (dấu `|` và xuống dòng sẽ phá cấu trúc dòng); UTF-8 là gì; Base64URL khác Base64 thường ở chỗ nào; vì sao bỏ padding `=`.
- **Xong khi:** test qua hết, có cả các trường hợp biên (tên đăng nhập 3 và 32 ký tự, ngày 2026-02-30, chuỗi tiếng Việt).
- **Giảng viên có thể hỏi:** Base64URL có phải mã hoá bảo mật không? (Không, chỉ đổi cách biểu diễn; mật khẩu được bảo vệ bằng PBKDF2 ở server.)

#### STEP 02 — Định dạng message, danh sách lệnh, log
- **Design:** mục 10, 11, 12, 14.0; bảng Request của từng use case.
- **File:** `Command.java` (điền tham số cho **mọi** lệnh), `MessageCodec.java`, `WireLog.java` + test.
- **Khái niệm:** tách trường bằng `|` mà vẫn giữ trường rỗng; `requestId` dùng để làm gì; REQ/RES/EVT khác nhau thế nào.
- **Xong khi:** test phân tích dòng qua hết; `WireLog` in đúng định dạng mẫu ghi trong javadoc của nó (giải mã Base64URL, che mật khẩu, cắt dòng dài).
- **Giảng viên có thể hỏi:** Vì sao response phải mang lại `requestId`? (Vì event có thể chen vào giữa request và response, client ghép theo id chứ không ghép theo thứ tự đến.)

#### STEP 03 — Server TCP: bind, accept, một thread cho mỗi client ★ socket
- **Design:** mục 8 (Client Handlers), mục 9 (TCP, LF boundary).
- **File:** `ServerMain.java`, `TcpServer.java`, `ClientHandler.java` (đọc dòng, gửi dòng, đóng kết nối).
- **Khái niệm:** `ServerSocket` và `bind`; `accept()` chặn luồng và trả về một `Socket` mới; bắt tay 3 bước; vì sao mỗi client cần một thread riêng; luồng byte và dòng chữ (UTF-8, LF); `read()` trả về -1 nghĩa là phía bên kia đã đóng kết nối; vì sao `send()` phải `synchronized`.
- **Chạy thử:** tạm thời cho server trả lại nguyên dòng nhận được (echo); dùng `nc 127.0.0.1 5000` (Windows: `telnet` hoặc `ncat`) gõ vài dòng; mở 2 cửa sổ `nc` cùng lúc để thấy 2 thread.
- **Xong khi:** log `[SOCK]` hiện bind và accept; mỗi dòng gửi tới hiện `<<` và `>>` trên terminal server.
- **Giảng viên có thể hỏi:** Có 100 client thì server có 100 thread, có sao không? (Với quy mô đồ án thì chấp nhận được; quy mô lớn sẽ dùng thread pool hoặc NIO.)

#### STEP 04 — Dispatcher, phiên đăng nhập, PING và giới hạn ★ socket
- **Design:** 14.0 (4 bước kiểm tra), UC-03, mục 12 (dòng tối đa 128 KB), mục 13.
- **File:** `Dispatcher.java`, `Session.java`, `CommandHandler.java` (đã có), sửa `ClientHandler.java`.
- **Khái niệm:** vì sao phải kiểm tra theo thứ tự; vì sao server không tin client; đọc theo byte để chặn dòng quá 128 KB thay vì `readLine()` không giới hạn; `setSoTimeout()` và lỗi `SocketTimeoutException`; vì sao cần heartbeat ở tầng ứng dụng khi TCP đã "tin cậy".
- **Chạy thử bằng `nc`:** gửi `REQ|1|PING`, `abc`, `REQ|2|FOO`, `REQ|3|GET_PROJECTS` (chưa đăng nhập), `REQ|4|PING|x` (thừa trường), rồi ngồi im 45 s.
- **Log mong đợi:** `RES|1|OK|PONG`, `RES|0|ERROR|100|…`, `RES|2|ERROR|103|…`, `RES|3|ERROR|203|…`, `RES|4|ERROR|100|…`, sau 45 s là `[SOCK] idle 45 s -> close`.
- **Giảng viên có thể hỏi:** Vì sao lỗi định dạng có requestId là 0? (Dòng hỏng thì server không đọc được id thật.)

#### STEP 05 — Kết nối phía client và console client ★ socket
- **Design:** 14.0 (phần Client), mục 12.
- **File:** `client/…/net/Connection.java`, `ConsoleClient.java`, `scripts/run-console.*`.
- **Khái niệm:** `new Socket(host, port)` (kết nối, lỗi Connection refused và timeout); vì sao cần một thread đọc riêng; bảng `requestId → CompletableFuture`; timeout 10 s; nhận event bất kỳ lúc nào.
- **Chạy thử:** server + console client; gõ `PING`, `b64 Xin chào`.
- **Xong khi:** console client gửi và nhận được; log hiện ở **cả hai** terminal và hai bên khớp nhau.
- **Giảng viên có thể hỏi:** Nếu server không trả lời thì client làm gì? (Sau 10 s coi là lỗi, mở khoá nút bấm, báo cho người dùng.)

---

#### STEP 06 — Cơ sở dữ liệu
- **Design:** mục 7 (business rules), các response ở mục 14.
- **File:** `server/…/db/Database.java`, `schema.sql` (đã có bản nháp, kiểm tra lại với DESIGN.md).
- **Khái niệm:** transaction (lỗi giữa chừng thì không lưu gì → 900); `PreparedStatement` chống SQL injection; unique index chống trùng khi hai request đến cùng lúc.
- **Xong khi:** server khởi động tạo được `data/taskmanager.db`; có test nhỏ cho `inTransaction`.

#### STEP 07 — UC-01 Đăng ký, UC-02 Đăng nhập (server) + hạ tầng event
- **File:** `handlers/AuthHandler.java`, `security/PasswordHasher.java`, `OnlineRegistry.java` (đủ cả `sendToUser` và `sendToProjectMembers`, để hai người dùng chung về sau).
- **Khái niệm:** PBKDF2 có muối (salt); một lỗi chung 202 cho sai tên lẫn sai mật khẩu; phiên stateful; đăng nhập mới thay phiên cũ (`EVT|SESSION_REPLACED`); server **chủ động đẩy** event (push) qua socket của người nhận, và chỉ gửi cho người đang online.
- **Chạy thử bằng console:** đăng ký `alice`, đăng ký trùng (201), đăng nhập sai (202), đăng nhập đúng, đăng nhập `alice` ở console thứ hai để thấy console thứ nhất nhận `SESSION_REPLACED`.

#### STEP 08 — Khung JavaFX, đăng nhập/đăng ký, heartbeat (UC-03), khung các màn hình
- **File:** `ClientApp.java`, `ui/LoginView.java`, `net/Heartbeat.java`, cùng **khung rỗng** cho `ui/ProjectListView`, `ui/ProjectView` (4 tab rỗng: Tasks, Gantt, Members, Chat), `ui/TaskDetailView`, `ui/CallWindow`, và `ui/ErrorMessages` (mã lỗi → câu thông báo).
- **Khái niệm:** thread giao diện và thread mạng; `Platform.runLater`; kiểm tra trường trước khi gửi; PING mỗi 15 s; tự kết nối lại mỗi 3 s, tối đa 10 lần.
- **Vì sao cần khung màn hình ở base:** để sau này hai người làm song song mà mỗi người sửa file / tab riêng, không đè lên nhau.
- **Chạy thử:** tắt server khi client đang mở → client hiện "Reconnecting…"; bật lại → client tự đăng nhập lại.

### Giai đoạn 2 — Use case (chia đôi, mỗi người 8 use case, làm song song)

Mỗi bước làm **trọn một lát cắt**: lệnh trong `Command` → handler ở server → giao diện ở client → event cho người khác → thử bằng 2 client.

| Hương — dự án, thành viên, giao tiếp | Ngọc — công việc, tiến độ, file |
|---|---|
| UC-04, 05, 06, 07, 08, 17, 18, 19 | UC-09, 10, 11, 12, 13, 14, 15, 16 |
| STEP 09, 10, 16, 17, 18, 19, 20 | STEP 11, 12, 13, 14, 15 |

Thứ tự để không phải chờ nhau: Hương làm STEP 09 (tạo dự án) **ngay sau base**, Ngọc bắt đầu STEP 11 khi STEP 09 đã merge. Trước khi có STEP 10 (mời thành viên), Ngọc thử giao task cho chính owner (owner cũng là thành viên).

#### STEP 09 — UC-04 Dự án của tôi, UC-05 Tạo dự án · Hương
- **File:** `handlers/ProjectHandler.java`, `ui/ProjectListView.java`.
- **Khái niệm:** danh sách `OK|count|item|item`; quyền được kiểm tra ở server chứ không chỉ ẩn nút trên giao diện.

#### STEP 10 — UC-06 Thành viên, UC-07 Mời, UC-08 Trả lời lời mời · Hương
- **File:** `handlers/MemberHandler.java`, tab Members trong `ui/ProjectView.java`, badge lời mời ở `ProjectListView`.
- **Khái niệm:** event cá nhân (INVITATION chỉ gửi cho người được mời) và event dự án (MEMBER_JOINED gửi cho các thành viên khác); lời mời của người offline được gửi ngay sau khi họ đăng nhập.
- **Chạy thử 2 client:** alice mời bob → bob thấy lời mời ngay → bob chấp nhận → alice thấy `MEMBER_JOINED`.

#### STEP 11 — UC-09 Tạo task, UC-10 Giao task · Ngọc
- **File:** `handlers/TaskHandler.java` (CREATE_TASK, ASSIGN_TASK, GET_TASKS), tab Tasks trong `ui/ProjectView.java`.
- **Khái niệm:** quyền theo vai trò (chỉ owner); kiểm tra ngày `startDate ≤ dueDate` ở cả hai phía; event `TASK_CREATED`, `TASK_ASSIGNED`.

#### STEP 12 — UC-11 Biểu đồ Gantt · Ngọc
- **File:** tab Gantt (`ui/GanttView.java`, vẽ bằng `Canvas` hoặc `Pane` + `Rectangle`).
- **Khái niệm:** client tự làm mới khi nhận event `TASK_*`, không cần hỏi lại server liên tục (không polling).

#### STEP 13 — UC-12 Chi tiết task, UC-13 Đổi trạng thái, UC-14 Bình luận · Ngọc
- **File:** `handlers/CommentHandler.java` (GET_COMMENTS, GET_ATTACHMENTS, ADD_COMMENT), UPDATE_TASK_STATUS trong `TaskHandler.java`, `ui/TaskDetailView.java`.
- **Khái niệm:** quyền "người được giao hoặc owner" (303); hai người sửa cùng lúc thì cập nhật đến sau thắng và mọi người đều nhận event; thời gian bình luận do server đặt.

#### STEP 14 — UC-15 Đính kèm file (upload) ★ socket · Ngọc
- **File:** `files/FileStore.java`, `handlers/FileHandler.java` (phần UPLOAD), nút Attach trong `TaskDetailView`.
- **Khái niệm:** cắt file thành mảnh 64 KB; stop-and-wait; ghi vào đúng vị trí (offset) bằng `RandomAccessFile`/`FileChannel`; SHA-256; hẹn giờ 60 s; vì sao lưu bằng `<fileId>.bin`.
- **Chạy thử:** file 5 MB (80 mảnh); thử file 11 MB (601); tắt client giữa chừng (server xoá file tạm).

#### STEP 15 — UC-16 Tải file về · Ngọc
- **File:** `handlers/FileHandler.java` (phần DOWNLOAD), nút Download.
- **Khái niệm:** client chủ động "kéo" từng mảnh (pull), server không cần nhớ trạng thái tải; kiểm tra SHA-256 ở phía client.

#### STEP 16 — UC-17 Chat trong dự án · Hương
- **File:** `handlers/ChatHandler.java`, tab Chat trong `ui/ProjectView.java`.
- **Khái niệm:** tin nhắn đi qua server rồi server phát lại cho thành viên online; thời gian do server đặt; tải lịch sử theo trang (`beforeMessageId`, `limit`).

#### STEP 17 — UC-18 phần 1: báo hiệu cuộc gọi qua TCP · Hương
- **File:** `CallManager.java`, `handlers/CallHandler.java`, `ui/CallWindow.java` (hộp thoại đổ chuông).
- **Khái niệm:** máy trạng thái RINGING → ACTIVE → kết thúc; hẹn giờ 30 s; mediaToken cấp riêng cho từng người.

#### STEP 18 — UC-18 phần 2: relay UDP ★ socket · Hương
- **File:** `udp/UdpRelay.java`, `client/…/media/MediaClient.java`.
- **Khái niệm:** `DatagramSocket`, `send`/`receive`; UDP không có kết nối nên server phải biết địa chỉ của client → `REGISTER`; gửi lại REGISTER mỗi 1 s; datagram ≤ 1200 byte để không bị phân mảnh IP; gói sai thì bỏ, không trả lời.
- **Chạy thử:** gửi gói MEDIA giả (chuỗi chữ) giữa 2 client, xem log `[UDP]` ở cả 3 terminal.

#### STEP 19 — UC-18 phần 3: âm thanh và hình ảnh · Hương
- **File:** `media/*` (AudioCapture/AudioPlayer bằng `javax.sound.sampled`, webcam bằng thư viện ghi trong `client/pom.xml`).
- **Khái niệm:** nén JPEG từng khung hình, chia thành nhiều phần; bộ đệm âm thanh khoảng 100 ms; mất gói thì bỏ qua.
- **Ghi chú:** làm âm thanh trước, hình ảnh sau. Được dùng thư viện media (giảng viên đã đồng ý), nhưng phần socket phải tự viết.

#### STEP 20 — UC-19 Đăng xuất · Hương
- **File:** LOGOUT trong `AuthHandler`; nối vào hàm dọn dẹp chung đã có ở base (`ClientHandler`), thêm phần kết thúc cuộc gọi và huỷ upload đang dở.
- **Khái niệm:** một hàm dọn dẹp dùng chung cho 3 trường hợp: LOGOUT, đóng app và mất kết nối 45 s.

### Giai đoạn 3 — Hoàn thiện

#### STEP 21 — Demo trên 2 máy LAN và tập review · Chung
- **Việc làm:** chạy server trên máy A (`ipconfig`/`ip a` để lấy IP); mở cổng TCP 5000 và UDP 5001 trên firewall; client trên máy B nhập `IP:5000`; chạy toàn bộ kịch bản ở Phần C; mỗi người chạy `/quiz` ít nhất 2 lần.

---

## Phần C — Kịch bản review (3 terminal + 2 cửa sổ JavaFX)

Mỗi thao tác bên dưới đều có log ở **cả ba** terminal. Dòng 1–4 (base) do Hương giải thích, nhưng Ngọc cũng phải trả lời được; các dòng còn lại do người phụ trách use case đó giải thích.

| # | Thao tác trên giao diện | Dòng log chính (server) | Cần giải thích được |
|---|---|---|---|
| 1 | Mở server | `[SOCK] ServerSocket bound 0.0.0.0:5000`, `[SOCK] UDP relay bound 0.0.0.0:5001` | bind, vì sao 0.0.0.0 |
| 2 | Mở client A, B | `[SOCK] accept() -> …`, `thread client-1` | accept, thread cho mỗi client |
| 3 | alice đăng nhập | `<< REQ\|1\|LOGIN\|alice\|***` → `>> RES\|1\|OK\|1\|QWxpY2U` | phiên stateful, PBKDF2, che mật khẩu trong log |
| 4 | Ngồi im 15 s | `<< REQ\|n\|PING` → `>> RES\|n\|OK\|PONG` | heartbeat, 45 s |
| 5 | alice tạo dự án | `<< REQ\|…\|CREATE_PROJECT\|…` → `>> RES\|…\|OK\|3` | Base64URL, trường rỗng |
| 6 | alice mời bob | `>> RES\|…\|OK\|1` cho alice, `>> EVT\|INVITATION\|…` cho bob | server đẩy event |
| 7 | bob nhập sai (bỏ qua giao diện bằng console) | `>> RES\|…\|ERROR\|102\|…` | server kiểm tra lại, thứ tự 14.0 |
| 8 | tạo task, giao, đổi trạng thái | `EVT\|TASK_CREATED`, `TASK_ASSIGNED`, `TASK_STATUS_CHANGED` | quyền owner / người được giao |
| 9 | đính kèm file 3 MB | `UPLOAD_START` → 48 × `UPLOAD_CHUNK` → `UPLOAD_END` → `EVT\|FILE_ATTACHED` | chia mảnh, stop-and-wait, SHA-256 |
| 10 | chat | `<< SEND_CHAT` → `>> EVT\|CHAT_MESSAGE` cho người còn lại | relay tin nhắn qua server |
| 11 | gọi video | `CALL_INVITE` → `EVT\|CALL_INCOMING` → `CALL_RESPOND` → `[UDP] << REGISTER` → `[UDP] MEDIA …` | TCP cho báo hiệu, UDP cho media |
| 12 | rút mạng client B | sau 45 s: `[SOCK] idle 45 s -> close`, `EVT\|CALL_ENDED\|…\|PEER_DISCONNECTED` | phát hiện mất kết nối |

Gợi ý: trước buổi review, chạy `/demo` và `/quiz` cho từng dòng của bảng này.
