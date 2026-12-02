# Topic 8 — Online Task Management Application

Network Programming, HUST. Khong Quynh Huong (20235944) · Ngo Minh Ngoc (20235984).

- Design (source of truth): [`docs/DESIGN.md`](docs/DESIGN.md)

```bash
./scripts/run-server.sh     # terminal 1
./scripts/run-client.sh     # terminal 2 (user A)
./scripts/run-client.sh --no-build   # terminal 3 (user B)
```

Modules: `common` (protocol shared by both sides) · `server` (TCP server, UDP relay, SQLite) · `client` (JavaFX).
