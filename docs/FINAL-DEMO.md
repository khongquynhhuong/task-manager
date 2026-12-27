# Kịch bản demo cuối kì: 2 máy, 25 phút, 10 tiêu chí (20 điểm)

| Máy | Người | Chạy gì | Tài khoản trong demo |
|---|---|---|---|
| **A** (Mac) | Hương | Server + client | `huong` (owner của dự án) |
| **B** (Windows) | Ngọc | Chỉ client | `ngoc` (member) |

Người thao tác thì nói phần của mình. Người còn lại chỉ vào dòng log tương ứng trên máy A.

## Bảng thời gian

| Phút | # | Tiêu chí | Điểm | Bằng chứng giảng viên nhìn thấy |
|---|---|---|---|---|
| 0:00–0:30 | – | Mở đầu | – | Hai máy, hai địa chỉ IP |
| 0:30–2:30 | 1 | Kết nối client-server bằng socket | 2 | `accept()` với IP của máy B, `lsof` hiện ESTABLISHED |
| 2:30–4:00 | 2 | Log mọi message nhận và gửi | 1 | Cặp `<<` / `>>` trên terminal và trong `logs/server.log` |
| 4:00–6:30 | 3 | Tạo tài khoản, xác thực | 2 | Đăng ký OK, trùng tên 201, sai mật khẩu 202, đăng nhập OK |
| 6:30–8:30 | 4 | Tạo dự án, mời thành viên | 2 | Lời mời tự hiện ở máy B, bấm Accept, có 2 thành viên |
| 8:30–11:00 | 5 | Tạo task, giao task | 2 | Task và `@ngoc` tự hiện ở máy B |
| 11:00–12:30 | 6 | Đổi trạng thái | 2 | Đủ Not started, In progress, Completed |
| 12:30–15:30 | 7 | Bình luận, đính kèm file | 2 | Bình luận tự hiện, file tải về mở được, SHA-256 trùng |
| 15:30–17:30 | 8 | Biểu đồ Gantt | 2 | Thanh theo trạng thái, % hoàn thành, thanh mới tự hiện |
| 17:30–19:00 | 9 | Chat | 2 | Tin nhắn hai chiều, badge `Chat (1)` |
| 19:00–22:30 | 10 | Gọi video | 3 | Hình và tiếng hai chiều, log UDP |
| 22:30–23:00 | – | Kết | – | Log out, đọc lại bảng này |
| 23:00–25:00 | – | Dự phòng | – | Xử lý sự cố hoặc trả lời câu hỏi |

**Nếu chậm hơn bảng quá 1 phút:** bỏ các dòng ghi *(bỏ được)*. Không bỏ bước nào khác.

---

## A. Chuẩn bị trước buổi thi

### Từ hôm trước

- [ ] Cả hai máy: `git pull` để cùng một phiên bản, rồi `mvn -q install -DskipTests`, rồi mở client một lần. Lần đầu Maven cần mạng để tải thư viện, và máy Windows phải tự tải bản JavaFX của Windows.
- [ ] Máy B (Windows): `java -version` và `mvn -v` đều phải báo Java 21. Dùng Windows 64-bit Intel/AMD, vì thư viện webcam không có bản cho Windows ARM.
- [ ] **Chạy thử trọn kịch bản trên 2 máy thật, có bấm giờ.**
- [ ] Có sẵn mạng dự phòng là hotspot điện thoại. Wi-Fi trường có thể chặn các máy nói chuyện với nhau.
- [ ] Máy B có sẵn một file PDF khoảng 2–3 MB, tên `baocao.pdf`, để ở Desktop.
- [ ] Máy A (Mac): System Settings → Privacy & Security → **Camera** và **Microphone** → bật cho ứng dụng terminal, rồi tắt hẳn và mở lại ứng dụng đó.
- [ ] Máy B (Windows): Settings → Privacy & security → **Camera** và **Microphone** → bật quyền truy cập, gồm cả mục cho phép **desktop apps**. Chọn đúng tai nghe và micro mặc định trong Settings → System → Sound.
- [ ] Có 2 tai nghe. Hai máy đặt cạnh nhau mà dùng loa ngoài sẽ bị hú.
- [ ] Máy A: tắt AirPlay Receiver (System Settings → General → AirDrop & Handoff), vì nó chiếm cổng 5000.
- [ ] Máy A: để bộ gõ tiếng Anh (ABC) khi bấm chuột. Bộ gõ tiếng Việt của macOS từng làm client không nhận click.

