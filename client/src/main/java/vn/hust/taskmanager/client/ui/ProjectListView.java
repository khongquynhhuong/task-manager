package vn.hust.taskmanager.client.ui;

import java.util.List;
import javafx.collections.ListChangeListener;
import javafx.geometry.Insets;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import vn.hust.taskmanager.client.ClientApp;
import vn.hust.taskmanager.client.ClientApp.Invitation;
import vn.hust.taskmanager.client.net.ResponseReader;
import vn.hust.taskmanager.common.Base64Url;
import vn.hust.taskmanager.common.Command;
import vn.hust.taskmanager.common.Message;
import vn.hust.taskmanager.common.ProtocolException;
import vn.hust.taskmanager.common.Validators;

/**
 * UC-04 View my projects, UC-05 Create project (STEP 09) and the invitations panel with
 * Accept / Decline (UC-08, STEP 10).
 */
public class ProjectListView extends BorderPane {

    public record ProjectItem(long id, String name, String role, long memberCount) {}

    private final ClientApp app;
    private final ListView<ProjectItem> list = new ListView<>();
    private final Label listStatus = new Label();
    private final Button retry = new Button("Retry");
    private final TextField name = new TextField();
    private final TextArea description = new TextArea();
    private final Label nameCounter = new Label("0/100");
    private final Label descCounter = new Label("0/1000");
    private final Label formError = new Label();
    private final Button create = new Button("Create project");
    private final VBox invitationBox = new VBox(6);
    private final ListChangeListener<Invitation> invitationListener = c -> showInvitations();
    private VBox form;
    private Boolean wide; // current layout, null before the first one

    public ProjectListView(ClientApp app) {
        this.app = app;
        setPadding(new Insets(16));

        // ---- center: my projects (UC-04)
        Label header = new Label("My projects");
        header.getStyleClass().add("section-title");
        list.setPlaceholder(new Label("No projects yet - create one or wait for an invitation")); // A1
        list.setCellFactory(v -> new ListCell<>() {
            @Override
            protected void updateItem(ProjectItem p, boolean empty) {
                super.updateItem(p, empty);
                setText(null);
                if (empty || p == null) {
                    setGraphic(null);
                    return;
                }
                Label name = new Label(p.name());
                name.getStyleClass().add("item-title");
                Label role = new Label(p.role().equals("OWNER") ? "Owner" : "Member");
                role.getStyleClass().add("badge");
                if (p.role().equals("OWNER")) role.getStyleClass().add("owner");
                Label count = new Label(p.memberCount() + " member(s)");
                count.getStyleClass().add("muted");
                javafx.scene.layout.Region gap = new javafx.scene.layout.Region();
                HBox.setHgrow(gap, Priority.ALWAYS);
                HBox row = new HBox(10, name, role, gap, count);
                row.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
                setGraphic(row);
            }
        });
        list.setOnMouseClicked(e -> {
            ProjectItem p = list.getSelectionModel().getSelectedItem();
            if (e.getClickCount() == 2 && p != null) app.openProject(p.id(), p.name(), p.role());
        });
        Button open = new Button("Open");
        open.getStyleClass().add("primary");
        open.setOnAction(e -> {
            ProjectItem p = list.getSelectionModel().getSelectedItem();
            if (p != null) app.openProject(p.id(), p.name(), p.role());
        });
        retry.setVisible(false);
        retry.managedProperty().bind(retry.visibleProperty());
        retry.setOnAction(e -> reload());
        VBox.setVgrow(list, Priority.ALWAYS);
        listStatus.getStyleClass().add("muted");
        HBox actions = new HBox(8, open, retry, listStatus);
        actions.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
        VBox projects = new VBox(10, header, list, actions);
        projects.getStyleClass().add("card");
        list.setMinHeight(90);                   // at least ~2 rows before the page scrolls
        list.setPrefHeight(220);
        setCenter(projects);

        // ---- bottom: create project (UC-05)
        description.setPrefRowCount(3);
        description.setWrapText(true);
        name.textProperty().addListener((o, a, b) -> nameCounter.setText(b.trim().length() + "/100"));
        description.textProperty().addListener((o, a, b) -> descCounter.setText(b.trim().length() + "/1000"));
        formError.getStyleClass().add("error-text");
        nameCounter.getStyleClass().add("muted");
        descCounter.getStyleClass().add("muted");
        create.getStyleClass().add("primary");
        create.setOnAction(e -> create());
        name.setPromptText("Project name");
        HBox.setHgrow(name, Priority.ALWAYS);
        Label formTitle = new Label("New project");
        formTitle.getStyleClass().add("section-title");
        HBox createRow = new HBox(8, create, formError);
        createRow.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
        HBox nameRow = new HBox(8, name, nameCounter);
        nameRow.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
        VBox form = new VBox(8, formTitle, nameRow,
                new HBox(8, new Label("Description (optional)"), descCounter), description, createRow);
        form.getStyleClass().add("card");
        this.form = form;

        // ---- invitations (UC-08): on the right when wide, above the form when narrow
        invitationBox.getStyleClass().add("card");
        widthProperty().addListener((o, a, w) -> layoutFor(w.doubleValue()));
        layoutFor(980);
        app.invitations().addListener(invitationListener);
        showInvitations();
    }

