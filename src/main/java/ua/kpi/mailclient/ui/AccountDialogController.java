package ua.kpi.mailclient.ui;

import javafx.concurrent.Task;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.ChoiceBox;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.scene.control.TitledPane;
import javafx.stage.Stage;
import ua.kpi.mailclient.AppContext;
import ua.kpi.mailclient.autoconfig.ConnectionResult;
import ua.kpi.mailclient.autoconfig.ProviderPreset;
import ua.kpi.mailclient.domain.Account;
import ua.kpi.mailclient.domain.Address;
import ua.kpi.mailclient.domain.Protocol;
import ua.kpi.mailclient.domain.ServerSettings;
import ua.kpi.mailclient.service.AccountService;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;

public class AccountDialogController {
    private static final int DEFAULT_IMAP_PORT = 993;
    private static final int DEFAULT_POP3_PORT = 995;
    private static final int DEFAULT_SMTP_PORT = 465;

    private final AppContext context;
    private final AccountService accountService;

    @FXML private TextField nameField;
    @FXML private TextField emailField;
    @FXML private PasswordField passwordField;
    @FXML private Label presetLabel;
    @FXML private TitledPane serversPane;
    @FXML private ChoiceBox<Protocol> protocolChoice;
    @FXML private TextField incomingHostField;
    @FXML private TextField incomingPortField;
    @FXML private TextField smtpHostField;
    @FXML private TextField smtpPortField;
    @FXML private Label resultLabel;
    @FXML private Button testButton;
    @FXML private Button saveButton;
    @FXML private Button cancelButton;

    private ProviderPreset preset;
    private Account result;
    private Account editing;

    public AccountDialogController(AppContext context) {
        this.context = context;
        this.accountService = context.accountService();
    }

    @FXML
    private void initialize() {
        protocolChoice.getItems().setAll(Protocol.IMAP, Protocol.POP3);
        protocolChoice.setValue(Protocol.IMAP);
        incomingPortField.setText(String.valueOf(DEFAULT_IMAP_PORT));
        smtpPortField.setText(String.valueOf(DEFAULT_SMTP_PORT));
        presetLabel.setText("Введіть адресу: для Gmail, ukr.net та i.ua параметри серверів буде заповнено автоматично.");

        // підганяємо висоту вікна під вміст
        serversPane.expandedProperty().addListener((obs, was, now) -> fitWindow());
        presetLabel.textProperty().addListener((obs, was, now) -> fitWindow());
        resultLabel.textProperty().addListener((obs, was, now) -> fitWindow());

        emailField.focusedProperty().addListener((obs, was, focused) -> {
            if (!focused) {
                applyPreset();
            }
        });
        emailField.setOnAction(e -> {
            applyPreset();
            passwordField.requestFocus();
        });
        protocolChoice.valueProperty().addListener((obs, old, protocol) -> onProtocolChanged(protocol));
    }

    public void edit(Account account) {
        editing = account;
        nameField.setText(account.displayName());
        emailField.setText(account.email());
        emailField.setDisable(true);
        protocolChoice.getItems().setAll(account.incoming().protocol());
        protocolChoice.setValue(account.incoming().protocol());
        protocolChoice.setDisable(true);
        fillIncoming(account.incoming());
        smtpHostField.setText(account.outgoing().host());
        smtpPortField.setText(String.valueOf(account.outgoing().port()));
        passwordField.setPromptText("Залиште порожнім, щоб не змінювати");
        presetLabel.setText("Змініть параметри серверів, якщо провайдер їх оновив, або введіть новий пароль. "
                + "Адресу й протокол отримання змінити не можна.");
        serversPane.setExpanded(true);
        saveButton.setText("Зберегти");
    }

    private void fitWindow() {
        javafx.application.Platform.runLater(() -> {
            if (serversPane.getScene() != null && serversPane.getScene().getWindow() instanceof javafx.stage.Stage stage) {
                stage.sizeToScene();
            }
        });
    }

    private char[] passwordFor(char[] typed) {
        return typed.length == 0 && editing != null ? accountService.password(editing) : typed;
    }

    private void applyPreset() {
        String email = emailField.getText().strip();
        Optional<ProviderPreset> found = Address.isValidEmail(email) ? accountService.findPreset(email) : Optional.empty();
        if (found.isPresent()) {
            preset = found.get();
            List<Protocol> supported = preset.incomingProtocols();
            protocolChoice.getItems().setAll(supported);
            protocolChoice.setValue(preset.preferredIncoming().protocol());
            fillIncoming(preset.preferredIncoming());
            smtpHostField.setText(preset.smtp().host());
            smtpPortField.setText(String.valueOf(preset.smtp().port()));
            String text = "Параметри серверів для " + preset.name() + " заповнено автоматично (отримання через "
                    + preset.preferredIncoming().protocol() + ").";
            if (preset.domain().contains("gmail") || preset.domain().contains("googlemail")) {
                text += " Для Gmail потрібен пароль застосунку, а не звичайний пароль облікового запису Google.";
            }
            presetLabel.setText(text);
        } else if (Address.isValidEmail(email)) {
            preset = null;
            protocolChoice.getItems().setAll(Protocol.IMAP, Protocol.POP3);
            presetLabel.setText("Провайдера немає в довіднику: вкажіть параметри серверів вручну.");
            serversPane.setExpanded(true);
        }
    }