### 15 phút trước giờ thi

**1. Máy A: lấy IP.** Thay `<IP_A>` trong mọi lệnh bên dưới bằng kết quả này.

```bash
ipconfig getifaddr en0
```

**2. Máy A: cất dữ liệu cũ** để danh sách trống và id bắt đầu từ 1. Server phải đang tắt.

```bash
B=../task-manager-backup-$(date +%m%d-%H%M); mkdir "$B" && mv data logs "$B"/
```

**3. Máy A: thử server**

```bash
WIRELOG_PING=1 ./scripts/run-server.sh
```

`WIRELOG_PING=1` bắt buộc cho buổi này. Mặc định các dòng PING/PONG không được ghi log, nên thiếu nó thì câu "log **tất cả** message" không đúng.

**4. Máy B (PowerShell): thử cổng TCP 5000**

```powershell
Test-NetConnection <IP_A> -Port 5000
```

Cần thấy `TcpTestSucceeded : True`. Máy A sẽ log một dòng `accept()` rồi đóng, không sao. Nếu không được: kiểm tra hai máy cùng mạng, firewall máy A, rồi chuyển sang hotspot (IP sẽ đổi).

Lệnh này không thử được UDP. Muốn chắc UDP 5001 thông thì phải gọi video thử một cuộc.

**5. Máy A: tắt server bằng Ctrl+C.** Phần 1 của kịch bản sẽ chạy lại server trước mặt giảng viên. Nếu vừa đăng ký hoặc gọi thử thì làm lại bước 2.

**6. Máy A: mở sẵn 3 terminal, chưa chạy lệnh**

| Terminal | Lệnh | Để làm gì |
|---|---|---|
| **T1** Server | `WIRELOG_PING=1 ./scripts/run-server.sh` | Log đầy đủ |
| **T2** Log gọn | Khối lệnh ngay dưới bảng | Màn hình chính để giảng viên xem |
| **T3** Client A | `./scripts/run-client.sh --no-build --server <IP_A>:5000` | Cửa sổ của `huong` |

Lệnh T2:

```bash
tail -n 0 -F logs/server.log | grep --line-buffered -vE '\|PING$|\|PONG$|MEDIA\|'
```

T2 đọc cùng file log với T1, chỉ ẩn PING/PONG và gói media để dễ nhìn. T1 vẫn hiện đủ.

**7. Máy B: mở sẵn PowerShell ở thư mục dự án**

```powershell
.\scripts\run-client.bat --no-build --server <IP_A>:5000
```

Máy B không chạy server và không cần mở cổng nào, vì client luôn là bên gửi đi trước. Nếu Windows hỏi quyền mạng cho Java thì bấm **Allow**.

---

## B. Kịch bản

Trong log, `<<` là server **nhận**, `>>` là server **gửi**. `REQ` là yêu cầu, `RES` là trả lời, `EVT` là tin server tự đẩy xuống.
Số thứ tự request, cổng và thời gian thực tế sẽ khác mẫu. Dòng `EVT` có thể in trước dòng `RES`.

### Mở đầu (0:00–0:30)

> Hương: "Nhóm em làm ứng dụng quản lý công việc. Máy này chạy server và một client, máy của Ngọc chạy client thứ hai. Hai máy nối qua LAN bằng socket Java và giao thức tự thiết kế. Chúng em demo lần lượt 10 tiêu chí."

### 1. Kết nối client-server bằng socket: 2 điểm (0:30–2:30)

1. **A:** chạy T1, chỉ hai dòng bind:

   ```
   [SOCK] UDP relay bound 0.0.0.0:5001, waiting in receive()
   [SOCK] ServerSocket bound to 0.0.0.0:5000, waiting in accept()
   ```

2. **A:** chạy T2 và T3. **B:** chạy `run-client.bat`. Mở client **chưa** tạo kết nối, client chỉ nối khi bấm nút.
3. **B:** nhập `ngoc` / `saimatkhau`, bấm **Log in**. **A:** làm tương tự với `huong` / `saimatkhau`. Cả hai thấy "Wrong username or password".

   ```
   [SOCK] accept() -> new connection <IP_B>:51234, thread client-1
   [TCP] <IP_B>:51234 -  << REQ|1|LOGIN|ngoc|***   {password=***}
   [TCP] <IP_B>:51234 -  >> RES|1|ERROR|202|...
   [SOCK] accept() -> new connection <IP_A>:51240, thread client-2
   ```

