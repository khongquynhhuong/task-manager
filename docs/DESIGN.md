# Topic 8 — Online Task Management Application: Design Document

> Source of truth for the protocol. Code must follow this file exactly. If code and this file disagree, stop and ask.

Team: Khong Quynh Huong (20235944) · Ngo Minh Ngoc (20235984) · Network Programming, HUST · Topic 8

# Week 1 — Report

## 1. Introduction

**Problem statement.** Teams often rely on separate tools for tasks, schedules, file sharing and communication, causing fragmented information and inefficient coordination.

**Proposed solution.** A collaborative desktop application that combines project/task management, progress tracking, chat and video calling in one networked system.

**Target users.** Student project teams, small software teams and working groups.

**Objectives.**

- Organize work.
- Track schedules with Gantt charts.
- Collaborate in real time.
- Apply socket programming and a custom application protocol.

## 2. Requirements Analysis

**Mandatory design:** self-managed sockets · custom application protocol · separate client/server PCs.

| Requirement | Description |
| --- | --- |
| Client–Server Connection | Establish a client–server connection using sockets to enable communication between clients and the server. |
| Message Logging | Log all messages received from clients and messages sent by the server for monitoring and debugging purposes. PING/PONG lines are hidden by default because they repeat every 15 s per client; starting the server with `WIRELOG_PING=1` logs every message. |
| User Account Management and Authentication | Allow users to create accounts and authenticate themselves before accessing the application. |
| Project Management | Allow users to create new projects and invite other members to join their projects. |
| Task Creation and Assignment | Allow users to create tasks within a project and assign them to project members. |
| Task Status Management | Allow users to update task statuses to Not Started, In Progress, or Completed. |
| Task Comments and File Attachments | Allow users to add comments and attach files to tasks to facilitate collaboration and information sharing. |
| Gantt Chart Visualization | Allow users to view a project's Gantt chart to visualize task schedules and track project progress. |
| Real-Time Chat | Allow project members to communicate with each other through chat. |
| Video Calling | Allow project members to conduct video calls for real-time communication and collaboration. |

## 3. Proposed Technical Approach

**Technology stack**

- Client: Java + JavaFX (desktop GUI)
- Server: Java + Socket API (multi-client)
- Storage: SQLite/JDBC + server files
- Media: webcam-capture library (camera), `javax.sound.sampled` from the JDK (microphone and speaker); video frames as JPEG 320×240, audio as PCM 16 kHz, 16-bit, mono

**Transport & architecture**

- TCP: accounts, projects, tasks, files, chat, call signaling
- UDP: real-time audio/video via server relay
- Central server: concurrent clients, request handling & message logging

**Communication & protocol plan:** Client A (JavaFX) ⇄ Central Server (Java) ⇄ Client B (JavaFX). Clients never connect to each other directly.

## 4. Challenges

| Challenge | Proposed Solution |
| --- | --- |
| 1. Concurrent Client Handling | Use a multithreaded server to handle multiple simultaneous client connections and synchronize shared data. |
| 2. Custom Protocol Design | Define clear message formats, request/response sequences, state transitions, and error-handling rules. |
| 3. Real-Time Video Calling | Explore UDP-based media transmission with server relay, initially focusing on one-to-one calls and low latency. |
| 4. Data Consistency & Synchronization | Maintain task data on the central server and broadcast updates to relevant online project members. |
| 5. Network Reliability & File Transfer | Detect disconnections with PING/PONG, frame messages by LF, transfer files in acknowledged chunks with SHA-256 verification. |

## 5. Questions for the Lecturer — Answered

The lecturer confirmed all four points.

| Question | Answer |
| --- | --- |
| Are media-processing libraries permitted when socket communication is implemented by us? | Yes — media libraries may be used |
| Is 1-to-1 video calling sufficient? Is server-relayed UDP acceptable? | Yes — 1-to-1 calls via server-relayed UDP |
| Can the final demonstration use 2 separate PCs on the same LAN? | Yes — demo on 2 PCs, same LAN |
| Is Base64URL-encoded file transfer over our text protocol acceptable, or is raw binary transfer required? | Yes — Base64URL chunked transfer is acceptable |

# Week 2 — Design Review

## 6. Functionality & Use Cases

Three actors: **User** (any registered person), **Project Owner** and **Project Member**; Owner and Member both inherit from User.

| Actor | Use cases |
| --- | --- |
| User | Register Account, Log in, Keep Connection Alive, View My Projects, Create Project, Respond to Invitation, Log out |
| Project Owner only | Invite Members, Create Task, Assign Task |
| Project Owner and Project Member | View Project Members, View Gantt Chart, View Task Details, Update Task Status, Add Comment, Attach File (task assignee or owner), Download File, Delete File (uploader or owner), Chat with Project Members, Conduct Video Calls |

Roles are per project: the user who creates a project becomes its owner; invited users become members after accepting.

![Use case diagram](figures/use_case_diagram.png)

## 7. Business Rules

1. Users must log in before accessing the system, and can only access projects they belong to.
2. Any logged-in user can create a project and becomes its owner. Only the project owner can invite members, create tasks and assign tasks. The owner is also a member of the project.
3. Tasks can only be assigned to members of the same project. Each task must have a start date and a due date, and the start date cannot be after the due date.
4. A task's status (Not Started, In Progress, Completed) can only be updated by its assignee or the project owner.
5. All project members can comment on tasks, download files and view the project's Gantt chart. Files (max 10 MB each) can be attached to a task only by its assignee or by the project owner, who creates the tasks. An attached file can be deleted only by the member who uploaded it or by the project owner.
6. Chat and video calls are limited to members of the same project. Video calls are one-to-one.
7. Invited users join a project only after accepting the invitation.

## 8. Application Architecture

All clients talk only to the central Java server: UDP media goes through the UDP Media Relay, everything else through the TCP Socket Server, which alone reads and writes the SQLite DB and file storage.

| Part | Components |
| --- | --- |
| Client A / Client B (JavaFX) | UI · TCP Socket Client · UDP Media Client |
| Central Java Server — UDP Media Relay | Audio Relay · Video Relay |
| Central Java Server — TCP Socket Server | Client Handlers · Message Logging · Protocol Dispatcher (Auth, Project, Task, Chat, File, Call Signaling) |
| Storage | SQLite DB · File Storage |

All client–server links are two-way: the server pushes events (TCP) and relays media to the other client (UDP).

![Application architecture](figures/architecture.png)

## 9. Custom Protocol — Communication Model

**Protocol: Task Management Protocol**

| Property | Design |
| --- | --- |
| Protocol Type | Custom text-based protocol; binary data encoded as Base64URL |
| Encoding | UTF-8 |
| Transport | TCP for commands, chat & file transfer; UDP for call media |
| Session | Stateful (login once per TCP connection) |
| TCP Message Boundary | One message per line, terminated by LF (`\n`) |
| Field Separator | Vertical bar between fields; free-text and binary fields are Base64URL-encoded |
| File Transfer | Base64URL chunks (≤ 64 KB raw each), max 10 MB per file |
| Communication | Request / Response / Event |
| Keep-alive | PING every 15 s; session closed after 45 s of silence |

## 10. Custom Protocol — Message Format

Tags: **UTF-8 TEXT** · **BASE64URL (no padding)** — general formats only; concrete commands are specified per use case in section 14.

**TCP**

```
REQ|<requestId>|<COMMAND>|<params...>
RES|<requestId>|OK|<data...>
RES|<requestId>|ERROR|<errorCode>|<b64 message>
EVT|<EVENT_NAME>|<data...>
```

- Files are sent as Base64URL chunks using normal REQ/RES messages (detailed in Attach File).
- Base64URL-encoded: free-text fields (names, descriptions, chat, comments, file names), passwords, file chunks. Plain text: commands, IDs, usernames (restricted to a–z 0–9 \_ . -), dates, status values.

**UDP · Video call media**

```
REGISTER|<callId>|<mediaToken>
REGISTER_OK|<callId>
MEDIA|<callId>|<mediaToken>|<kind>|<seq>|<timestamp>|<part>|<totalParts>|<b64 payload>
```

- callId and mediaToken are issued over TCP when a call is accepted.
- kind = AUDIO | VIDEO. Each datagram ≤ 1200 bytes; video frames are JPEG-compressed and split into parts.
- REGISTER is resent every 1 s (max 5 times) until REGISTER\_OK is received.

**Example · Login over TCP**

```
REQ|1|LOGIN|alice|<b64 password>   →   RES|1|OK|7|QWxpY2U
```