    private void onProtocolChanged(Protocol protocol) {
        if (protocol == null) {
            return;
        }
        if (preset != null && preset.incoming(protocol) != null) {
            fillIncoming(preset.incoming(protocol));
        } else {
            String port = incomingPortField.getText().strip();
            if (port.isEmpty() || port.equals(String.valueOf(DEFAULT_IMAP_PORT)) || port.equals(String.valueOf(DEFAULT_POP3_PORT))) {
                incomingPortField.setText(String.valueOf(protocol == Protocol.IMAP ? DEFAULT_IMAP_PORT : DEFAULT_POP3_PORT));
            }
        }
    }

    private void fillIncoming(ServerSettings s) {
        incomingHostField.setText(s.host());
        incomingPortField.setText(String.valueOf(s.port()));
    }

    private Account buildAccount() {
        String email = emailField.getText().strip();
        if (!Address.isValidEmail(email)) {
            showError("Вкажіть коректну адресу електронної пошти.");
            return null;
        }
        if (passwordField.getText().isEmpty() && editing == null) {
            showError("Введіть пароль.");
            return null;
        }
        try {
            ServerSettings incoming = new ServerSettings(protocolChoice.getValue(), incomingHostField.getText(),
                    parsePort(incomingPortField.getText(), "отримання"));
            ServerSettings outgoing = new ServerSettings(Protocol.SMTP, smtpHostField.getText(),
                    parsePort(smtpPortField.getText(), "SMTP"));
            if (editing != null) {
                return new Account(editing.id(), editing.providerId(), editing.email(), nameField.getText(),
                        incoming, outgoing, editing.credentialKey());
            }
            return new Account(null, preset == null ? null : preset.id(), email, nameField.getText(),
                    incoming, outgoing, AccountService.credentialKeyFor(email));
        } catch (IllegalArgumentException e) {
            serversPane.setExpanded(true);
            showError(e.getMessage());
            return null;
        }
    }

    private static int parsePort(String text, String what) {
        try {
            return Integer.parseInt(text.strip());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Некоректний порт сервера " + what + ": " + text);
        }
    }

    @FXML
    private void onTest() {
        Account account = buildAccount();
        if (account == null) {
            return;
        }
        char[] password = passwordField.getText().toCharArray();
        setBusy(true, "Перевірка підключення…");
        Task<ConnectionResult> task = context.executor().submit(() -> {
            char[] effective = passwordFor(password);
            try {
                return accountService.testConnection(account, effective);
            } finally {
                Arrays.fill(password, '\0');
                Arrays.fill(effective, '\0');
            }
        });
        task.setOnSucceeded(e -> {
            setBusy(false, null);
            showResult(task.getValue());
        });
        task.setOnFailed(e -> {
            setBusy(false, null);
            showError(Dialogs.describe(task.getException()));
        });
    }

    private record SaveOutcome(Account saved, ConnectionResult check) {
    }

    @FXML
    private void onSave() {
        Account account = buildAccount();
        if (account == null) {
            return;
        }
        if (editing == null && accountService.exists(account.email())) {
            showError("Обліковий запис " + account.email() + " уже додано.");
            return;
        }
        char[] password = passwordField.getText().toCharArray();
        setBusy(true, "Перевірка підключення та збереження…");
        Task<SaveOutcome> task = context.executor().submit(() -> {
            char[] effective = passwordFor(password);
            try {
                ConnectionResult check = accountService.testConnection(account, effective);
                if (!check.success()) {
                    return new SaveOutcome(null, check);
                }
                Account saved = editing == null
                        ? accountService.addAccount(account, password)
                        : accountService.updateAccount(account, password.length == 0 ? null : password);
                return new SaveOutcome(saved, check);
            } finally {
                Arrays.fill(password, '\0');
                Arrays.fill(effective, '\0');
            }
        });
        task.setOnSucceeded(e -> {
            setBusy(false, null);
            SaveOutcome outcome = task.getValue();
            if (outcome.saved() != null) {
                result = outcome.saved();
                stage().close();
            } else {
                showResult(outcome.check());
            }
        });
        task.setOnFailed(e -> {
            setBusy(false, null);
            showError(Dialogs.describe(task.getException()));
        });
    }

    @FXML
    private void onCancel() {
        stage().close();
    }

    public Optional<Account> result() {
        return Optional.ofNullable(result);
    }

    private void setBusy(boolean busy, String message) {
        testButton.setDisable(busy);
        saveButton.setDisable(busy);
        if (message != null) {
            resultLabel.getStyleClass().removeAll("result-ok", "result-error");
            resultLabel.setText(message);
        }
    }

    private void showResult(ConnectionResult r) {
        resultLabel.getStyleClass().removeAll("result-ok", "result-error");
        resultLabel.getStyleClass().add(r.success() ? "result-ok" : "result-error");
        resultLabel.setText(r.message());
    }

    private void showError(String message) {
        resultLabel.getStyleClass().removeAll("result-ok", "result-error");
        resultLabel.getStyleClass().add("result-error");
        resultLabel.setText(message);
    }

    private Stage stage() {
        return (Stage) cancelButton.getScene().getWindow();
    }
}