4. **A:** mở một tab terminal mới, chạy ngay:

   ```bash
   lsof -nP -iTCP:5000
   ```

   Chỉ dòng `LISTEN` và các dòng `ESTABLISHED`, trong đó có IP máy B.

> Nói: "`accept()` chờ client kết nối và trả về một socket riêng. Mỗi client chạy trên một thread, nên server phục vụ hai máy cùng lúc. Server bind `0.0.0.0` để máy khác trong LAN vào được. IP này là của máy Ngọc."

*Chưa đăng nhập mà im lặng 45 giây thì server đóng kết nối. Lần bấm sau client tự nối lại và log có thêm một dòng `accept()`. Đây là hành vi đúng thiết kế.*

### 2. Log mọi message nhận và gửi: 1 điểm (2:30–4:00)

1. **A:** chỉ lại cặp `<<` / `>>` vừa có ở T2. Đọc từng phần: giờ, giao thức, IP:cổng, user, chiều, nội dung.
2. **A:** cho thấy log còn được lưu ra file:

   ```bash
   tail -n 6 logs/server.log
   ```

3. **A:** chỉ `***` ở chỗ mật khẩu.

> Nói: "Mọi dòng đi qua socket đều được in ra terminal và ghi vào `logs/server.log`, cả TCP lẫn UDP. T1 là log đầy đủ. T2 đọc cùng file đó nhưng ẩn PING và media cho dễ nhìn. Từ giờ mỗi thao tác chúng em đều chỉ log tương ứng."

### 3. Tạo tài khoản và xác thực: 2 điểm (4:00–6:30)

Mật khẩu chung: `Network@2026`

1. **A:** bấm **No account yet? Register**, nhập `huong` / `Network@2026` / nhập lại / `Hương`, bấm **Register**. Thấy "Registration successful, please log in".

   ```
   << REQ|2|REGISTER|huong|***|...   {password=***, displayName="Hương"}
   >> RES|2|OK|1
   ```

2. **B:** đăng ký với username **`huong`** → "Username already taken" (`ERROR|201`).
3. **B:** đổi username thành `ngoc`, tên hiển thị `Ngọc`, bấm **Register** → OK, userId = 2.
4. **A** và **B:** nhập mật khẩu đúng, bấm **Log in**. Cả hai vào màn hình **My projects**.

   ```
   << REQ|3|LOGIN|huong|***   {password=***}
   >> RES|3|OK|1|...
   ```

> Nói: "Ở phần 1, tài khoản chưa có nên server trả 202. Bây giờ đăng nhập được. Server chỉ lưu hash PBKDF2 kèm salt, không lưu mật khẩu. Base64URL trên đường truyền chỉ là mã hoá ký tự, không phải bảo mật."

Sau đăng nhập, cột user trong log đổi từ `-` thành `huong` hoặc `ngoc`.

### 4. Tạo dự án và mời thành viên: 2 điểm (6:30–8:30)

1. **A:** ở khung **New project** nhập `Đồ án Lập trình mạng`, bấm **Create project**. Dự án tự mở với nhãn **Owner**.
2. **A:** tab **Members**, nhập `khongco`, bấm **Invite** → "No user with that username" *(bỏ được)*.
3. **A:** nhập `ngoc`, bấm **Invite** → "Invitation sent to ngoc".
4. **B:** không bấm gì, thẻ lời mời tự hiện ở **Invitations**. Bấm **Accept**, dự án mở với nhãn **Member**.
5. **A:** danh sách Members tự thêm Ngọc với chấm online.

   ```
   huong  << REQ|..|CREATE_PROJECT|...   {name="Đồ án Lập trình mạng", description=""}
   huong  << REQ|..|INVITE_MEMBER|1|ngoc
   ngoc   >> EVT|INVITATION|1|1|...|huong
   ngoc   << REQ|..|RESPOND_INVITE|1|ACCEPT
   huong  >> EVT|MEMBER_JOINED|1|ngoc|...
   ```

> Nói: "Máy B không hỏi server. Server chủ động đẩy `EVT` xuống kết nối TCP đang mở. Ngọc chỉ vào dự án sau khi đồng ý."

### 5. Tạo task và giao task: 2 điểm (8:30–11:00)

**B** mở sẵn tab **Tasks**. **A** ở tab **Tasks**, tạo 3 task ở khung **New task**, mỗi task tạo xong thì giao ngay ở khung **Assign task**.