    /** Responsive layout: 3 areas side by side when wide, stacked when narrow (window made smaller). */
    private void layoutFor(double width) {
        boolean nowWide = width >= 760;
        if (wide != null && wide == nowWide) return;
        wide = nowWide;
        if (nowWide) {
            invitationBox.setPrefWidth(290);
            BorderPane.setMargin(invitationBox, new Insets(0, 0, 0, 14));
            BorderPane.setMargin(form, new Insets(14, 0, 0, 0));
            setRight(invitationBox);
            setBottom(form);
        } else {
            setRight(null);
            invitationBox.setPrefWidth(USE_COMPUTED_SIZE);
            VBox bottom = new VBox(14, invitationBox, form);
            BorderPane.setMargin(bottom, new Insets(14, 0, 0, 0));
            setBottom(bottom);
        }
    }

    // ---------------------------------------------------------------- UC-04

    public void reload() {
        listStatus.setText("Loading...");
        retry.setVisible(false);
        app.call(Command.GET_PROJECTS, null, this::showProjects, fail -> {
            listStatus.setText(fail.text());
            retry.setVisible(true);                         // E3 Retry
        });
    }

    private void showProjects(Message res) {
        try {
            List<ProjectItem> items = new java.util.ArrayList<>();
            for (List<String> f : ResponseReader.items(res, 4)) { // projectId,b64 name,role,memberCount
                items.add(new ProjectItem(ResponseReader.number(f.get(0)), Base64Url.decodeText(f.get(1)),
                        ResponseReader.oneOf(f.get(2), "OWNER", "MEMBER"), ResponseReader.number(f.get(3))));
            }
            list.getItems().setAll(items);
            listStatus.setText("");
        } catch (ResponseReader.UnexpectedResponseException | ProtocolException e) {
            listStatus.setText("Unexpected server response");   // E2
            retry.setVisible(true);
        }
    }

    // ---------------------------------------------------------------- UC-05

    private void create() {
        formError.setText("");
        String n;
        String d;
        try {
            n = Validators.shortText(name.getText(), 1, 100);
            d = Validators.longText(description.getText().replace("\r\n", "\n"), 0, 1000);
        } catch (ProtocolException e) {
            formError.setText(messageFor(e));
            return;
        }
        String b64Desc = d.isEmpty() ? "" : Base64Url.encodeText(d); // A1: empty field "…|<b64 name>|"
        app.call(Command.CREATE_PROJECT, create, res -> {
            try {
                ResponseReader.fieldCount(res, 1);
                long id = ResponseReader.number(res.field(0));
                name.clear();
                description.clear();
                app.openProject(id, n, "OWNER");             // step 4: add with role OWNER and open it
            } catch (ResponseReader.UnexpectedResponseException e) {
                formError.setText(e.getMessage());
            }
        }, fail -> formError.setText(fail.code() == 101 ? "Project name is required" : fail.text()),
                Base64Url.encodeText(n), b64Desc);
    }

    private static String messageFor(ProtocolException e) {
        return e.error().code() == 101 ? "Project name is required" : e.getMessage();
    }

    // ---------------------------------------------------------------- UC-08

    private void showInvitations() {
        invitationBox.getChildren().clear();
        Label header = new Label("Invitations (" + app.invitations().size() + ")");
        header.getStyleClass().add("section-title");
        invitationBox.getChildren().add(header);
        if (app.invitations().isEmpty()) {
            Label none = new Label("No pending invitations");
            none.getStyleClass().add("muted");
            invitationBox.getChildren().add(none);
        }
        for (Invitation inv : List.copyOf(app.invitations())) {
            Label text = new Label(inv.ownerUsername() + " invited you to \"" + inv.projectName() + "\"");
            text.setWrapText(true);
            Button accept = new Button("Accept");
            accept.getStyleClass().addAll("success", "small");
            Button decline = new Button("Decline");
            decline.getStyleClass().add("small");
            Label result = new Label();
            result.getStyleClass().add("error-text");
            accept.setOnAction(e -> respond(inv, "ACCEPT", accept, decline, result));
            decline.setOnAction(e -> respond(inv, "DECLINE", accept, decline, result));
            VBox card = new VBox(6, text, new HBox(6, accept, decline), result);
            card.getStyleClass().add("invite-card");
            invitationBox.getChildren().add(card);
        }
    }

    private void respond(Invitation inv, String decision, Button accept, Button decline, Label result) {
        decline.setDisable(true);                            // E3: no double answer from the UI
        app.call(Command.RESPOND_INVITE, accept, res -> {
            app.invitations().remove(inv);
            if (decision.equals("ACCEPT")) {
                app.openProject(inv.projectId(), inv.projectName(), "MEMBER"); // step 5: open it
            }
        }, fail -> {
            decline.setDisable(false);
            if (fail.code() == 404) {                         // E1: no longer valid -> remove it
                app.invitations().remove(inv);
                app.showError("This invitation is no longer valid");
            } else {
                result.setText(fail.text());                  // E4: invitation kept
            }
        }, Long.toString(inv.id()), decision);
    }

    /** Called when this screen is left, so the invitation list stops updating a hidden view. */
    public void dispose() {
        app.invitations().removeListener(invitationListener);
    }
}
