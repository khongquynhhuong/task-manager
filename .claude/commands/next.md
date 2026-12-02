Làm bước tiếp theo của tôi trong PROGRESS.md, giải thích ngắn gọn

Làm bước tiếp theo theo đúng nhịp ghi trong CLAUDE.md, mục 3.

Đọc .claude/me.txt để biết người đang gõ là ai. Nếu file chưa có, hỏi "Bạn là Hương hay Ngọc?", ghi câu trả lời vào file đó rồi làm tiếp.
Đọc PROGRESS.md. Chọn bước chưa xong đầu tiên mà cột Phụ trách có tên người này hoặc ghi "Chung". Nếu cột "Cần xong trước" còn bước chưa xong, nói rõ bước nào đang chặn, đề xuất bước khác của người này làm được ngay, rồi chờ họ chọn. Nếu người này chưa có bước nào làm được (ví dụ Ngọc trong lúc Hương làm base), đề nghị ôn bước base mới xong gần nhất: tóm tắt nó, rồi gợi ý /explain cho các đoạn socket và /quiz về bước đó.
Đọc phần của bước đó trong PLAYBOOK.md, các mục DESIGN.md được nhắc tới, và các file stub có ghi TODO STEP <số bước>.
Làm bước đó theo nhịp ở CLAUDE.md mục 3: viết code cho cả bước, giải thích ngắn (mỗi lệnh socket 1 câu "vì sao"), đưa lệnh chạy thử + log mong đợi, rồi dừng.

Thông tin thêm từ người dùng (có thể trống): $ARGUMENTS