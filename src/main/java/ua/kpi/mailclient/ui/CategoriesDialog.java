package ua.kpi.mailclient.ui;

import javafx.geometry.Insets;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ColorPicker;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.stage.Window;
import ua.kpi.mailclient.domain.Account;
import ua.kpi.mailclient.domain.Category;
import ua.kpi.mailclient.service.CategoryService;

import java.util.List;
import java.util.Locale;

final class CategoriesDialog {
    private final CategoryService service;
    private final ComboBox<Account> accountBox = new ComboBox<>();
    private final ListView<Category> list = new ListView<>();
    private final TextField nameField = new TextField();
    private final ColorPicker colorPicker = new ColorPicker(Color.web("#1a73e8"));
    private final Label errorLabel = new Label();

    private CategoriesDialog(CategoryService service) {
        this.service = service;
    }

    static void show(Window owner, CategoryService service, List<Account> accounts, Account selected) {
        new CategoriesDialog(service).open(owner, accounts, selected);
    }

    private void open(Window owner, List<Account> accounts, Account selected) {
        Dialog<Void> dialog = new Dialog<>();
        dialog.initOwner(owner);
        dialog.setTitle("Категорії");
        dialog.setHeaderText("Категорії допомагають групувати листи. Одному листу можна призначити кілька категорій.\n"
                + "Пошук за категорією: category:Робота, а якщо в назві є пробіл – category:\"Мої справи\".");
        dialog.getDialogPane().getButtonTypes().add(new ButtonType("Закрити", javafx.scene.control.ButtonBar.ButtonData.CANCEL_CLOSE));

        accountBox.getItems().setAll(accounts);
        accountBox.setCellFactory(v -> new AccountCell());
        accountBox.setButtonCell(new AccountCell());
        accountBox.setMaxWidth(Double.MAX_VALUE);
        accountBox.valueProperty().addListener((obs, old, a) -> reload(null));

        list.setCellFactory(v -> new CategoryCell());
        list.setPrefHeight(220);
        list.getSelectionModel().selectedItemProperty().addListener((obs, old, k) -> {
            if (k != null) {
                nameField.setText(k.name());
                colorPicker.setValue(Color.web(k.color()));
            }
        });

        nameField.setPromptText("Назва категорії");
        HBox.setHgrow(nameField, Priority.ALWAYS);
        Button add = new Button("Додати");
        add.setOnAction(e -> save(true));
        Button update = new Button("Зберегти зміни");
        update.setOnAction(e -> save(false));
        update.disableProperty().bind(list.getSelectionModel().selectedItemProperty().isNull());
        Button delete = new Button("Видалити");
        delete.setOnAction(e -> delete());
        delete.disableProperty().bind(list.getSelectionModel().selectedItemProperty().isNull());

        errorLabel.getStyleClass().add("result-error");
        errorLabel.setWrapText(true);

        VBox content = new VBox(8,
                new Label("Обліковий запис"), accountBox,
                list,
                new HBox(8, nameField, colorPicker),
                new HBox(8, add, update, delete),
                errorLabel);
        content.setPadding(new Insets(10));
        content.setPrefWidth(460);
        dialog.getDialogPane().setContent(content);
        if (owner != null && owner.getScene() != null) {
            dialog.getDialogPane().getStylesheets().addAll(owner.getScene().getStylesheets());
        }

        Account initial = selected != null ? accounts.stream().filter(a -> a.id().equals(selected.id())).findFirst().orElse(null) : null;
        accountBox.setValue(initial != null ? initial : (accounts.isEmpty() ? null : accounts.get(0)));
        dialog.showAndWait();
    }

    private void reload(Long selectId) {
        errorLabel.setText("");
        Account account = accountBox.getValue();
        list.getItems().setAll(account == null ? List.of() : service.categories(account));
        if (selectId != null) {
            list.getItems().stream().filter(k -> k.id().equals(selectId)).findFirst()
                    .ifPresent(k -> list.getSelectionModel().select(k));
        }
    }

    private void save(boolean asNew) {
        Account account = accountBox.getValue();
        if (account == null) {
            return;
        }
        Category selected = list.getSelectionModel().getSelectedItem();
        try {
            Category k = new Category(asNew || selected == null ? null : selected.id(), account.id(),
                    nameField.getText(), toHex(colorPicker.getValue()));
            Category saved = service.save(k);
            reload(saved.id());
            if (asNew) {
                nameField.clear();
            }
        } catch (IllegalArgumentException e) {
            errorLabel.setText(e.getMessage());
        }
    }

    private void delete() {
        Category selected = list.getSelectionModel().getSelectedItem();
        if (selected == null) {
            return;
        }
        if (Dialogs.confirm(list.getScene().getWindow(), "Видалити категорію «" + selected.name() + "»?",
                "Категорію буде знято з усіх листів. Самі листи не зміняться.", "Видалити")) {
            service.delete(selected);
            nameField.clear();
            reload(null);
        }
    }

    static String toHex(Color c) {
        return String.format(Locale.ROOT, "#%02X%02X%02X",
                (int) Math.round(c.getRed() * 255), (int) Math.round(c.getGreen() * 255), (int) Math.round(c.getBlue() * 255));
    }

    static Region colorDot(String color) {
        Region dot = new Region();
        dot.setMinSize(12, 12);
        dot.setPrefSize(12, 12);
        dot.setMaxSize(12, 12);
        dot.setStyle("-fx-background-color: " + color + "; -fx-background-radius: 2;");
        return dot;
    }

    private static final class CategoryCell extends ListCell<Category> {
        @Override
        protected void updateItem(Category item, boolean empty) {
            super.updateItem(item, empty);
            if (empty || item == null) {
                setText(null);
                setGraphic(null);
            } else {
                setText(item.name());
                setGraphic(colorDot(item.color()));
            }
        }
    }

    private static final class AccountCell extends ListCell<Account> {
        @Override
        protected void updateItem(Account item, boolean empty) {
            super.updateItem(item, empty);
            setText(empty || item == null ? null : item.email());
        }
    }
}
