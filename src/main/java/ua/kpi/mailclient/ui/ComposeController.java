package ua.kpi.mailclient.ui;

import javafx.concurrent.Task;
import javafx.fxml.FXML;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.stage.Stage;
import javafx.stage.WindowEvent;
import ua.kpi.mailclient.AppContext;
import ua.kpi.mailclient.domain.Account;
import ua.kpi.mailclient.domain.Address;
import ua.kpi.mailclient.domain.Attachment;
import ua.kpi.mailclient.domain.EmailMessage;
import ua.kpi.mailclient.domain.Importance;
import ua.kpi.mailclient.domain.InvalidMessageException;
import ua.kpi.mailclient.domain.MessageBuilder;
import ua.kpi.mailclient.mail.send.SendResult;

import java.io.File;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.stream.Collectors;

public class ComposeController {
    private final AppContext context;

    @FXML private Button sendButton;
    @FXML private Button saveDraftButton;
    @FXML private Button attachButton;
    @FXML private ComboBox<Importance> importanceBox;
    @FXML private ComboBox<Account> fromBox;
    @FXML private TextField toField;
    @FXML private TextField ccField;
    @FXML private TextField bccField;
    @FXML private TextField subjectField;
    @FXML private VBox attachmentsBox;
    @FXML private FlowPane attachmentsPane;
    @FXML private Label attachmentsInfo;
    @FXML private TextArea bodyArea;
    @FXML private Label statusLabel;
    @FXML private ProgressBar progressBar;

    private final List<Attachment> attachments = new ArrayList<>();
    private Long draftId;
    private String messageIdHeader;
    private String inReplyTo;
    private SendResult.Status lastStatus;
    private String savedSnapshot = "";
    private boolean busy;
    private Consumer<String> onChange = text -> { };

    public ComposeController(AppContext context) {
        this.context = context;
    }

    @FXML
    private void initialize() {
        importanceBox.getItems().setAll(Importance.HIGH, Importance.NORMAL, Importance.LOW);
        importanceBox.setCellFactory(list -> new ImportanceListCell());
        importanceBox.setButtonCell(new ImportanceListCell());
        importanceBox.setValue(Importance.NORMAL);

        fromBox.getItems().setAll(context.accountService().findAll());
        fromBox.setCellFactory(list -> new AccountListCell());
        fromBox.setButtonCell(new AccountListCell());
        refreshAttachments();
    }

    public void open(Account account, EmailMessage initial, Consumer<String> onChange) {
        this.onChange = onChange;
        for (Account a : fromBox.getItems()) {
            if (account != null && a.id().equals(account.id())) {
                fromBox.setValue(a);
            }
        }
        if (fromBox.getValue() == null && !fromBox.getItems().isEmpty()) {
            fromBox.setValue(fromBox.getItems().get(0));
        }
        draftId = initial.id();
        messageIdHeader = initial.messageIdHeader();
        inReplyTo = initial.inReplyTo();
        toField.setText(join(initial.to()));
        ccField.setText(join(initial.cc()));
        bccField.setText(join(initial.bcc()));
        subjectField.setText(initial.subject());
        bodyArea.setText(initial.textBody() == null ? initial.plainText() : initial.textBody());
        importanceBox.setValue(initial.importance());
        attachments.clear();
        attachments.addAll(initial.attachments());
        refreshAttachments();
        // щоб не питати про збереження, якщо нічого не змінено
        savedSnapshot = snapshot();

        if (initial.to().isEmpty()) {
            toField.requestFocus();
        } else {
            bodyArea.requestFocus();
            bodyArea.positionCaret(0);
        }
    }

    public void install(Stage stage) {
        Scene scene = stage.getScene();
        scene.getAccelerators().put(new KeyCodeCombination(KeyCode.ENTER, KeyCombination.SHORTCUT_DOWN), this::onSend);
        scene.getAccelerators().put(new KeyCodeCombination(KeyCode.S, KeyCombination.SHORTCUT_DOWN), this::onSaveDraft);
        stage.setOnCloseRequest(this::onCloseRequest);
    }

