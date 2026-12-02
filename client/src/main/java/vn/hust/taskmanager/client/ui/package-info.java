/**
 * JavaFX screens (plain Java code, no FXML, to keep it simple):
 * <pre>
 * LoginView        register + log in, server address field "ip:port"      (STEP 08)
 * ErrorMessages    error code -> text shown to the user                    (STEP 08)
 * ProjectListView  my projects, create project, invitation badge           (shell 08; STEP 09, 10)
 * ProjectView      tabs: Tasks | Gantt | Members | Chat                    (shell 08; Members 10, Tasks 11, Gantt 12, Chat 16)
 * TaskDetailView   details, status, comments, attachments                  (shell 08; STEP 13, 14, 15)
 * CallWindow       ringing dialog, local + remote video                    (shell 08; STEP 17-19)
 * </pre>
 * The shells are created in STEP 08 so the two team members can work on different
 * files / tabs in parallel without overwriting each other.
 * Every screen: client-side checks with common.Validators before sending,
 * button disabled until the response arrives, error code -> own message text.
 */
package vn.hust.taskmanager.client.ui;