| Task | Start | Due | Giao cho |
|---|---|---|---|
| `Thiết kế giao thức` | 7 ngày trước | hôm qua | Hương |
| `Lập trình socket` | hôm qua | 3 ngày sau | Ngọc |
| `Viết báo cáo` | 2 ngày sau | 6 ngày sau | Ngọc |

Task `Lập trình socket` nhập thêm mô tả `Server đa luồng, TCP và UDP`. Task vừa tạo được chọn sẵn, chỉ cần chọn người rồi bấm **Assign**.

1. **B:** chỉ vào màn hình, từng task và tên người được giao tự hiện.
2. **B:** cho thấy không có khung New task và Assign task, chỉ có dòng "Only the project owner can create and assign tasks."

   ```
   huong  << REQ|..|CREATE_TASK|1|...|<start>|<due>   {title="Lập trình socket", description="..."}
   ngoc   >> EVT|TASK_CREATED|1|2|...|NOT_STARTED|-
   huong  << REQ|..|ASSIGN_TASK|2|ngoc
   ngoc   >> EVT|TASK_ASSIGNED|1|2|ngoc
   ```

> Nói: "Server lưu database trước rồi mới gửi event. Người gửi nhận `RES`, các thành viên khác nhận `EVT`. Quyền owner được kiểm tra lại ở server."

### 6. Cập nhật trạng thái: 2 điểm (11:00–12:30)

1. **B:** nháy đúp `Lập trình socket`. Ô **Status** đang là **Not started**: trạng thái thứ nhất.
2. **B:** đổi sang **In progress**, rồi **Completed**, rồi trở lại **In progress**. Mỗi lần thấy "Saved". Máy A thấy nhãn đổi theo.
3. **A:** nháy đúp `Thiết kế giao thức`, đổi thẳng sang **Completed**, bấm **< All tasks**.
4. **B:** bấm **< All tasks**, mở `Thiết kế giao thức`: ô Status bị khoá, "Only @huong or the owner can change the status" *(bỏ được)*.

   ```
   ngoc   << REQ|..|UPDATE_TASK_STATUS|2|IN_PROGRESS
   huong  >> EVT|TASK_STATUS_CHANGED|1|2|IN_PROGRESS|ngoc
   ```

> Nói: "Có đủ ba trạng thái. Chỉ người được giao hoặc owner đổi được."

Kết thúc phần này phải là: task 1 Completed, task 2 In progress, task 3 Not started. Phần Gantt cần đúng như vậy.

### 7. Bình luận và đính kèm file: 2 điểm (12:30–15:30)

**Cả hai** mở task `Lập trình socket`.

1. **B:** nhập bình luận `Đã xong phần TCP, còn UDP`, bấm **Send**. Máy A tự hiện bình luận.
2. **A:** trả lời `Tốt, gửi báo cáo lên nhé`. Máy B tự hiện.
3. **B:** ở khung **Files**, bấm **Select file...**, chọn `baocao.pdf`, bấm **Attach**. Thanh tiến trình chạy, xong thấy "Uploaded baocao.pdf". Máy A tự hiện file.
4. **A:** bấm **Download**, lưu ra Desktop, mở file cho giảng viên xem.
5. **A:** so sánh mã SHA-256 của file vừa tải với mã trong dòng `UPLOAD_END` *(bỏ được)*:

   ```bash
   grep UPLOAD_END logs/server.log | tail -1; shasum -a 256 ~/Desktop/baocao.pdf
   ```

   ```
   ngoc   << REQ|..|ADD_COMMENT|2|...   {content="Đã xong phần TCP, còn UDP"}
   huong  >> EVT|COMMENT_ADDED|1|2|1|ngoc|...
   ngoc   << REQ|..|UPLOAD_START|2|...|<size>|<chunks>   {fileName="baocao.pdf"}
   ngoc   << REQ|..|UPLOAD_CHUNK|1|0|...
   ngoc   >> RES|..|OK|0
   ngoc   << REQ|..|UPLOAD_END|1|<sha256>
   huong  >> EVT|FILE_ATTACHED|1|2|1|...|ngoc
   ```

> Nói: "File được chia thành mảnh 64 KB, mã hoá Base64URL và gửi qua chính kết nối TCP. Client chờ server xác nhận một mảnh rồi mới gửi mảnh tiếp, gọi là stop-and-wait. Cuối cùng server so SHA-256 để chắc file không hỏng."

### 8. Biểu đồ Gantt: 2 điểm (15:30–17:30)