    @FXML
    private void onSend() {
        if (busy) {
            return;
        }
        Account account = fromBox.getValue();
        if (account == null) {
            Dialogs.error(window(), "Не вибрано обліковий запис", "Виберіть обліковий запис відправника.");
            return;
        }
        if (lastStatus == SendResult.Status.UNCERTAIN && !Dialogs.confirm(window(), "Надіслати лист ще раз?",
                "Під час попередньої спроби з'єднання розірвалося, і лист міг уже надійти одержувачам. "
                        + "Якщо надіслати його ще раз, одержувачі можуть отримати дві копії.", "Надіслати")) {
            return;
        }
        EmailMessage prepared;
        try {
            prepared = context.sendService().prepare(account, collect());
        } catch (InvalidMessageException | IllegalArgumentException e) {
            Dialogs.error(window(), "Лист не можна надіслати", e.getMessage());
            return;
        }
        messageIdHeader = prepared.messageIdHeader();
        setBusy(true, "Надсилання…");
        Task<SendResult> task = context.sendService().send(account, prepared);
        task.setOnSucceeded(e -> {
            setBusy(false, "");
            SendResult result = task.getValue();
            lastStatus = result.status();
            if (result.isAccepted()) {
                onChange.accept("Лист прийнято сервером");
                savedSnapshot = snapshot();
                stage().close();
                return;
            }
            if (result.stored() != null) {
                draftId = result.stored().id();
                savedSnapshot = snapshot();
            }
            statusLabel.setText("Лист збережено в «Чернетках»");
            onChange.accept("Лист не надіслано, його збережено в «Чернетках»");
            Dialogs.error(window(), header(result.status()), result.describe());
        });
        task.setOnFailed(e -> {
            setBusy(false, "");
            Dialogs.error(window(), "Не вдалося надіслати лист", Dialogs.describe(task.getException()));
        });
    }

    @FXML
    private void onSaveDraft() {
        saveDraft(false);
    }

    private void saveDraft(boolean closeAfter) {
        if (busy) {
            return;
        }
        Account account = fromBox.getValue();
        if (account == null) {
            return;
        }
        MessageBuilder builder;
        try {
            builder = collect();
        } catch (IllegalArgumentException e) {
            Dialogs.error(window(), "Некоректна адреса", e.getMessage());
            return;
        }
        setBusy(true, "Збереження чернетки…");
        Task<EmailMessage> task = context.draftService().saveDraft(account, builder);
        task.setOnSucceeded(e -> {
            setBusy(false, "Чернетку збережено");
            draftId = task.getValue().id();
            savedSnapshot = snapshot();
            onChange.accept("Чернетку збережено");
            if (closeAfter) {
                stage().close();
            }
        });
        task.setOnFailed(e -> {
            setBusy(false, "");
            Dialogs.error(window(), "Не вдалося зберегти чернетку", Dialogs.describe(task.getException()));
        });
    }