**Password note:** Passwords are Base64URL-encoded for transport only (not encryption). The server stores salted PBKDF2 hashes. Transport encryption (TLS) is future work.

# Detailed Design — Protocol Description by Use Case

## 11. Use Case Catalogue

Twenty use cases. UC-01 … UC-19 are numbered in the order a user meets them: account → session → project → members → tasks → collaboration → log out; UC-20 Delete File was added afterwards and keeps the next free number.

| ID | Use case | Actor | TCP commands | Events pushed by server |
| --- | --- | --- | --- | --- |
| UC-01 | Register Account | User (not logged in) | REGISTER | — |
| UC-02 | Log in | User (not logged in) | LOGIN | INVITATION (pending ones), SESSION\_REPLACED (to the old session) |
| UC-03 | Keep Connection Alive | User (client does it automatically) | PING | — |
| UC-04 | View My Projects | User | GET\_PROJECTS | — |
| UC-05 | Create Project | User | CREATE\_PROJECT | — |
| UC-06 | View Project Members | Project member | GET\_MEMBERS | (client refreshes on MEMBER\_JOINED) |
| UC-07 | Invite Members | Project Owner | INVITE\_MEMBER | INVITATION |
| UC-08 | Respond to Invitation | User (invitee) | RESPOND\_INVITE | MEMBER\_JOINED, INVITATION\_DECLINED |
| UC-09 | Create Task | Project Owner | CREATE\_TASK | TASK\_CREATED |
| UC-10 | Assign Task | Project Owner | ASSIGN\_TASK | TASK\_ASSIGNED |
| UC-11 | View Gantt Chart | Project member | GET\_TASKS | (client refreshes on TASK\_\* events) |
| UC-12 | View Task Details | Project member | GET\_TASK\_DESCRIPTION, GET\_COMMENTS, GET\_ATTACHMENTS | (client refreshes on COMMENT\_ADDED, FILE\_ATTACHED, FILE\_DELETED) |
| UC-13 | Update Task Status | Assignee or Project Owner | UPDATE\_TASK\_STATUS | TASK\_STATUS\_CHANGED |
| UC-14 | Add Comment | Project member | ADD\_COMMENT | COMMENT\_ADDED |
| UC-15 | Attach File | Task assignee or Project Owner | UPLOAD\_START, UPLOAD\_CHUNK, UPLOAD\_END, UPLOAD\_ABORT | FILE\_ATTACHED |
| UC-16 | Download File | Project member | DOWNLOAD\_START, DOWNLOAD\_CHUNK | — |
| UC-17 | Chat with Project Members | Project member | SEND\_CHAT, GET\_CHAT\_HISTORY | CHAT\_MESSAGE |
| UC-18 | Conduct Video Calls | Project member | CALL\_INVITE, CALL\_RESPOND, CALL\_END, CALL\_MEDIA\_STATE + UDP REGISTER, MEDIA | CALL\_INCOMING, CALL\_ACCEPTED, CALL\_REJECTED, CALL\_ENDED, CALL\_MEDIA\_STATE |
| UC-19 | Log out | User | LOGOUT | CALL\_ENDED to a call peer |
| UC-20 | Delete File | Uploader or Project Owner | DELETE\_ATTACHMENT | FILE\_DELETED |

## 12. Message Conventions

How every field of every message is written and what values it may take. How the client and server process messages is described in 14.0.

**Field formats**

| Field type | Format | Example |
| --- | --- | --- |
| requestId | Positive integer chosen by the client, increasing per connection; echoed by the server. `0` appears only in an ERROR response from the server, when the requestId of the line could not be read | `17` |
| IDs (userId, projectId, taskId, …) | Positive integer assigned by the server | `42` |
| username | Plain text, 3–32 chars, a–z 0–9 `_` `.` `-` | `alice` |
| Free text (names, descriptions, comments, chat, file names, passwords) | Base64URL of UTF-8, no padding | `SOG7jW5n` |
| Date | `yyyy-MM-dd` | `2026-12-15` |
| Timestamp | Unix epoch milliseconds, set by the server | `1764579600000` |
| Enum | Upper case | `IN_PROGRESS`, `ACCEPT` |
| Empty optional field | Nothing between the pipes | …\|abc\|\|2026-12-15 |
| No value (e.g. unassigned) | `-` | `-` |

**Lists.** `RES|<id>|OK|<count>|<item>|<item>|…` — one item per field, sub-fields of an item separated by `,` (safe: Base64URL never contains `,`). `count = 0` means an empty list.

**Field rules**