1. **B:** mở tab **Gantt** và ở yên đó. Chỉ lần lượt:
   - 3 thanh dài theo ngày bắt đầu và hạn, có tên người được giao;
   - màu xanh lá Completed, xanh dương In progress, xám Not started;
   - vạch **Today** và **Progress** `1/3 completed (33%)`;
   - đưa chuột lên một thanh để xem chi tiết.
2. **A:** tab **Tasks**, tạo task `Vẽ sơ đồ use case`, start 5 ngày trước, due 2 ngày trước, không giao ai.
3. **B:** không bấm gì, thanh **đỏ (Overdue)** tự hiện, tiến độ thành `1/4 completed (25%)`.
4. **A:** mở task đó, đổi sang **Completed**. Máy B: thanh chuyển xanh lá, tiến độ thành `2/4 completed (50%)`.

   ```
   ngoc   << REQ|..|GET_TASKS|1
   ngoc   >> RES|..|OK|3|...
   ngoc   >> EVT|TASK_CREATED|1|4|...
   ngoc   >> EVT|TASK_STATUS_CHANGED|1|4|COMPLETED|huong
   ```

> Nói: "Server chỉ gửi dữ liệu, client tự vẽ biểu đồ. Khi có event, biểu đồ vẽ lại mà không cần gửi thêm `GET_TASKS`."

### 9. Chat: 2 điểm (17:30–19:00)

1. **B:** vẫn ở tab **Gantt**. **A:** tab **Chat**, gõ `Chào Ngọc, chuẩn bị gọi video nhé`, nhấn **Enter**.
2. **B:** tab đổi thành **Chat (1)**. Mở ra, badge mất, trả lời `Ok, mình sẵn sàng` và nhấn **Enter**.
3. **A:** thấy tin trả lời ngay.
4. **B:** bấm **< My projects**, mở lại dự án, tab **Chat**: tin cũ vẫn còn *(bỏ được)*.

   ```
   huong  << REQ|..|SEND_CHAT|1|...   {content="Chào Ngọc, chuẩn bị gọi video nhé"}
   ngoc   >> EVT|CHAT_MESSAGE|1|1|huong|...
   ngoc   << REQ|..|SEND_CHAT|1|...   {content="Ok, mình sẵn sàng"}
   huong  >> EVT|CHAT_MESSAGE|1|2|ngoc|...
   ```

> Nói: "Tin nhắn đi qua server: server lưu rồi mới chuyển cho người kia, nên ai offline vẫn đọc lại được."

### 10. Gọi video: 3 điểm (19:00–22:30)

Hai người đeo tai nghe.

1. **A:** tab **Call**, bấm **Call** ở dòng Ngọc. **B:** cửa sổ "huong is calling you" tự hiện. Bấm **Accept** (trong 30 giây).
2. Cả hai: hình lớn là người kia, hình nhỏ là mình. Vẫy tay và nói chuyện vài câu để chứng minh hình và tiếng đi hai chiều. Mời giảng viên nghe thử một tai nghe.
3. **A:** chỉ T2, phần báo hiệu qua TCP và đăng ký UDP:

   ```
   [CALL] call 1 RINGING huong -> ngoc
   [TCP] ... ngoc   >> EVT|CALL_INCOMING|1|1|huong
   [TCP] ... ngoc   << REQ|..|CALL_RESPOND|1|ACCEPT
   [CALL] call 1 ACTIVE (media tokens issued)
   [UDP] <IP_B>:... ngoc   << REGISTER|1|<token>
   [UDP] <IP_B>:... ngoc   >> REGISTER_OK|1
   ```

4. **A:** chỉ T1, dòng `MEDIA|...|AUDIO|` và `MEDIA|...|VIDEO|` chạy liên tục, có `relay` ở chiều gửi.
5. **B:** bấm **Camera off** → máy A thấy "ngoc turned the camera off". Bấm lại để bật. Làm tương tự với **Mute** *(phần Mute bỏ được)*.
6. **B:** bấm **Hang up**. Máy A thấy "ngoc hung up".

   ```
   [CALL] call 1 removed (hang up), media tokens no longer valid
   ```

7. **A:** T1 trôi nhanh, nên sau khi cúp máy cho xem lại vài gói:

   ```bash
   grep 'MEDIA|' logs/server.log | tail -4 | cut -c1-130
   ```

> Nói: "Mời, nhận và kết thúc cuộc gọi đi qua TCP vì không được mất. Hình và tiếng đi qua UDP cổng 5001 vì cần nhanh, mất một gói thì bỏ qua. Mỗi gói tối đa 1200 byte. Server chỉ chuyển tiếp gói có đúng token và đúng địa chỉ đã đăng ký."