    @FXML
    private void onAttach() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Вкласти файли");
        List<File> files = chooser.showOpenMultipleDialog(window());
        if (files == null) {
            return;
        }
        List<Attachment> added = new ArrayList<>();
        try {
            for (File f : files) {
                added.add(Attachment.fromFile(f.toPath()));
            }
        } catch (UncheckedIOException e) {
            Dialogs.error(window(), "Не вдалося додати файл", e.getMessage());
            return;
        }
        long total = totalSize() + added.stream().mapToLong(Attachment::size).sum();
        if (total > MessageBuilder.MAX_ATTACHMENTS_SIZE) {
            Dialogs.error(window(), "Завеликий розмір вкладень", "Загальний розмір вкладень становив би "
                    + Formats.size(total) + ", а більшість поштових сервісів приймає не більше 25 МБ.");
            return;
        }
        attachments.addAll(added);
        refreshAttachments();
    }

    private void onCloseRequest(WindowEvent event) {
        if (busy) {
            event.consume();
            return;
        }
        if (snapshot().equals(savedSnapshot)) {
            return;
        }
        ButtonType save = new ButtonType("Зберегти", ButtonBar.ButtonData.YES);
        ButtonType discard = new ButtonType("Не зберігати", ButtonBar.ButtonData.NO);
        ButtonType cancel = new ButtonType("Скасувати", ButtonBar.ButtonData.CANCEL_CLOSE);
        Alert alert = new Alert(Alert.AlertType.CONFIRMATION, "Незбережені зміни буде втрачено.", save, discard, cancel);
        alert.initOwner(window());
        alert.setTitle("EmailClient");
        alert.setHeaderText("Зберегти лист у «Чернетках»?");
        Optional<ButtonType> answer = alert.showAndWait();
        if (answer.isEmpty() || answer.get() == cancel) {
            event.consume();
        } else if (answer.get() == save) {
            event.consume();
            saveDraft(true);
        }
    }

    private MessageBuilder collect() {
        return new MessageBuilder()
                .id(draftId)
                .messageIdHeader(messageIdHeader)
                .inReplyTo(inReplyTo)
                .to(parse(toField, "Кому"))
                .cc(parse(ccField, "Копія"))
                .bcc(parse(bccField, "Прихована копія"))
                .subject(subjectField.getText() == null ? "" : subjectField.getText().strip())
                .textBody(bodyArea.getText())
                .importance(importanceBox.getValue())
                .attachments(attachments);
    }

    private static List<Address> parse(TextField field, String label) {
        try {
            return Address.parseList(field.getText());
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Поле «" + label + "»: " + e.getMessage());
        }
    }

    private void refreshAttachments() {
        attachmentsPane.getChildren().clear();
        for (Attachment a : attachments) {
            Label name = new Label(a.fileName() + " (" + Formats.size(a.size()) + ")");
            Button remove = new Button("✕");
            remove.getStyleClass().add("chip-remove");
            remove.setOnAction(e -> {
                attachments.remove(a);
                refreshAttachments();
            });
            HBox chip = new HBox(4, name, remove);
            chip.getStyleClass().add("attachment-chip");
            attachmentsPane.getChildren().add(chip);
        }
        boolean has = !attachments.isEmpty();
        attachmentsBox.setVisible(has);
        attachmentsBox.setManaged(has);
        attachmentsInfo.setText(has ? "Загальний розмір вкладень: " + Formats.size(totalSize()) + " з 25 МБ" : "");
    }

    private long totalSize() {
        return attachments.stream().mapToLong(Attachment::size).sum();
    }

    private void setBusy(boolean value, String status) {
        busy = value;
        progressBar.setVisible(value);
        sendButton.setDisable(value);
        saveDraftButton.setDisable(value);
        attachButton.setDisable(value);
        statusLabel.setText(status);
    }

    private String snapshot() {
        return String.join("\u0000", text(toField), text(ccField), text(bccField), text(subjectField),
                bodyArea.getText() == null ? "" : bodyArea.getText(), String.valueOf(importanceBox.getValue()),
                attachments.stream().map(a -> String.valueOf(a.localPath()) + a.fileName()).collect(Collectors.joining("|")));
    }

    private static String text(TextField field) {
        return field.getText() == null ? "" : field.getText().strip();
    }

    private static String join(List<Address> list) {
        return list.stream().map(Address::toString).collect(Collectors.joining(", "));
    }

    private static String header(SendResult.Status status) {
        return switch (status) {
            case REJECTED -> "Сервер відхилив лист";
            case UNCERTAIN -> "Невідомо, чи надіслано лист";
            default -> "Лист не надіслано";
        };
    }

    private Stage stage() {
        return (Stage) bodyArea.getScene().getWindow();
    }

    private javafx.stage.Window window() {
        return bodyArea.getScene().getWindow();
    }

    private static final class AccountListCell extends ListCell<Account> {
        @Override
        protected void updateItem(Account item, boolean empty) {
            super.updateItem(item, empty);
            setText(empty || item == null ? null : item.address().toString());
        }
    }

    private static final class ImportanceListCell extends ListCell<Importance> {
        @Override
        protected void updateItem(Importance item, boolean empty) {
            super.updateItem(item, empty);
            if (empty || item == null) {
                setText(null);
            } else {
                setText(switch (item) {
                    case HIGH -> "Висока";
                    case NORMAL -> "Звичайна";
                    case LOW -> "Низька";
                });
            }
        }
    }
}