| Field | Rule |
| --- | --- |
| username | Regex `^[a-z0-9_.-]{3,32}$`: lower-case letters, digits, underscore, dot, hyphen |
| ID | Digits only, 1 … 9,223,372,036,854,775,807 (64-bit signed integer); no sign, no leading zero |
| Other integers (fileSize, chunkIndex, limit, beforeMessageId) | Digits only, inside the range given in the use case |
| Base64URL field | Only `A–Z a–z 0–9 - _`; length mod 4 ≠ 1; decodes to valid UTF-8 |
| Short text (display name, project name, task title, file name) | No control characters (U+0000–U+001F, U+007F) |
| Long text (descriptions, comments, chat) | No control characters except line break and tab |
| Date | Strict `yyyy-MM-dd`, a real calendar date (2026-02-30 is rejected); startDate ≤ dueDate when both appear |
| Enum | Exact upper-case value from the use case’s list |
| SHA-256 | Exactly 64 characters 0–9 a–f |
| Password | 8–64 characters |
| Display name | 1–50 characters after trimming |
| Project name / task title | 1–100 / 1–200 characters |
| Project / task description | 0–1000 / 0–2000 characters |
| Comment, chat message | 1–2000 characters after trimming |
| File name | 1–255 characters; no `/` or `\`; not `.` or `..` |
| File size | 1 byte – 10 MB (10,485,760 bytes) |
| Chunk | 65,536 raw bytes (last chunk may be smaller) |
| One TCP line | 128 KB for lines the server receives (a longer line → ERROR 100 and the connection is closed); responses and events from the server have no limit |

A field that breaks its rule is answered with `100` (not valid Base64URL or not parseable), `101` (required but empty) or `102` (wrong format or out of range).

## 13. Error Codes

Format: `RES|<requestId>|ERROR|<code>|<b64 message>` — the client shows its own text for each code; the message is for logs and unknown codes. Codes are grouped by the first digit and are **not** HTTP status codes.

| Code | Name | Meaning |
| --- | --- | --- |
| 100 | MALFORMED\_MESSAGE | Line cannot be parsed: wrong type, wrong field count, bad Base64URL, line too long |
| 101 | MISSING\_REQUIRED\_FIELD | A required field is empty |
| 102 | INVALID\_INPUT | A field breaks its format or limit (username rule, length, date, enum value) |
| 103 | UNKNOWN\_COMMAND | COMMAND is not in the protocol |
| 201 | USERNAME\_EXISTS | Username already registered |
| 202 | INVALID\_CREDENTIALS | Wrong username or password (never says which) |
| 203 | NOT\_AUTHENTICATED | Command needs login |
| 204 | ALREADY\_AUTHENTICATED | REGISTER or LOGIN sent on a connection that is already logged in |
| 301 | NOT\_PROJECT\_MEMBER | Sender is not a member of the project |
| 302 | NOT\_PROJECT\_OWNER | Action is owner-only |
| 303 | NOT\_ASSIGNEE\_OR\_OWNER | Only the task's assignee or the owner may do this |
| 304 | TARGET\_NOT\_PROJECT\_MEMBER | The other user named in the request is not a member |
| 305 | NOT\_UPLOADER\_OR\_OWNER | Only the member who uploaded the file or the owner may do this |
| 401 | USER\_NOT\_FOUND | No user with that username |
| 402 | PROJECT\_NOT\_FOUND | No project with that ID |
| 403 | TASK\_NOT\_FOUND | No task with that ID |
| 404 | INVITATION\_NOT\_FOUND | No pending invitation with that ID for this user |
| 405 | FILE\_NOT\_FOUND | No attachment with that ID |
| 406 | UPLOAD\_NOT\_FOUND | Upload ID unknown, expired, or owned by another session |
| 407 | CALL\_NOT\_FOUND | Call ID unknown or already ended |
| 501 | ALREADY\_MEMBER | Invitee is already in the project |
| 502 | INVITATION\_ALREADY\_PENDING | Invitee already has a pending invitation to this project |
| 503 | CANNOT\_TARGET\_SELF | Inviting or calling yourself |
| 504 | USER\_OFFLINE | Callee is not online |
| 505 | USER\_BUSY | Callee is already in or being invited to another call |
| 506 | INVALID\_CALL\_STATE | Command does not fit the call's current state (e.g. caller already in a call, accepting a call twice) |
| 601 | FILE\_TOO\_LARGE | File larger than 10 MB |
| 602 | INVALID\_CHUNK | Chunk index out of range or wrong chunk size |
| 603 | CHECKSUM\_MISMATCH | SHA-256 of received file differs from the client's |
| 604 | UPLOAD\_INCOMPLETE | UPLOAD\_END sent before all chunks arrived |
| 900 | INTERNAL\_ERROR | Unexpected server, database or disk failure |

## 14. Protocol Description by Use Case

### 14.0 · Common to all use cases

These rules apply to every use case below.

**Server** checks each request in this order and stops at the first failure:

1. The request is at most 128 KB and matches the format `REQ|<requestId>|<COMMAND>|<parameters>` → else `100` (unknown command: `103`; over 128 KB: the connection is also closed). If the requestId itself cannot be read, the answer is `RES|0|ERROR|100|<b64 message>`.
2. Session state allows the command → else `203` (log in first) or `204` (already logged in).
3. Every field follows its rule in section 12 → else `100`, `101` or `102`.
4. Business checks of the use case (existence, membership, role, state).

Each command runs in one database transaction; a database failure saves nothing and returns `900`.

**Client** checks fields with the same rules before sending, disables the button until the response arrives, and treats no response within 10 s as a failure. If the connection drops, it reconnects, logs in again and reloads the screen.

**Events:** after a change, the server sends an `EVT` to the other online members of the project (invitations and calls go only to the user concerned). The client handles events at any time, alongside responses.

**Order of EVT and RES:** the use cases list the RES first because it answers the request. On the wire the server saves the change, sends the EVT to the other clients, then sends the RES to the sender, so the EVT comes first in the server log. The two lines go to different connections, so the order changes nothing for the clients. One exception: the pending INVITATION events of UC-02 A1 go to the same connection as the RES and are sent after it.

### UC-01 · Register Account

**Actor:** User · **Precondition:** connected, not logged in · **Postcondition:** account exists; user still logged out

**Request** — 6 fields, session must be logged out

```
REQ|<requestId>|REGISTER|<username>|<b64 password>|<b64 displayName>
```

| Field | Rule | Client check | Server code |
| --- | --- | --- | --- |
| username | Required; username rule; lower-cased by the client | Inline error under the field, button disabled | 101 empty · 102 format |
| password | Required; b64; 8–64 characters; any character allowed | Strength hint; confirm-password field must match (client only) | 101 · 100 bad b64 · 102 length |
| displayName | Required; b64; short text 1–50 after trim | Inline error | 101 · 100 · 102 |

**Main flow**

1. *Client* validates the form, sends REGISTER.
2. *Server* checks the request (14.0), checks the username is free, salts and hashes the password (PBKDF2), inserts the user.
3. *Server* → `RES|<requestId>|OK|<userId>`
4. *Client* shows “Registration successful” and opens Log in with the username filled in.

**Alternative flows**

- A1 — User types upper-case letters: the client lower-cases them before checking and sending, so `Alice` registers as `alice`.

**Exception flows**

| # | Situation | Server | Client |
| --- | --- | --- | --- |
| E1 | Username already used | ERROR 201 | “Username already taken” on the field |
| E2 | Two people register the same username at the same moment | Unique index lets one insert win; the other gets ERROR 201 (not 900) | Same as E1 |
| E3 | A field empty or invalid (client was bypassed) | ERROR 101 / 102 / 100 | Highlight the field named in the message |
| E4 | Connection is already logged in | ERROR 204 | Log out first (cannot happen from the UI) |
| E5 | Database failure | Rollback, ERROR 900 | “Server error, please try again”, form kept |

**Protocol design note:** password and display name are Base64URL because users may type `|`, spaces or Vietnamese; the username is plain because its character set is already safe and it keeps logs readable. The password is masked in the server log, also when the line has the wrong number of fields.

### UC-02 · Log in

**Actor:** User · **Precondition:** connected, not logged in · **Postcondition:** session AUTHENTICATED, user online

**Request** — 5 fields, session must be logged out

```
REQ|<requestId>|LOGIN|<username>|<b64 password>
```

| Field | Rule | Client check | Server code |
| --- | --- | --- | --- |
| username | Required; username rule; lower-cased by the client | Inline error | 101 · 102 |
| password | Required; b64; 1–64 characters (the minimum of 8 is not re-checked, so an old account is never locked out) | Not empty | 101 · 100 · 102 |

**Main flow**

1. *Client* sends LOGIN.
2. *Server* checks the request, loads the user, compares PBKDF2(password, salt) with the stored hash.
3. *Server* marks the session AUTHENTICATED, adds `username → connection` to the online map.
4. *Server* → `RES|<requestId>|OK|<userId>|<b64 displayName>`
5. *Client* opens the project list (UC-04); PING continues every 15 s (UC-03).

**Alternative flows**

- A1 — User has pending invitations: right after the OK the server sends one `EVT|INVITATION|<invitationId>|<projectId>|<b64 projectName>|<ownerUsername>` per invitation; the client shows them in the Invitations panel of the project list and, inside a project, as a counter on the “My projects” button.
- A2 — Same user already online on another connection: the server sends `EVT|SESSION_REPLACED` to the old connection, ends its call and uploads, closes it, then continues the main flow (newest login wins). The old client shows “You signed in on another device”.

**Exception flows**

| # | Situation | Server | Client |
| --- | --- | --- | --- |
| E1 | Username does not exist, or password wrong | ERROR 202 (same code for both, so usernames cannot be probed) | “Wrong username or password”, password field cleared |
| E2 | Field empty or username format wrong | ERROR 101 / 102 | Highlight the field |
| E3 | Connection already logged in | ERROR 204 | Go straight to the project list |
| E4 | Database failure | ERROR 900 | “Server error, please try again” |

**Protocol design note:** login happens once per TCP connection (stateful session); later commands carry no credentials. One generic error for wrong user and wrong password is a standard security choice.

### UC-03 · Keep Connection Alive

**Actor:** User (the client does it automatically every 15 s) · **Precondition:** connected · **Postcondition:** both sides know the connection still works

**Request** — 3 fields, allowed in any session state

```
REQ|<requestId>|PING
```

**Main flow**

1. *Client* timer sends PING every 15 s from the moment it is connected, before login too.
2. *Server* → `RES|<requestId>|OK|PONG` and notes the time of the last message from this connection.

**Alternative flows**

- A1 — Any other message also counts as “alive” for the server; PING only matters when the user is idle.

**Exception flows**

| # | Situation | Server | Client |
| --- | --- | --- | --- |
| E1 | No PONG within 10 s | — | Connection treated as lost: “Reconnecting…”, reconnect every 3 s up to 10 times, log in again, reload data |
| E2 | Server hears nothing from a connection for 45 s (cable pulled, Wi-Fi off, client frozen) | Closes it and cleans up as in UC-19 step 2; call peer gets PEER\_DISCONNECTED | — |
| E3 | Reconnect fails 10 times | — | “Cannot reach the server” + Retry button |

**Protocol design note:** TCP may not report a dead peer for a long time; a small application-level heartbeat finds it within 45 s, which keeps the online list and call state correct.

### UC-04 · View My Projects

**Actor:** User · **Precondition:** logged in · **Postcondition:** list of the user’s projects with their role

**Request** — 3 fields, logged in

```
REQ|<requestId>|GET_PROJECTS
```

**Response**

```
RES|<requestId>|OK|<count>|<projectId>,<b64 name>,<role>,<memberCount>|...
```

role = OWNER or MEMBER. Client checks: number of items = count, 4 sub-fields each, role is one of the two values; otherwise “Unexpected server response”.

**Main flow**

1. *Client* sends GET\_PROJECTS right after login and whenever the project list is shown.
2. *Server* reads only the projects where the user has a `project_members` row → response above, ordered by name.
3. *Client* shows each project with an Owner / Member badge.

**Alternative flows**

- A1 — No projects: `RES|<requestId>|OK|0` → “No projects yet — create one or wait for an invitation”.
- A2 — User accepts an invitation or creates a project: the client adds it to the list from that RES, no reload needed.

**Exception flows**

| # | Situation | Server | Client |
| --- | --- | --- | --- |
| E1 | Not logged in | ERROR 203 | Login screen |
| E2 | Response malformed | — | “Unexpected server response” + Retry |
| E3 | Database failure | ERROR 900 | Retry button |

**Protocol design note:** the server filters by membership, so a client can never list projects it does not belong to (access is enforced on the server, not only hidden in the UI).

### UC-05 · Create Project

**Actor:** User · **Precondition:** logged in · **Postcondition:** project exists, creator is its OWNER

**Request** — 5 fields, logged in

```
REQ|<requestId>|CREATE_PROJECT|<b64 name>|<b64 description>
```

| Field | Rule | Client check | Server code |
| --- | --- | --- | --- |
| name | Required; b64; short text 1–100 after trim | Inline error, counter 0/100 | 101 · 100 · 102 |
| description | Optional (empty field allowed); b64; long text 0–1000 | Counter 0/1000 | 100 · 102 |

**Main flow**

1. *Client* validates and sends CREATE\_PROJECT; button disabled.
2. *Server* checks the request, then in one transaction inserts the project and a `project_members` row (sender, OWNER).
3. *Server* → `RES|<requestId>|OK|<projectId>`
4. *Client* adds the project to the list with role OWNER and opens it.

**Alternative flows**

- A1 — Description left empty: sent as an empty field (`…|<b64 name>|`), accepted.
- A2 — Name equal to another project’s name: allowed, projects are identified by ID.

**Exception flows**

| # | Situation | Server | Client |
| --- | --- | --- | --- |
| E1 | Name empty after trim | ERROR 101 | “Project name is required” |
| E2 | Name or description too long / bad characters | ERROR 102 (or 100 for bad b64) | Highlight the field |
| E3 | Not logged in | ERROR 203 | Back to login |
| E4 | Database failure | Rollback (never a project without an owner), ERROR 900 | “Could not create the project, please try again” |

**Protocol design note:** no event is sent because nobody else is a member yet; the creator learns the new projectId from the RES.

### UC-06 · View Project Members

**Actor:** Project member · **Precondition:** logged in, member of the project · **Postcondition:** member list with role and online status

**Request** — 4 fields, logged in

```
REQ|<requestId>|GET_MEMBERS|<projectId>
```

| Field | Rule | Client check | Server code |
| --- | --- | --- | --- |
| projectId | Required; ID | From the open project | 101 · 102 |

**Response**

```
RES|<requestId>|OK|<count>|<username>,<b64 displayName>,<role>,<online>|...
```

online = 1 or 0. Client checks count, 4 sub-fields, role and online values.

**Main flow**

1. *Client* sends GET\_MEMBERS when the project opens and each time the Members or Call tab is opened.
2. *Server* checks the request; project exists; sender is a member; reads members and looks each up in the online map → response above (owner first, then by username).
3. *Client* shows the list; the online flag enables the Call button in the Call tab (UC-18); the list is used to pick an assignee (UC-10).

**Alternative flows**

- A1 — Someone accepts an invitation: `EVT|MEMBER_JOINED` adds them without a new request.
- A2 — Online status changes later: refreshed the next time the list is opened (no presence events in this version).

**Exception flows**

| # | Situation | Server | Client |
| --- | --- | --- | --- |
| E1 | Project does not exist | ERROR 402 | Back to project list |
| E2 | Not a member | ERROR 301 | Back to project list |
| E3 | Database failure | ERROR 900 | Retry button |

**Protocol design note:** online status comes from the server’s online map (filled at login, emptied at logout / disconnect), so it is the same truth the server uses to push events and route calls.

### UC-07 · Invite Members

**Actor:** Project Owner · **Precondition:** logged in, owner of the project · **Postcondition:** a PENDING invitation exists, invitee informed

**Request** — 5 fields, logged in

```
REQ|<requestId>|INVITE_MEMBER|<projectId>|<username>
```

| Field | Rule | Client check | Server code |
| --- | --- | --- | --- |
| projectId | Required; ID | Taken from the open project (not typed) | 101 · 102 |
| username | Required; username rule; lower-cased | Inline error; “Invite” hidden for non-owners | 101 · 102 |

**Main flow**

1. *Client (owner)* types a username, sends INVITE\_MEMBER.
2. *Server* checks the request; project exists; sender is a member and OWNER; target user exists, is not the sender, not a member, has no pending invitation to this project.
3. *Server* inserts the invitation (PENDING) → `RES|<requestId>|OK|<invitationId>`
4. *Server* → invitee, if online: `EVT|INVITATION|<invitationId>|<projectId>|<b64 projectName>|<ownerUsername>`
5. *Client (owner)* shows “Invitation sent”; *client (invitee)* shows the invitation (inside a project: a notice and a counter on the “My projects” button).

**Alternative flows**

- A1 — Invitee offline: step 4 is skipped; the invitation is pushed right after their next login (UC-02 A1).
- A2 — Invitee declined earlier: a new invitation is allowed (only a PENDING one blocks).

**Exception flows**

| # | Situation | Server | Client (owner) |
| --- | --- | --- | --- |
| E1 | Project does not exist | ERROR 402 | “Project no longer exists”, reload list |
| E2 | Sender not a member / not the owner | ERROR 301 / 302 | “You can no longer manage this project” |
| E3 | Inviting yourself | ERROR 503 | “You cannot invite yourself” |
| E4 | No user with that username | ERROR 401 | “No user with that username” |
| E5 | Already a member | ERROR 501 | “\<username> is already a member” |
| E6 | Already has a pending invitation | ERROR 502 | “\<username> already has a pending invitation” |
| E7 | Owner clicks twice | Second request → ERROR 502 | Ignored: button was disabled, first OK already shown |
| E8 | Database failure | ERROR 900 | “Server error, please try again” |

**Protocol design note:** the invitation is pushed as an event so the invitee sees it instantly; storing it in the DB covers offline users without a separate “inbox” command.

### UC-08 · Respond to Invitation

**Actor:** User (invitee) · **Precondition:** logged in, has a PENDING invitation · **Postcondition:** ACCEPT → member of the project; DECLINE → invitation closed

**Request** — 5 fields, logged in

```
REQ|<requestId>|RESPOND_INVITE|<invitationId>|<decision>
```

| Field | Rule | Client check | Server code |
| --- | --- | --- | --- |
| invitationId | Required; ID | Taken from the INVITATION event | 101 · 102 |
| decision | Required; enum ACCEPT or DECLINE | Comes from the button pressed | 101 · 102 |

**Main flow (ACCEPT)**

1. *Client* sends `RESPOND_INVITE|<invitationId>|ACCEPT`.
2. *Server* checks the request; invitation exists, is PENDING and addressed to the sender.
3. *Server* in one transaction inserts `project_members` (sender, MEMBER) and sets the invitation ACCEPTED → `RES|<requestId>|OK|<projectId>`
4. *Server* → other online members: `EVT|MEMBER_JOINED|<projectId>|<username>|<b64 displayName>`
5. *Client* adds the project (role MEMBER) and opens it; members’ clients add the new name to the member list.

**Alternative flows**

- A1 — DECLINE: server sets the invitation DECLINED → `RES|<requestId>|OK|<projectId>`; owner (if online) gets `EVT|INVITATION_DECLINED|<invitationId>|<projectId>|<username>`; invitee’s client removes the invitation.

**Exception flows**

| # | Situation | Server | Client |
| --- | --- | --- | --- |
| E1 | Invitation does not exist, already answered, or belongs to another user | ERROR 404 (one code, so others’ invitations cannot be probed) | “This invitation is no longer valid”, remove it |
| E2 | Decision not ACCEPT / DECLINE | ERROR 102 | Cannot happen from the UI |
| E3 | Double click on Accept | First wins; second → ERROR 404 | Second answer ignored |
| E4 | Database failure | Rollback, ERROR 900 | “Server error, please try again”, invitation kept |

**Protocol design note:** the request uses invitationId, not projectId, so a user can only answer an invitation the server actually sent them.

### UC-09 · Create Task

**Actor:** Project Owner · **Precondition:** logged in, owner of the project · **Postcondition:** task exists, status NOT\_STARTED, no assignee

**Request** — 8 fields, logged in

```
REQ|<requestId>|CREATE_TASK|<projectId>|<b64 title>|<b64 description>|<startDate>|<dueDate>
```

| Field | Rule | Client check | Server code |
| --- | --- | --- | --- |
| projectId | Required; ID | From the open project | 101 · 102 |
| title | Required; b64; short text 1–200 after trim | Inline error, counter | 101 · 100 · 102 |
| description | Optional; b64; long text 0–2000 | Counter | 100 · 102 |
| startDate | Required; strict date | Date picker only (no free typing) | 101 · 102 |
| dueDate | Required; strict date; ≥ startDate | Picker disables days before startDate | 101 · 102 |

**Main flow**

1. *Client (owner)* fills the form, sends CREATE\_TASK.
2. *Server* checks the request; project exists; sender is a member and OWNER.
3. *Server* inserts the task (NOT\_STARTED, assignee none) → `RES|<requestId>|OK|<taskId>`
4. *Server* → other online members: `EVT|TASK_CREATED|<projectId>|<taskId>|<b64 title>|<startDate>|<dueDate>|NOT_STARTED|-`
5. *Client* adds the task to the list and Gantt chart, offers “Assign now” (UC-10).

**Alternative flows**

- A1 — Empty description: empty field, accepted.
- A2 — startDate = dueDate: a one-day task, accepted.
- A3 — Dates in the past: accepted (recording work already done); the Gantt marks it overdue if not completed.

**Exception flows**

| # | Situation | Server | Client |
| --- | --- | --- | --- |
| E1 | Title or a date missing | ERROR 101 | Highlight the field |
| E2 | startDate after dueDate, impossible date (2026-02-30), wrong format, text too long | ERROR 102 | Highlight the field |
| E3 | Project does not exist | ERROR 402 | Reload project list |
| E4 | Not a member / not the owner | ERROR 301 / 302 | “You can no longer manage this project” |
| E5 | Database failure | ERROR 900 | Form kept, “please try again” |

**Protocol design note:** dates travel as `yyyy-MM-dd` text (no time zone problems, readable in logs); the event carries every field the Gantt chart needs, so other clients draw the bar without asking again.

### UC-10 · Assign Task

**Actor:** Project Owner · **Precondition:** logged in, owner of the task’s project · **Postcondition:** task has the chosen assignee

**Request** — 5 fields, logged in

```
REQ|<requestId>|ASSIGN_TASK|<taskId>|<username>
```

| Field | Rule | Client check | Server code |
| --- | --- | --- | --- |
| taskId | Required; ID | From the open task | 101 · 102 |
| username | Required; username rule | Chosen from the member list (UC-06), not typed | 101 · 102 |

**Main flow**

1. *Client (owner)* picks a member, sends ASSIGN\_TASK.
2. *Server* checks the request; task exists; sender is a member and OWNER of its project; target user exists and is a member.
3. *Server* updates the assignee → `RES|<requestId>|OK|<taskId>`
4. *Server* → other online members: `EVT|TASK_ASSIGNED|<projectId>|<taskId>|<username>`
5. *Clients* show the assignee on the task and its Gantt bar; the new assignee’s status dropdown becomes enabled.

**Alternative flows**

- A1 — Reassign to someone else: same flow; status is kept; the previous assignee loses the right to change status.
- A2 — Owner assigns the task to themselves: allowed.
- A3 — Same assignee as now: `RES|<requestId>|OK|<taskId>`, no event (nothing changed).

**Exception flows**

| # | Situation | Server | Client |
| --- | --- | --- | --- |
| E1 | Task does not exist | ERROR 403 | “This task no longer exists”, reload tasks |
| E2 | Sender not a member / not owner | ERROR 301 / 302 | “You can no longer manage this project” |
| E3 | No user with that username | ERROR 401 | “No user with that username” |
| E4 | User exists but is not a member | ERROR 304 | “\<username> is not a member of this project” |
| E5 | Database failure | ERROR 900 | “please try again” |

**Protocol design note:** the assignee is sent by username (readable, already unique); unassigning is out of scope in this version.

### UC-11 · View Gantt Chart

**Actor:** Project member · **Precondition:** logged in, member of the project · **Postcondition:** chart drawn, kept up to date by events

**Request** — 4 fields, logged in

```
REQ|<requestId>|GET_TASKS|<projectId>
```

| Field | Rule | Client check | Server code |
| --- | --- | --- | --- |
| projectId | Required; ID | From the open project | 101 · 102 |

**Response format** (one item per task, sub-fields separated by commas, ordered by startDate then taskId)

```
RES|<requestId>|OK|<count>|<taskId>,<b64 title>,<startDate>,<dueDate>,<status>,<assignee or ->|...
RES|9|OK|2|12,RGVzaWduIERC,2026-12-01,2026-12-05,IN_PROGRESS,alice|13,QnVpbGQgc2VydmVy,2026-12-06,2026-12-15,NOT_STARTED,-
```

The client checks the response: number of items = count, each item has 6 sub-fields, dates and status valid; otherwise it treats the request as failed.

**Main flow**

1. *Client* opens the Gantt tab and sends GET\_TASKS.
2. *Server* checks the request; project exists; sender is a member; reads all tasks → response above.
3. *Client* draws one bar per task from startDate to dueDate, coloured by status, assignee on the bar; progress = completed / all tasks.
4. *Client* keeps the chart live from events without asking again: `TASK_CREATED` adds a bar, `TASK_ASSIGNED` changes its label, `TASK_STATUS_CHANGED` its colour.

**Alternative flows**

- A1 — No tasks: `RES|<requestId>|OK|0` → “No tasks yet” (owner also sees “Create task”).
- A2 — Task overdue (dueDate before today and not COMPLETED): bar marked red by the client.
- A3 — Same command used by the task list screen.

**Exception flows**

| # | Situation | Server | Client |
| --- | --- | --- | --- |
| E1 | Project does not exist | ERROR 402 | Back to project list |
| E2 | Not a member (e.g. removed) | ERROR 301 | Back to project list |
| E3 | Response malformed | — | “Unexpected server response”, Retry |
| E4 | Database failure | ERROR 900 | Retry button |

**Protocol design note:** the server sends only data; drawing, time axis and progress are client work, keeping the protocol small. Descriptions are left out of the list (they can be long) and loaded when a task is opened. Responses have no line limit, so large projects are fine.

### UC-12 · View Task Details

**Actor:** Project member · **Precondition:** logged in, member of the task’s project · **Postcondition:** task’s description, comments and attachment list shown

**Requests** — 4 fields each, logged in

```
REQ|<requestId>|GET_TASK_DESCRIPTION|<taskId>
REQ|<requestId>|GET_COMMENTS|<taskId>
REQ|<requestId>|GET_ATTACHMENTS|<taskId>
```

| Field | Rule | Client check | Server code |
| --- | --- | --- | --- |
| taskId | Required; ID | From the task clicked | 101 · 102 |

**Responses**

```
RES|<requestId>|OK|<b64 description>                                                       (empty field if none)
RES|<requestId>|OK|<count>|<commentId>,<authorUsername>,<b64 content>,<timestamp>|...       (oldest first)
RES|<requestId>|OK|<count>|<fileId>,<b64 fileName>,<fileSize>,<uploaderUsername>,<timestamp>|...   (newest first)
```

**Main flow**

1. *Client* opens a task (title, dates, status, assignee already known from GET\_TASKS) and sends the three requests.
2. *Server* checks each request; task exists; sender is a member of its project → responses above.
3. *Client* shows the description, the comments and the attachment list (each file with a Download button, UC-16).

The client checks the description response: exactly 1 field, valid Base64URL, long text 0–2000; otherwise “Unexpected server response”, Retry.

**Alternative flows**

- A1 — No description / no comments / no files: `RES|<requestId>|OK|` (empty field) / count 0 → “No description” / “No comments yet” / “No files”.
- A2 — While the task is open, `COMMENT_ADDED`, `FILE_ATTACHED` and `FILE_DELETED` events update it without a new request.

**Exception flows**

| # | Situation | Server | Client |
| --- | --- | --- | --- |
| E1 | Task does not exist | ERROR 403 | “This task no longer exists”, reload tasks |
| E2 | Not a member | ERROR 301 | Back to project list |
| E3 | Database failure | ERROR 900 | Retry button |

**Protocol design note:** description, comments and files are separate requests so the task opens fast and each part can be refreshed on its own; descriptions and comments are not sent in GET\_TASKS to keep that list small (a description can be up to 2000 characters), so the description is loaded only when its task is opened. A description cannot be edited after CREATE\_TASK, so no event is needed for it.

### UC-13 · Update Task Status

**Actor:** task’s assignee or Project Owner · **Precondition:** logged in, member of the project · **Postcondition:** task has the new status

**Request** — 5 fields, logged in

```
REQ|<requestId>|UPDATE_TASK_STATUS|<taskId>|<status>
```

| Field | Rule | Client check | Server code |
| --- | --- | --- | --- |
| taskId | Required; ID | From the open task | 101 · 102 |
| status | Required; enum NOT\_STARTED, IN\_PROGRESS, COMPLETED | Dropdown with the three values; enabled only for assignee and owner | 101 · 102 |

**Main flow**

1. *Client* sends UPDATE\_TASK\_STATUS with the chosen value.
2. *Server* checks the request; task exists; sender is a member; sender is the assignee or the OWNER.
3. *Server* updates the status → `RES|<requestId>|OK|<taskId>|<status>`
4. *Server* → other online members: `EVT|TASK_STATUS_CHANGED|<projectId>|<taskId>|<status>|<byUsername>`
5. *Clients* show the new status and recolour the Gantt bar.

**Alternative flows**

- A1 — Reopen: COMPLETED → IN\_PROGRESS or NOT\_STARTED is allowed (any change between the three values).
- A2 — Same status as now: OK, no event.
- A3 — Task has no assignee: only the owner can change it.

**Exception flows**

| # | Situation | Server | Client |
| --- | --- | --- | --- |
| E1 | Sender is neither assignee nor owner (e.g. task was reassigned meanwhile) | ERROR 303 | “Only the assignee or the owner can change this task”, dropdown reset |
| E2 | Value not one of the three | ERROR 102 | Cannot happen from the dropdown |
| E3 | Task does not exist | ERROR 403 | Reload tasks |
| E4 | Not a member | ERROR 301 | Back to project list |
| E5 | Owner and assignee change it at the same moment | Applied in arrival order; the later one wins; both clients end up equal via the event | Shows the final value |
| E6 | Database failure | ERROR 900 | Dropdown reset, “please try again” |

**Protocol design note:** the status is an enum word, not a number, so logs read `IN_PROGRESS` instead of `1`; the RES repeats the stored status so the client always shows what the server saved.

### UC-14 · Add Comment

**Actor:** Project member · **Precondition:** logged in, member of the task’s project · **Postcondition:** comment stored and shown to members

**Request** — 5 fields, logged in

```
REQ|<requestId>|ADD_COMMENT|<taskId>|<b64 content>
```

| Field | Rule | Client check | Server code |
| --- | --- | --- | --- |
| taskId | Required; ID | From the open task | 101 · 102 |
| content | Required; b64; long text 1–2000 after trim (line breaks allowed) | Send button disabled when empty; counter 0/2000 | 101 · 100 · 102 |

**Main flow**

1. *Client* trims the text, sends ADD\_COMMENT.
2. *Server* checks the request; task exists; sender is a member of its project.
3. *Server* inserts the comment with the server time → `RES|<requestId>|OK|<commentId>|<timestamp>`
4. *Server* → other online members: `EVT|COMMENT_ADDED|<projectId>|<taskId>|<commentId>|<authorUsername>|<b64 content>|<timestamp>`
5. *Clients* viewing the task append it; others increase the task’s comment counter.

**Alternative flows**

- A1 — Multi-line comment, emoji, `|` or Vietnamese: safe because the content is Base64URL.
- A2 — Two comments arrive close together: all clients order by commentId, so everyone sees the same order.

**Exception flows**

| # | Situation | Server | Client |
| --- | --- | --- | --- |
| E1 | Empty or only spaces | ERROR 101 | Send button already disabled |
| E2 | Over 2000 characters or control characters | ERROR 102 | “Comment is too long” |
| E3 | Task does not exist | ERROR 403 | “This task no longer exists” |
| E4 | Not a member | ERROR 301 | Back to project list |
| E5 | No response / connection lost | — | Comment marked “not sent — retry” |
| E6 | Database failure | ERROR 900 | Text kept in the box |

**Protocol design note:** the server sets the timestamp, so comment times do not depend on each user’s clock.

### UC-15 · Attach File

**Actor:** Task assignee or Project Owner · **Precondition:** logged in, assignee of the task or owner of its project · **Postcondition:** file stored, verified, listed on the task

**Requests** — four commands, logged in

```
REQ|<requestId>|UPLOAD_START|<taskId>|<b64 fileName>|<fileSize>|<totalChunks>     (7 fields)
REQ|<requestId>|UPLOAD_CHUNK|<uploadId>|<chunkIndex>|<b64 data>                  (6 fields)
REQ|<requestId>|UPLOAD_END|<uploadId>|<sha256Hex>                                (5 fields)
REQ|<requestId>|UPLOAD_ABORT|<uploadId>                                          (4 fields)
```

| Field | Rule | Client check | Server code |
| --- | --- | --- | --- |
| taskId | Required; ID | From the open task; Select file shown only to the task’s assignee and the owner | 101 · 102 |
| fileName | Required; b64; 1–255 characters; no / or \\ ; not . or .. ; no control characters | Checked after the file is picked | 101 · 100 · 102 |
| fileSize | Required; integer 1 … 10,485,760 | Picker refuses larger files | 101 · 102 (0 or not a number) · 601 (too large) |
| totalChunks | Required; integer = ceil(fileSize / 65,536) | Computed, never typed | 101 · 102 |
| uploadId | Required; ID; must belong to this session | From UPLOAD\_START’s OK | 101 · 102 · 406 |
| chunkIndex | Required; integer 0 … totalChunks − 1 | Loop counter | 101 · 102 · 602 |
| data | Required; b64; decoded size 65,536 (last chunk: the remainder) | Read from the file | 101 · 100 · 602 |
| sha256Hex | Required; exactly 64 characters 0–9 a–f | Computed from the file | 101 · 102 |

**Main flow**

1. *Client* picks a file, computes totalChunks and SHA-256, sends UPLOAD\_START.
2. *Server* checks the request; task exists; sender is a member; sender is the task’s assignee or the project owner (Rule 5); creates a temp file and an upload bound to this session; starts a 60 s idle timer → `RES|<requestId>|OK|<uploadId>`
3. *Client* for i = 0 … totalChunks − 1 sends UPLOAD\_CHUNK and waits for its OK before the next (stop-and-wait); progress bar = (i + 1) / totalChunks.
4. *Server* per chunk: checks index and size, writes at offset i × 65,536, marks it received, resets the timer → `RES|<requestId>|OK|<chunkIndex>`
5. *Client* sends UPLOAD\_END with the SHA-256.
6. *Server* checks all chunks arrived, hashes the temp file, compares, moves it to storage as `<fileId>.bin`, inserts the attachment → `RES|<requestId>|OK|<fileId>`
7. *Server* → other online members: `EVT|FILE_ATTACHED|<projectId>|<taskId>|<fileId>|<b64 fileName>|<fileSize>|<uploaderUsername>`
8. *Clients* list the file on the task.

**Alternative flows**

- A1 — User cancels: client sends UPLOAD\_ABORT; server deletes the temp file → `RES|<requestId>|OK`.
- A2 — Same chunk sent twice (retry after a timeout): server overwrites it and answers OK again (idempotent).
- A3 — Another file with the same name on the task: allowed, each has its own fileId.
- A4 — Events (chat, task updates) arrive between chunk responses: matched by requestId, the upload continues.

**Exception flows**

| # | Situation | Server | Client |
| --- | --- | --- | --- |
| E1 | File larger than 10 MB | ERROR 601 at START | “File is larger than 10 MB” |
| E2 | Empty file, bad name, totalChunks wrong | ERROR 102 at START | “Invalid file” |
| E3 | Task gone / not a member | ERROR 403 / 301 | Close the dialog |
| E4 | Chunk index out of range or wrong size | ERROR 602 | Bug: send UPLOAD\_ABORT, show error |
| E5 | No chunk for 60 s, or uploadId of another session | Upload discarded; later requests → ERROR 406 | Restart from START |
| E6 | END sent with chunks missing | ERROR 604 (message says how many); upload stays open | “Upload incomplete, please try again” + Retry: sends the whole file again from START; the old upload is discarded after 60 s idle |
| E7 | SHA-256 differs (data corrupted) | ERROR 603; upload deleted | “File was corrupted in transfer” + Retry |
| E8 | Connection lost mid-upload | All uploads of that session deleted | After reconnect, restart from START |
| E9 | Disk or database failure | ERROR 900; upload discarded | “please try again” |
| E10 | Sender is neither the task’s assignee nor the owner (at START, or at END if the task was reassigned meanwhile) | ERROR 303; at END the upload is discarded | “Only the assignee or the owner can attach files” (Select file is hidden, so only after a reassignment) |

**Protocol design note:** files use the same one-line text format as every other message (Base64URL chunks) instead of raw bytes, so one reader handles everything and events are never blocked by a long transfer; 64 KB chunks keep each line under the 128 KB limit (about 87,400 characters); SHA-256 proves the stored file equals the original; storing as `<fileId>.bin` means a crafted file name can never write outside the storage folder.

### UC-16 · Download File

**Actor:** Project member · **Precondition:** logged in, member of the file’s project · **Postcondition:** a verified copy of the file saved on the user’s computer

**Requests** — logged in

```
REQ|<requestId>|DOWNLOAD_START|<fileId>                      (4 fields)
REQ|<requestId>|DOWNLOAD_CHUNK|<fileId>|<chunkIndex>          (5 fields)
```

| Field | Rule | Client check | Server code |
| --- | --- | --- | --- |
| fileId | Required; ID | From the attachment list | 101 · 102 |
| chunkIndex | Required; integer 0 … totalChunks − 1 | Loop counter | 101 · 102 · 602 |

**Main flow**

1. *Client* user presses Download, chooses where to save; client sends DOWNLOAD\_START.
2. *Server* checks the request; file exists; sender is a member of its project → `RES|<requestId>|OK|<b64 fileName>|<fileSize>|<totalChunks>|<sha256Hex>`
3. *Client* for i = 0 … totalChunks − 1 sends DOWNLOAD\_CHUNK and waits for the answer (stop-and-wait); progress bar.
4. *Server* reads 65,536 bytes at offset i × 65,536 (last chunk: the rest) → `RES|<requestId>|OK|<chunkIndex>|<b64 data>`
5. *Client* writes each chunk at its offset to a temporary file; after the last one computes SHA-256, compares with step 2, renames the file to its final name.

**Alternative flows**

- A1 — Connection drops in the middle: after reconnecting the client asks only for the chunks it is missing (the server keeps no download state).
- A2 — User cancels: client stops asking and deletes the temporary file; nothing to tell the server.

**Exception flows**

| # | Situation | Server | Client |
| --- | --- | --- | --- |
| E1 | File does not exist | ERROR 405 | “This file no longer exists”, refresh list |
| E2 | Not a member | ERROR 301 | Back to project list |
| E3 | Chunk index out of range | ERROR 602 | Bug: stop and show error |
| E4 | File missing on the server’s disk | ERROR 900 | “Server error, please try again” |
| E5 | SHA-256 differs at the end | — | Delete the temporary file, “Download corrupted” + Retry |
| E6 | Chunk data size wrong or bad Base64URL | — | Treat as failed, Retry |

**Protocol design note:** the client pulls chunk by chunk, so it controls the pace, can resume after a drop, and events can arrive between chunks; the same 64 KB Base64URL chunks and SHA-256 check as UC-15 keep upload and download symmetric.

### UC-17 · Chat with Project Members

**Actor:** Project member · **Precondition:** logged in, member of the project · **Postcondition:** message stored, delivered live to online members

**Requests** — logged in; one chat room per project

```
REQ|<requestId>|SEND_CHAT|<projectId>|<b64 content>                           (5 fields)
REQ|<requestId>|GET_CHAT_HISTORY|<projectId>|<beforeMessageId>|<limit>        (6 fields)
```

| Field | Rule | Client check | Server code |
| --- | --- | --- | --- |
| projectId | Required; ID | From the open project | 101 · 102 |
| content | Required; b64; long text 1–2000 after trim | Send disabled when empty; counter | 101 · 100 · 102 |
| beforeMessageId | Required; integer ≥ 0 (0 = newest) | 0 first, then the oldest messageId shown | 101 · 102 |
| limit | Required; integer 1–100 | Always 50 | 101 · 102 |

**Main flow — open the chat**

Triggered in two cases:
- the user opens a project (the chat history loads with the other tabs; selecting the Chat tab later sends nothing, it only clears the unread badge);
- the client reconnects while a project is open (the history is reloaded from the newest message).

1. *Client* sends `GET_CHAT_HISTORY|<projectId>|0|50`.
2. *Server* checks the request; project exists; sender is a member → `RES|<requestId>|OK|<count>|<messageId>,<senderUsername>,<b64 content>,<timestamp>|...` (newest first).
3. *Client* shows them oldest at the top.

**Main flow — send a message**

1. *Client* trims, shows the message greyed (“sending”), sends SEND\_CHAT.
2. *Server* checks the request; project exists; sender is a member; stores the message with the server time → `RES|<requestId>|OK|<messageId>|<timestamp>`
3. *Server* → other online members: `EVT|CHAT_MESSAGE|<projectId>|<messageId>|<senderUsername>|<b64 content>|<timestamp>`
4. *Client (sender)* marks it sent; *other clients* append it, or show an unread badge if that chat is not open.

**Alternative flows**

- A1 — Scroll to the top: `GET_CHAT_HISTORY|<projectId>|<oldestMessageIdShown>|50`; fewer than 50 returned → no more history.
- A2 — Recipient offline: no event; they read it from history when they open the chat.
- A3 — New member: can read the whole project history.
- A4 — An event arrives while history is loading: client drops duplicates by messageId.

**Exception flows**

| # | Situation | Server | Client |
| --- | --- | --- | --- |
| E1 | Empty message | ERROR 101 | Send button already disabled |
| E2 | Too long / control characters / bad limit | ERROR 102 | “Message is too long” |
| E3 | Project does not exist / not a member | ERROR 402 / 301 | Back to project list |
| E4 | No response or connection lost while sending | — | Message marked “not sent — tap to retry” |
| E5 | Two members send at the same moment | Server gives increasing messageIds | All clients sort by messageId → same order |
| E6 | Database failure | ERROR 900 | “not sent — tap to retry” |

**Protocol design note:** messages are stored then pushed (not peer-to-peer), so offline members never lose a message and every message is logged by the server; paging by messageId instead of page number stays correct while new messages keep arriving.

### UC-18 · Conduct Video Calls

**Actor:** Project member (caller, callee) · **Precondition:** both logged in, members of the same project, neither in a call · **Postcondition:** one-to-one call carried by UDP through the server relay, then ended

Call states on the server: **RINGING** → **ACTIVE** → removed. A user with a RINGING or ACTIVE call is busy.

**Requests (TCP)** — logged in

```
REQ|<requestId>|CALL_INVITE|<projectId>|<calleeUsername>      (5 fields)
REQ|<requestId>|CALL_RESPOND|<callId>|<decision>              (5 fields)
REQ|<requestId>|CALL_END|<callId>|<reason>                    (5 fields)
REQ|<requestId>|CALL_MEDIA_STATE|<callId>|<kind>|<state>      (6 fields)
```

**Datagrams (UDP)** — wrong field count, unknown type or bad value → dropped and logged, no reply

```
REGISTER|<callId>|<mediaToken>                                                     (3 fields)
REGISTER_OK|<callId>                                                               (2 fields)
MEDIA|<callId>|<mediaToken>|<kind>|<seq>|<timestamp>|<part>|<totalParts>|<b64 payload>   (9 fields, ≤ 1200 bytes)
```

| Field | Rule | Client check | Server code |
| --- | --- | --- | --- |
| projectId | Required; ID | From the open project | 101 · 102 |
| calleeUsername | Required; username rule | Picked from online members (UC-06); Call button disabled for offline ones and for yourself | 101 · 102 |
| callId | Required; ID | From the call events | 101 · 102 |
| decision | Required; enum ACCEPT or REJECT | From the button | 101 · 102 |
| reason | Required; enum HANG\_UP or MEDIA\_FAILED | Set by the client | 101 · 102 |
| kind (CALL\_MEDIA\_STATE) | Required; enum AUDIO or VIDEO | From the Mute / Camera off button | 101 · 102 |
| state | Required; enum ON or OFF | From the Mute / Camera off button | 101 · 102 |
| mediaToken | 22-character random string issued by the server | From CALL\_RESPOND OK / CALL\_ACCEPTED | UDP: drop |
| kind, seq, timestamp, part, totalParts | AUDIO or VIDEO; integers; 1 ≤ part ≤ totalParts | Set by the sender | UDP: drop |

**Main flow**

1. *Caller client* sends CALL\_INVITE.
2. *Server* checks the request; project exists; caller and callee are members; callee is not the caller, is online, not busy; caller not in a call. Creates the call (RINGING), starts a 30 s ring timer → `RES|<requestId>|OK|<callId>` to the caller, `EVT|CALL_INCOMING|<callId>|<projectId>|<callerUsername>` to the callee.
3. *Callee client* shows Accept / Reject, sends `CALL_RESPOND|<callId>|ACCEPT`.
4. *Server* sets ACTIVE, creates one mediaToken per participant → `RES|<requestId>|OK|<callId>|<calleeMediaToken>|<udpPort>` to the callee, `EVT|CALL_ACCEPTED|<callId>|<callerMediaToken>|<udpPort>` to the caller.
5. *Each client* opens a UDP socket and sends `REGISTER|<callId>|<mediaToken>` to the server’s udpPort.
6. *Server* checks callId ACTIVE + token belongs to a participant, stores that participant’s source IP:port → `REGISTER_OK|<callId>`.
7. *Each client* sends MEDIA continuously: audio one packet per 20 ms; each video frame JPEG-compressed and split into parts sharing one timestamp.
8. *Server* relays each MEDIA only if callId ACTIVE, token matches and source IP:port = registered one → forwards it unchanged to the other participant.
9. *Receiving client* draws a video frame only when all its parts arrived; plays audio in timestamp order with \~100 ms buffer.
10. *Either client* sends `CALL_END|<callId>|HANG_UP` → server removes the call (tokens stop working) → `RES|<requestId>|OK|<callId>`, `EVT|CALL_ENDED|<callId>|HANG_UP` to the other.

**Alternative flows**

- A1 — Callee rejects: `CALL_RESPOND|<callId>|REJECT` → call removed → `RES|…|OK|<callId>`, `EVT|CALL_REJECTED|<callId>` to the caller.
- A2 — Caller cancels while ringing: `CALL_END|<callId>|HANG_UP` → callee gets `EVT|CALL_ENDED|<callId>|CANCELLED`.
- A3 — No answer in 30 s: server removes the call → `EVT|CALL_ENDED|<callId>|NO_ANSWER` to both.
- A4 — Packet loss: a lost audio packet = short gap; a lost video part = that frame skipped; nothing is resent.
- A5 — Microphone or camera turned off / on during an ACTIVE call: the client stops (OFF) or resumes (ON) sending MEDIA of that kind and sends `CALL_MEDIA_STATE|<callId>|<kind>|<state>` → server → `RES|<requestId>|OK|<callId>`, `EVT|CALL_MEDIA_STATE|<callId>|<kind>|<state>` to the other participant. The other client shows “\<peer> is muted” (AUDIO OFF) or the placeholder with “\<peer> turned the camera off” instead of the last frame (VIDEO OFF); ON removes it. Both kinds are ON when the call becomes ACTIVE.

**Exception flows**

| # | Situation | Server | Client |
| --- | --- | --- | --- |
| E1 | Callee offline | ERROR 504 | “\<callee> is offline” |
| E2 | Callee busy | ERROR 505 | “\<callee> is busy” |
| E3 | Caller already in a call | ERROR 506 | “End your current call first” |
| E4 | Calling yourself / callee not a member | ERROR 503 / 304 | Cannot happen from the UI |
| E5 | Caller not a member / project gone | ERROR 301 / 402 | Back to project list |
| E6 | Respond or end a call that no longer exists (both hang up at once; accept just as 30 s expires) | ERROR 407 | Ignore, call already shown as ended |
| E7 | CALL\_RESPOND by someone who is not the callee, or call not RINGING | ERROR 506 | Ignore |
| E8 | No REGISTER\_OK within 1 s | No reply sent (bad or lost REGISTER) | Resend every 1 s; after 5 tries sends CALL\_END with reason MEDIA\_FAILED and shows “Call failed”; the other side gets CALL\_ENDED with reason MEDIA\_FAILED |
| E9 | MEDIA with wrong token, wrong address, or for an ended call | Dropped and logged | — |
| E10 | A participant disconnects, logs out, or misses PING | Call removed | Other side gets CALL\_ENDED with reason PEER\_DISCONNECTED |
| E11 | CALL\_MEDIA\_STATE for a call that no longer exists or by a non-participant (407); for a call still RINGING (506) | ERROR 407 / 506 | Ignore (the call window is closing, or media has not started yet) |

**Protocol design note:** signalling (invite, answer, end) needs reliability, so it uses TCP; media needs low delay and tolerates loss, so it uses UDP. Relaying through the server avoids NAT problems and lets the server check every packet. Per-participant tokens plus the registered address stop strangers from injecting media; invalid UDP packets get no reply so a scanner learns nothing. Datagrams stay ≤ 1200 bytes to avoid IP fragmentation (one lost fragment would lose the whole packet). Mute / camera on-off is a state change, not media, so it is signalled over TCP (CALL\_MEDIA\_STATE): over UDP one lost packet would leave the other side showing the wrong state, and simply stopping MEDIA cannot be told apart from packet loss.

### UC-19 · Log out

**Actor:** User · **Precondition:** logged in · **Postcondition:** session back to logged out, user offline; TCP connection stays open

**Request** — 3 fields, logged in

```
REQ|<requestId>|LOGOUT
```

No parameters. Client check: if a call or an upload is running, ask “End the call / cancel the upload and log out?” first.

**Main flow**

1. *Client* sends LOGOUT.
2. *Server* checks the request; ends the user’s call if any (peer gets `EVT|CALL_ENDED|<callId>|PEER_DISCONNECTED`), deletes the session’s open uploads, removes the user from the online map, sets the session to logged out.
3. *Server* → `RES|<requestId>|OK`
4. *Client* clears data and credentials from memory, shows the login screen.

**Alternative flows**

- A1 — User closes the app without logging out: the TCP connection closes; the server does the same clean-up as step 2.
- A2 — Log in again on the same connection afterwards: allowed (UC-02).

**Exception flows**

| # | Situation | Server | Client |
| --- | --- | --- | --- |
| E1 | Not logged in | ERROR 203 | Already on the login screen |
| E2 | Extra fields | ERROR 100 | Cannot happen (encoder) |
| E3 | No response in 10 s / connection lost | Server cleans up when it notices the closed connection | Log out locally anyway and show the login screen |

**Protocol design note:** the connection is kept so a different user can log in without reconnecting; the stateful session is simply reset.

### UC-20 · Delete File

**Actor:** Uploader of the file or Project Owner · **Precondition:** logged in, member of the file’s project · **Postcondition:** the attachment is no longer listed and its stored file is removed from the server

**Request** — 4 fields, logged in

```
REQ|<requestId>|DELETE_ATTACHMENT|<fileId>                    (4 fields)
```

| Field | Rule | Client check | Server code |
| --- | --- | --- | --- |
| fileId | Required; ID | From the attachment list; Delete shown only for the uploader and the owner; “Delete \<file name>?” confirmation | 101 · 102 |

**Main flow**

1. *Client* (uploader or owner) presses Delete next to a file, confirms, sends DELETE\_ATTACHMENT.
2. *Server* checks the request; file exists; sender is a member of its project; sender is the uploader or the project owner; in one transaction deletes the attachment row, then deletes `<fileId>.bin` from the storage folder → `RES|<requestId>|OK|<fileId>`
3. *Server* → other online members: `EVT|FILE_DELETED|<projectId>|<taskId>|<fileId>|<byUsername>`
4. *Clients* remove the file from the task’s list (the sender on OK, the others on the event).

**Alternative flows**

- A1 — Someone is downloading that file: their next DOWNLOAD\_CHUNK gets ERROR 405 and their client shows “This file no longer exists” (UC-16 E1).
- A2 — Two users delete the same file at the same moment: the first one wins; the second gets ERROR 405.
- A3 — The stored file is already missing from the disk: the row is still deleted and the server logs it; the client sees a normal OK.

**Exception flows**

| # | Situation | Server | Client |
| --- | --- | --- | --- |
| E1 | File does not exist (already deleted) | ERROR 405 | “This file no longer exists”, remove it from the list |
| E2 | Not a member / project gone | ERROR 301 / 402 | Back to project list |
| E3 | Sender is neither the uploader nor the owner | ERROR 305 | “Only the uploader or the owner can delete this file” (cannot happen from the UI) |
| E4 | Database failure | Rollback, ERROR 900; nothing deleted | “Server error, please try again” |

**Protocol design note:** deleting is permanent, so the client asks for confirmation and the server checks the uploader-or-owner rule again (the hidden button is not a security check). The row is deleted first and the stored file right after: if removing the file from the disk fails, no row points to it any more, so a listed file can never be missing (the same rule as UC-15). FILE\_DELETED keeps every open task view correct without reloading, the mirror of FILE\_ATTACHED.
