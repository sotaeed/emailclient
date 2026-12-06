package ua.kpi.mailclient.ui;

import javafx.event.ActionEvent;
import javafx.geometry.Insets;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.Separator;
import javafx.scene.control.Spinner;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.DirectoryChooser;
import javafx.stage.Window;
import ua.kpi.mailclient.domain.Account;
import ua.kpi.mailclient.domain.Address;
import ua.kpi.mailclient.service.SettingsService;

import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

final class SettingsDialog {
    private final SettingsService settings;
    private final TextField directoryField = new TextField();
    private Path directory;
    private final Spinner<Integer> intervalSpinner;
    private final ListView<String> trustedList = new ListView<>();
    private final TextField trustedField = new TextField();
    private final ComboBox<Account> accountBox = new ComboBox<>();
    private final Label errorLabel = new Label();

    private SettingsDialog(SettingsService settings) {
        this.settings = settings;
        this.intervalSpinner = new Spinner<>(SettingsService.MIN_SYNC_MINUTES, SettingsService.MAX_SYNC_MINUTES,
                settings.syncIntervalMinutes());
    }

    static boolean show(Window owner, SettingsService settings, List<Account> accounts, Account selected,
                        Consumer<Account> editAccount) {
        return new SettingsDialog(settings).open(owner, accounts, selected, editAccount);
    }

    private boolean open(Window owner, List<Account> accounts, Account selected, Consumer<Account> editAccount) {
        Dialog<Boolean> dialog = new Dialog<>();
        dialog.initOwner(owner);
        dialog.setTitle("Параметри");
        dialog.setHeaderText(null);
        ButtonType save = new ButtonType("Зберегти", ButtonBar.ButtonData.OK_DONE);
        ButtonType cancel = new ButtonType("Скасувати", ButtonBar.ButtonData.CANCEL_CLOSE);
        dialog.getDialogPane().getButtonTypes().addAll(save, cancel);

        // Вкладення
        directory = settings.attachmentsDirectory().orElse(null);
        directoryField.setEditable(false);
        directoryField.setPromptText("Не вибрано – пропонується остання використана папка");
        directoryField.setText(directory == null ? "" : directory.toString());
        HBox.setHgrow(directoryField, Priority.ALWAYS);
        Button choose = new Button("Вибрати…");
        choose.setOnAction(e -> chooseDirectory());
        Button reset = new Button("Скинути");
        reset.setOnAction(e -> {
            directory = null;
            directoryField.clear();
        });

        // Перевірка пошти
        intervalSpinner.setEditable(true);
        intervalSpinner.setPrefWidth(90);

        // Довірені відправники
        trustedList.getItems().setAll(settings.trustedSenders());
        trustedList.setPrefHeight(120);
        trustedField.setPromptText("адреса@приклад.ua");
        HBox.setHgrow(trustedField, Priority.ALWAYS);
        Button addTrusted = new Button("Додати");
        addTrusted.setOnAction(e -> addTrusted());
        trustedField.setOnAction(e -> addTrusted());
        Button removeTrusted = new Button("Видалити");
        removeTrusted.disableProperty().bind(trustedList.getSelectionModel().selectedItemProperty().isNull());
        removeTrusted.setOnAction(e -> trustedList.getItems().remove(trustedList.getSelectionModel().getSelectedItem()));

        // Облікові записи
        accountBox.getItems().setAll(accounts);
        accountBox.setCellFactory(v -> new AccountCell());
        accountBox.setButtonCell(new AccountCell());
        accountBox.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(accountBox, Priority.ALWAYS);
        accountBox.setValue(selected != null
                ? accounts.stream().filter(a -> a.id().equals(selected.id())).findFirst().orElse(null)
                : (accounts.isEmpty() ? null : accounts.get(0)));
        Button editServers = new Button("Змінити параметри серверів…");
        editServers.disableProperty().bind(accountBox.valueProperty().isNull());
        editServers.setOnAction(e -> editAccount.accept(accountBox.getValue()));

        errorLabel.getStyleClass().add("result-error");
        errorLabel.setWrapText(true);

        Label trustedHint = new Label("Зовнішні зображення в листах цих відправників показуються без натискання "
                + "кнопки «Показати зображення».");
        trustedHint.setWrapText(true);
        trustedHint.getStyleClass().add("hint");

        VBox content = new VBox(8,
                bold("Папка для збереження вкладень"), new HBox(8, directoryField, choose, reset),
                new Separator(),
                bold("Перевірка нової пошти"), new HBox(8, new Label("Кожні"), intervalSpinner, new Label("хв")),
                new Separator(),
                bold("Довірені відправники"), trustedHint, trustedList, new HBox(8, trustedField, addTrusted, removeTrusted),
                new Separator(),
                bold("Параметри серверів облікового запису"), new HBox(8, accountBox, editServers),
                errorLabel);
        content.setPadding(new Insets(10));
        content.setPrefWidth(520);
        dialog.getDialogPane().setContent(content);
        if (owner != null && owner.getScene() != null) {
            dialog.getDialogPane().getStylesheets().addAll(owner.getScene().getStylesheets());
        }

        Button saveButton = (Button) dialog.getDialogPane().lookupButton(save);
        saveButton.addEventFilter(ActionEvent.ACTION, e -> {
            if (!apply()) {
                e.consume();
            }
        });
        dialog.setResultConverter(type -> type == save);
        return dialog.showAndWait().orElse(false);
    }

    private void chooseDirectory() {
        DirectoryChooser chooser = new DirectoryChooser();
        chooser.setTitle("Папка для збереження вкладень");
        if (directory != null) {
            chooser.setInitialDirectory(directory.toFile());
        }
        File chosen = chooser.showDialog(directoryField.getScene().getWindow());
        if (chosen != null) {
            directory = chosen.toPath();
            directoryField.setText(directory.toString());
        }
    }

    private void addTrusted() {
        String email = trustedField.getText().strip().toLowerCase(Locale.ROOT);
        if (!Address.isValidEmail(email)) {
            errorLabel.setText("Некоректна адреса: " + trustedField.getText());
            return;
        }
        if (!trustedList.getItems().contains(email)) {
            trustedList.getItems().add(email);
        }
        trustedField.clear();
        errorLabel.setText("");
    }

    private boolean apply() {
        int minutes;
        try {
            minutes = Integer.parseInt(intervalSpinner.getEditor().getText().strip());
        } catch (NumberFormatException e) {
            errorLabel.setText("Інтервал перевірки пошти має бути цілим числом хвилин");
            return false;
        }
        try {
            settings.setSyncIntervalMinutes(minutes);
            settings.setTrustedSenders(new ArrayList<>(trustedList.getItems()));
            settings.setAttachmentsDirectory(directory);
            return true;
        } catch (IllegalArgumentException e) {
            errorLabel.setText(e.getMessage());
            return false;
        }
    }

    private static Label bold(String text) {
        Label label = new Label(text);
        label.setStyle("-fx-font-weight: bold;");
        return label;
    }

    private static final class AccountCell extends ListCell<Account> {
        @Override
        protected void updateItem(Account item, boolean empty) {
            super.updateItem(item, empty);
            setText(empty || item == null ? null : item.email());
        }
    }
}