### Kết (22:30–23:00)

1. **Cả hai:** bấm **Log out**. T2 có `REQ|..|LOGOUT` và `RES|..|OK`.
2. **A:** mở bảng thời gian ở đầu file.

> Nói: "Chúng em đã demo đủ 10 tiêu chí trên hai máy, và toàn bộ message nằm trong `logs/server.log`."

---

## C. Phiếu tick trong lúc demo

- [ ] 1. Socket: `accept()` với IP máy B (2)
- [ ] 2. Log `<<`, `>>`, file `server.log` (1)
- [ ] 3. Đăng ký, 201, 202, đăng nhập đúng (2)
- [ ] 4. Tạo dự án, mời, Accept (2)
- [ ] 5. Tạo 3 task, giao cho Hương và Ngọc (2)
- [ ] 6. Đủ Not started, In progress, Completed (2)
- [ ] 7. Bình luận **và** file: upload, download, mở (2)
- [ ] 8. Gantt: thanh, màu, tiến độ, tự cập nhật (2)
- [ ] 9. Chat hai chiều (2)
- [ ] 10. Video: hình **và** tiếng hai chiều (3)

## D. Khi có sự cố

| Hiện tượng | Làm ngay |
|---|---|
| Máy B "Cannot connect to ..." | Chạy lại `ipconfig getifaddr en0`, so IP. Vẫn lỗi thì cả hai vào hotspot, chạy lại **client** với IP mới. Server không cần chạy lại |
| Server báo `Address already in use` | `lsof -nP -iTCP:5000 -sTCP:LISTEN` để xem chương trình nào giữ cổng. Thường là AirPlay Receiver hoặc server cũ |
| "Call failed (no answer from the UDP relay)" | UDP 5001 bị chặn. Cho phép Java trong firewall máy A, kiểm tra phần mềm diệt virus ở máy B, hoặc chuyển sang hotspot |
| Trạng thái cuộc gọi ghi `test pattern (...)` | Camera bận hoặc thiếu quyền. Đóng Zoom, Meet, trình duyệt rồi gọi lại. Nếu vẫn lỗi, hình mẫu vẫn đi thật qua UDP: nói rõ điều này với giảng viên |
| Trạng thái ghi `no microphone` | Kiểm tra quyền Microphone (Mac: cho terminal, Windows: cho desktop apps), mở lại terminal và client. Máy Windows: xem đã chọn micro mặc định chưa |
| Máy B: `mvn` hoặc `java` "is not recognized" | Mở lại PowerShell. Vẫn lỗi thì thêm Maven và Java 21 vào `PATH`, đặt `JAVA_HOME` |
| Máy B: terminal hiện tiếng Việt thành ký tự lạ | Không ảnh hưởng ứng dụng. Giảng viên xem log ở máy A. Muốn sửa thì chạy `chcp 65001` trước khi mở client |
| Cuộc gọi bị hú | Đeo tai nghe, hoặc một bên bấm **Mute** |
| Client không nhận click nhưng vẫn cuộn được (Mac) | Chuyển bộ gõ sang ABC |
| Mất mạng giữa chừng | Client tự nối lại mỗi 3 giây, tối đa 10 lần. Hết lượt thì bấm **Retry** |
| Máy B hỏng hẳn | Chạy client thứ hai trên máy A: `./scripts/run-client.sh --no-build --server <IP_A>:5000`, đăng nhập `ngoc` |

## E. Câu hỏi hay gặp

| Hỏi | Trả lời |
|---|---|
| Vì sao cần requestId? | Để client ghép `RES` với đúng `REQ`, vì `EVT` có thể đến xen giữa. |
| TCP là dòng byte, làm sao biết hết một message? | Mỗi message kết thúc bằng ký tự xuống dòng (LF), tối đa 128 KB. |
| Làm sao biết client mất kết nối? | Client gửi PING mỗi 15 giây. Server không nhận được gì trong 45 giây thì đóng socket. |
| Bỏ qua giao diện, gửi lệnh trái phép thì sao? | Server kiểm tra lại dữ liệu và quyền, rồi trả mã lỗi như 302 hoặc 303. |
| Vì sao video không gửi thẳng giữa hai máy? | Thiết kế dùng server làm relay, nên client chỉ cần biết địa chỉ server và server kiểm tra được token. |
