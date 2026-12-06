package ua.kpi.mailclient.ui;

import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.HostServices;
import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.collections.transformation.FilteredList;
import javafx.collections.transformation.SortedList;
import javafx.concurrent.Task;
import javafx.css.PseudoClass;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.RadioMenuItem;
import javafx.scene.control.SelectionMode;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.control.TreeCell;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeView;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.Dragboard;
import javafx.scene.input.KeyCode;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.web.WebEngine;
import javafx.scene.web.WebView;
import javafx.stage.FileChooser;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.Window;
import javafx.util.Duration;
import ua.kpi.mailclient.AppContext;
import ua.kpi.mailclient.domain.Account;
import ua.kpi.mailclient.domain.Attachment;
import ua.kpi.mailclient.domain.Category;
import ua.kpi.mailclient.domain.EmailMessage;
import ua.kpi.mailclient.domain.Folder;
import ua.kpi.mailclient.domain.Importance;
import ua.kpi.mailclient.domain.MessageBuilder;
import ua.kpi.mailclient.domain.SortOrder;
import ua.kpi.mailclient.domain.search.QuerySyntaxException;
import ua.kpi.mailclient.domain.search.SearchExpression;
import ua.kpi.mailclient.mail.MailException;
import ua.kpi.mailclient.service.AccountSyncResult;
import ua.kpi.mailclient.service.OpenedMessage;
import ua.kpi.mailclient.service.SyncService;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

public class MainWindowController {
    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(MainWindowController.class);

    private static final PseudoClass UNREAD = PseudoClass.getPseudoClass("unread");
    private static final PseudoClass HAS_UNREAD = PseudoClass.getPseudoClass("has-unread");
    private static final PseudoClass DROP_TARGET = PseudoClass.getPseudoClass("drop-target");
    private static final String DRAG_MARKER = "emailclient/messages";
    private static final DateTimeFormatter STATUS_TIME = DateTimeFormatter.ofPattern("HH:mm");

    private final AppContext context;
    private final SyncService sync;
    private final ObservableList<EmailMessage> messageItems = FXCollections.observableArrayList();
    private final FilteredList<EmailMessage> filteredItems = new FilteredList<>(messageItems);
    private final Map<Long, Integer> unreadCounts = new HashMap<>();

    @FXML private MenuItem removeAccountItem;
    @FXML private Button refreshButton;
    @FXML private Button composeButton;
    @FXML private Button replyButton;
    @FXML private Button replyAllButton;
    @FXML private Button forwardButton;
    @FXML private Button deleteButton;
    @FXML private TextField searchField;

    @FXML private TreeView<Object> folderTree;
    @FXML private TableView<EmailMessage> messageTable;
    @FXML private TableColumn<EmailMessage, Importance> importanceColumn;
    @FXML private TableColumn<EmailMessage, String> attachmentColumn;
    @FXML private TableColumn<EmailMessage, String> fromColumn;
    @FXML private TableColumn<EmailMessage, String> subjectColumn;
    @FXML private TableColumn<EmailMessage, List<Category>> categoryColumn;
    @FXML private TableColumn<EmailMessage, Instant> dateColumn;

    @FXML private Label messageSubject;
    @FXML private Label messageMeta;
    @FXML private FlowPane attachmentsPane;
    @FXML private HBox imagesBar;
    @FXML private Button trustSenderButton;
    @FXML private WebView messageView;

    @FXML private Label statusLabel;
    @FXML private ProgressBar progressBar;

    private HostServices hostServices;
    private Timeline autoSync;
    private Account currentAccount;
    private Folder currentFolder;
    private Long displayedMessageId;
    private EmailMessage openedMessage;
    private final BooleanProperty messageOpen = new SimpleBooleanProperty(false);
    private boolean remoteImagesAllowed;
    private long openStartedNanos;
    private boolean measuringOpen;
    private boolean openedFromLocalBody;
    private String displayedHtml = "";
    private boolean suppressSelection;
    private List<EmailMessage> draggedMessages = List.of();
    private boolean searchResultsShown;
    private boolean suppressTreeSelection;

    public MainWindowController(AppContext context) {
        this.context = context;
        this.sync = context.syncService();
    }

    public void setHostServices(HostServices hostServices) {
        this.hostServices = hostServices;
    }

    @FXML
    private void initialize() {
        folderTree.setRoot(new TreeItem<>("Облікові записи"));
        folderTree.setCellFactory(tree -> new NavigationCell());
        folderTree.getSelectionModel().selectedItemProperty().addListener((obs, old, item) -> onTreeSelection(item));

        setUpMessageTable();
        setUpMessageView();
        clearPreview();

        progressBar.visibleProperty().bind(context.executor().busyProperty());
        removeAccountItem.disableProperty().bind(folderTree.getSelectionModel().selectedItemProperty().isNull());
        refreshButton.disableProperty().bind(Bindings.isEmpty(folderTree.getRoot().getChildren()));
        composeButton.disableProperty().bind(Bindings.isEmpty(folderTree.getRoot().getChildren()));
        replyButton.disableProperty().bind(messageOpen.not());
        replyAllButton.disableProperty().bind(messageOpen.not());
        forwardButton.disableProperty().bind(messageOpen.not());
        deleteButton.disableProperty().bind(messageTable.getSelectionModel().selectedItemProperty().isNull());

        reloadAccounts();
        statusLabel.setText("Готово");

        setUpSearch();
        restartAutoSync();

        if (folderTree.getRoot().getChildren().isEmpty()) {
            Platform.runLater(this::onAddAccount);
        } else {
            selectFirstInbox();
            Platform.runLater(() -> synchronize(false));
        }
    }

    private void setUpMessageTable() {
        SortedList<EmailMessage> sorted = new SortedList<>(filteredItems);
        sorted.comparatorProperty().bind(messageTable.comparatorProperty());
        messageTable.setItems(sorted);
        messageTable.setPlaceholder(new Label("Немає листів"));
        messageTable.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);
        messageTable.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.DELETE) {
                onDelete(e.isShiftDown());
                e.consume();
            }
        });

        importanceColumn.setCellValueFactory(c -> new ReadOnlyObjectWrapper<>(c.getValue().importance()));
        importanceColumn.setCellFactory(col -> new ImportanceCell());
        attachmentColumn.setCellValueFactory(c -> new ReadOnlyStringWrapper(c.getValue().hasAttachments() ? "📎" : ""));
        fromColumn.setCellValueFactory(c -> new ReadOnlyStringWrapper(
                c.getValue().from() == null ? "" : c.getValue().from().display()));
        subjectColumn.setCellValueFactory(c -> new ReadOnlyStringWrapper(subjectOf(c.getValue())));
        categoryColumn.setCellValueFactory(c -> new ReadOnlyObjectWrapper<>(c.getValue().categories()));
        categoryColumn.setCellFactory(col -> new CategoryCell());
        dateColumn.setCellValueFactory(c -> new ReadOnlyObjectWrapper<>(c.getValue().sentAt()));
        dateColumn.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(Instant value, boolean empty) {
                super.updateItem(value, empty);
                setText(empty ? null : Formats.listDate(value));
            }
        });

        messageTable.setRowFactory(table -> {
            TableRow<EmailMessage> row = new TableRow<>() {
                @Override
                protected void updateItem(EmailMessage m, boolean empty) {
                    super.updateItem(m, empty);
                    pseudoClassStateChanged(UNREAD, !empty && m != null && !m.isRead());
                }
            };
            row.setOnMouseClicked(e -> {
                if (e.getClickCount() == 2 && !row.isEmpty() && row.getItem().isDraft()) {
                    openDraft(row.getItem());
                }
            });
            // drag and drop листів на папку
            row.setOnDragDetected(e -> {
                if (row.isEmpty()) {
                    return;
                }
                draggedMessages = new ArrayList<>(messageTable.getSelectionModel().getSelectedItems());
                Dragboard board = row.startDragAndDrop(TransferMode.MOVE);
                ClipboardContent content = new ClipboardContent();
                content.putString(DRAG_MARKER);
                board.setContent(content);
                e.consume();
            });
            row.setOnDragDone(e -> draggedMessages = List.of());
            return row;
        });
        messageTable.getSelectionModel().selectedItemProperty().addListener((obs, old, m) -> {
            if (suppressSelection) {
                return;
            }
            if (m == null) {
                clearPreview();
            } else if (!Objects.equals(m.id(), displayedMessageId)) {
                showMessage(m);
            }
        });

        ContextMenu menu = new ContextMenu(new MenuItem("…"));
        menu.setOnShowing(e -> buildContextMenu(menu));
        messageTable.setContextMenu(menu);
    }

    private void setUpMessageView() {
        WebEngine engine = messageView.getEngine();
        // JS у листах не виконуємо
        engine.setJavaScriptEnabled(false);
        engine.getLoadWorker().stateProperty().addListener((obs, old, state) -> {
            if (state == javafx.concurrent.Worker.State.SUCCEEDED && measuringOpen) {
                measuringOpen = false;
                long ms = (System.nanoTime() - openStartedNanos) / 1_000_000;
                String source = openedFromLocalBody ? "текст із локальної бази" : "текст завантажено із сервера";
                statusLabel.setText("Лист відкрито за " + ms + " мс (" + source + ")");
                log.info("Лист відкрито за {} мс ({})", ms, source);
            }
        });
        engine.locationProperty().addListener((obs, old, url) -> {
            if (url != null && (url.startsWith("http://") || url.startsWith("https://") || url.startsWith("mailto:"))) {
                Platform.runLater(() -> engine.loadContent(displayedHtml));
                if (hostServices != null) {
                    hostServices.showDocument(url);
                }
            }
        });
    }

    private void reloadAccounts() {
        Long folderId = currentFolder == null ? null : currentFolder.id();
        Long accountId = currentAccount == null ? null : currentAccount.id();
        Long messageId = displayedMessageId;

        TreeItem<Object> root = folderTree.getRoot();
        TreeItem<Object> toSelect = null;
        suppressTreeSelection = true;
        try {
            root.getChildren().clear();
            for (Account account : context.accountService().findAll()) {
                TreeItem<Object> accountItem = new TreeItem<>(account);
                accountItem.setExpanded(true);
                if (folderId == null && Objects.equals(account.id(), accountId)) {
                    toSelect = accountItem;
                }
                for (Folder folder : context.folders().findByAccount(account.id())) {
                    TreeItem<Object> folderItem = new TreeItem<>(folder);
                    accountItem.getChildren().add(folderItem);
                    if (Objects.equals(folder.id(), folderId)) {
                        toSelect = folderItem;
                    }
                }
                root.getChildren().add(accountItem);
            }
            if (toSelect != null) {
                folderTree.getSelectionModel().select(toSelect);
            }
        } finally {
            suppressTreeSelection = false;
        }

        currentAccount = toSelect == null ? null : accountOf(toSelect).orElse(null);
        if (toSelect != null && toSelect.getValue() instanceof Folder folder) {
            currentFolder = folder;
            showFolder(folder, messageId);
        } else {
            currentFolder = null;
            if (!(searchResultsShown && currentAccount != null)) {
                setMessages(List.of(), null);
            }
        }
        refreshUnreadCounts();
    }

    private void selectFirstInbox() {
        for (TreeItem<Object> accountItem : folderTree.getRoot().getChildren()) {
            if (!accountItem.getChildren().isEmpty()) {
                folderTree.getSelectionModel().select(accountItem.getChildren().get(0));
                return;
            }
        }
    }

    private void onTreeSelection(TreeItem<Object> item) {
        if (suppressTreeSelection) {
            return;
        }
        currentAccount = item == null ? null : accountOf(item).orElse(null);
        searchResultsShown = false;
        if (item != null && item.getValue() instanceof Folder folder) {
            currentFolder = folder;
            showFolder(folder, null);
        } else {
            currentFolder = null;
            setMessages(List.of(), null);
        }
    }

    private static Optional<Account> accountOf(TreeItem<Object> item) {
        while (item != null) {
            if (item.getValue() instanceof Account account) {
                return Optional.of(account);
            }
            item = item.getParent();
        }
        return Optional.empty();
    }

    private void refreshUnreadCounts() {
        List<Folder> all = new ArrayList<>();
        for (TreeItem<Object> accountItem : folderTree.getRoot().getChildren()) {
            for (TreeItem<Object> folderItem : accountItem.getChildren()) {
                if (folderItem.getValue() instanceof Folder f) {
                    all.add(f);
                }
            }
        }
        Task<Map<Long, Integer>> task = sync.loadUnreadCounts(all);
        task.setOnSucceeded(e -> {
            unreadCounts.clear();
            unreadCounts.putAll(task.getValue());
            folderTree.refresh();
        });
    }

    private void showFolder(Folder folder, Long keepMessageId) {
        Task<List<EmailMessage>> task = sync.loadMessages(folder, SortOrder.DATE_DESC);
        task.setOnSucceeded(e -> {
            if (currentFolder != null && Objects.equals(currentFolder.id(), folder.id())) {
                setMessages(task.getValue(), keepMessageId);
            }
        });
        task.setOnFailed(e -> statusLabel.setText("Не вдалося завантажити листи: " + Dialogs.describe(task.getException())));
    }

    private void setMessages(List<EmailMessage> list, Long keepMessageId) {
        suppressSelection = true;
        EmailMessage keep = null;
        try {
            messageItems.setAll(list);
            if (keepMessageId != null) {
                keep = list.stream().filter(m -> keepMessageId.equals(m.id())).findFirst().orElse(null);
                if (keep != null) {
                    messageTable.getSelectionModel().select(keep);
                }
            }
        } finally {
            suppressSelection = false;
        }
        if (keep == null) {
            messageTable.getSelectionModel().clearSelection();
            clearPreview();
        }
    }

    private void replaceInList(EmailMessage updated) {
        // set() скидає виділення, тому відновлюємо його
        var model = messageTable.getSelectionModel();
        Set<Long> selectedIds = model.getSelectedItems().stream().map(EmailMessage::id).collect(Collectors.toSet());
        Long currentId = model.getSelectedItem() == null ? null : model.getSelectedItem().id();
        suppressSelection = true;
        try {
            for (int i = 0; i < messageItems.size(); i++) {
                if (Objects.equals(messageItems.get(i).id(), updated.id())) {
                    messageItems.set(i, updated);
                    break;
                }
            }
            if (!selectedIds.isEmpty()) {
                model.clearSelection();
                int current = -1;
                for (int i = 0; i < messageTable.getItems().size(); i++) {
                    Long id = messageTable.getItems().get(i).id();
                    if (selectedIds.contains(id)) {
                        model.select(i);
                    }
                    if (Objects.equals(id, currentId)) {
                        current = i;
                    }
                }
                if (current >= 0) {
                    model.select(current);
                    messageTable.getFocusModel().focus(current);
                }
            }
        } finally {
            suppressSelection = false;
        }
    }

    private List<EmailMessage> selectedMessages() {
        return new ArrayList<>(messageTable.getSelectionModel().getSelectedItems());
    }

    private void buildContextMenu(ContextMenu menu) {
        menu.getItems().clear();
        List<EmailMessage> selected = selectedMessages();
        Account account = currentAccount;
        if (selected.isEmpty() || account == null) {
            MenuItem none = new MenuItem("Лист не вибрано");
            none.setDisable(true);
            menu.getItems().add(none);
            return;
        }

        boolean allRead = selected.stream().allMatch(EmailMessage::isRead);
        MenuItem read = new MenuItem(allRead ? "Позначити як непрочитаний" : "Позначити як прочитаний");
        read.setOnAction(e -> setRead(selected, !allRead));

        Menu moveTo = new Menu("Перемістити до…");
        for (Folder f : foldersOf(account)) {
            if ((currentFolder == null || !f.id().equals(currentFolder.id())) && sync.canMoveTo(account, f)) {
                MenuItem item = new MenuItem(f.displayName());
                item.setOnAction(e -> moveMessages(selected, f));
                moveTo.getItems().add(item);
            }
        }
        moveTo.setDisable(moveTo.getItems().isEmpty());

        Menu categories = new Menu("Категорії");
        for (Category k : context.categoryService().categories(account)) {
            CheckMenuItem item = new CheckMenuItem(k.name());
            item.setGraphic(CategoriesDialog.colorDot(k.color()));
            item.setSelected(selected.stream().allMatch(m -> hasCategory(m, k)));
            item.setOnAction(e -> setCategory(selected, k, item.isSelected()));
            categories.getItems().add(item);
        }
        if (!categories.getItems().isEmpty()) {
            categories.getItems().add(new SeparatorMenuItem());
        }
        MenuItem manage = new MenuItem("Керувати категоріями…");
        manage.setOnAction(e -> onManageCategories());
        categories.getItems().add(manage);

        Menu importance = new Menu("Важливість");
        ToggleGroup group = new ToggleGroup();
        for (Importance value : List.of(Importance.HIGH, Importance.NORMAL, Importance.LOW)) {
            RadioMenuItem item = new RadioMenuItem(importanceName(value));
            item.setToggleGroup(group);
            item.setSelected(selected.stream().allMatch(m -> m.importance() == value));
            item.setOnAction(e -> setImportance(selected, value));
            importance.getItems().add(item);
        }

        MenuItem delete = new MenuItem("Видалити (Delete)");
        delete.setOnAction(e -> onDelete(false));
        MenuItem deleteForever = new MenuItem("Видалити остаточно (Shift+Delete)");
        deleteForever.setOnAction(e -> onDelete(true));

        menu.getItems().addAll(read, new SeparatorMenuItem(), moveTo, categories, importance,
                new SeparatorMenuItem(), delete, deleteForever);
    }

    private static boolean hasCategory(EmailMessage m, Category k) {
        return m.categories().stream().anyMatch(c -> c.id().equals(k.id()));
    }

    private static String importanceName(Importance value) {
        return switch (value) {
            case HIGH -> "Висока";
            case NORMAL -> "Звичайна";
            case LOW -> "Низька";
        };
    }

    private List<Folder> foldersOf(Account account) {
        List<Folder> result = new ArrayList<>();
        for (TreeItem<Object> accountItem : folderTree.getRoot().getChildren()) {
            if (accountItem.getValue() instanceof Account a && a.id().equals(account.id())) {
                for (TreeItem<Object> item : accountItem.getChildren()) {
                    if (item.getValue() instanceof Folder f) {
                        result.add(f);
                    }
                }
            }
        }
        return result;
    }

    private void setRead(List<EmailMessage> list, boolean read) {
        if (currentAccount == null) {
            return;
        }
        Task<List<EmailMessage>> task = sync.setReadAll(currentAccount, list, read);
        task.setOnSucceeded(e -> {
            task.getValue().forEach(this::replaceInList);
            refreshUnreadCounts();
        });
        task.setOnFailed(e -> Dialogs.error(window(), "Не вдалося змінити ознаку прочитання",
                Dialogs.describe(task.getException())));
    }

    private void setCategory(List<EmailMessage> list, Category category, boolean assigned) {
        Task<Void> task = context.categoryService().setCategory(list, category, assigned);
        task.setOnSucceeded(e -> reloadCurrentFolder());
        task.setOnFailed(e -> Dialogs.error(window(), "Не вдалося змінити категорію", Dialogs.describe(task.getException())));
    }

    private void setImportance(List<EmailMessage> list, Importance importance) {
        Task<Void> task = context.categoryService().setImportance(list, importance);
        task.setOnSucceeded(e -> reloadCurrentFolder());
        task.setOnFailed(e -> Dialogs.error(window(), "Не вдалося змінити важливість", Dialogs.describe(task.getException())));
    }

    private void reloadCurrentFolder() {
        if (currentFolder != null) {
            showFolder(currentFolder, displayedMessageId);
        }
    }

    @FXML
    private void onManageCategories() {
        List<Account> accounts = new ArrayList<>();
        for (TreeItem<Object> item : folderTree.getRoot().getChildren()) {
            if (item.getValue() instanceof Account a) {
                accounts.add(a);
            }
        }
        if (accounts.isEmpty()) {
            return;
        }
        CategoriesDialog.show(window(), context.categoryService(), accounts, currentAccount);
        reloadCurrentFolder();
    }

    private void moveMessages(List<EmailMessage> list, Folder target) {
        Account account = currentAccount;
        if (account == null || list.isEmpty()) {
            return;
        }
        Task<Integer> task = sync.moveMessages(account, list, target);
        task.setOnSucceeded(e -> {
            int n = task.getValue();
            removeFromList(list);
            refreshUnreadCounts();
            statusLabel.setText("Переміщено " + n + " " + Formats.plural(n, "лист", "листи", "листів")
                    + " до «" + target.displayName() + "»");
            pushChanges(account);
        });
        task.setOnFailed(e -> Dialogs.error(window(), "Не вдалося перемістити листи", Dialogs.describe(task.getException())));
    }

    private void pushChanges(Account account) {
        Task<Integer> task = sync.pushChangesAsync(account);
        task.setOnFailed(e -> {
            if (task.getException() instanceof MailException me && me.isNetworkProblem()) {
                statusLabel.setText(statusLabel.getText() + " · зміни буде передано серверу, коли відновиться з'єднання");
            } else {
                statusLabel.setText(statusLabel.getText() + " · сервер поки не підтвердив зміни, буде нова спроба");
            }
        });
    }

    @FXML
    private void onDeleteButton() {
        onDelete(false);
    }

    private void onDelete(boolean permanent) {
        List<EmailMessage> list = selectedMessages();
        Account account = currentAccount;
        if (list.isEmpty() || account == null) {
            return;
        }
        Optional<Folder> trash = sync.trashFolder(account);
        boolean allInTrash = trash.isPresent() && list.stream().allMatch(m -> trash.get().id().equals(m.folderId()));
        if (!permanent && trash.isPresent() && !allInTrash) {
            moveMessages(list, trash.get());
            return;
        }
        String what = list.size() == 1 ? "лист «" + subjectOf(list.get(0)) + "»"
                : list.size() + " " + Formats.plural(list.size(), "лист", "листи", "листів");
        String note = !permanent && trash.isEmpty()
                ? "В обліковому записі немає папки «Видалені» на сервері, тому листи буде видалено остаточно. " : "";
        if (!Dialogs.confirm(window(), "Видалити остаточно " + what + "?",
                note + "Листи буде видалено з поштового сервера й з комп'ютера. Цю дію не можна скасувати.",
                "Видалити остаточно")) {
            return;
        }
        statusLabel.setText("Видалення…");
        Task<Integer> task = sync.deleteMessages(account, list);
        task.setOnSucceeded(e -> {
            int n = task.getValue();
            removeFromList(list);
            refreshUnreadCounts();
            statusLabel.setText("Видалено " + n + " " + Formats.plural(n, "лист", "листи", "листів"));
        });
        task.setOnFailed(e -> {
            statusLabel.setText("Листи не видалено");
            Throwable ex = task.getException();
            String hint = ex instanceof MailException me && me.isNetworkProblem()
                    ? "\n\nОстаточне видалення виконується лише після підтвердження сервером, тому потребує з'єднання." : "";
            Dialogs.error(window(), "Не вдалося видалити листи", Dialogs.describe(ex) + hint);
        });
    }

    private void removeFromList(List<EmailMessage> list) {
        Set<Long> ids = list.stream().map(EmailMessage::id).collect(Collectors.toSet());
        boolean displayedRemoved = displayedMessageId != null && ids.contains(displayedMessageId);
        suppressSelection = true;
        try {
            messageItems.removeIf(m -> ids.contains(m.id()));
            if (displayedRemoved) {
                messageTable.getSelectionModel().clearSelection();
            }
        } finally {
            suppressSelection = false;
        }
        if (displayedRemoved) {
            clearPreview();
        }
    }

    private void showMessage(EmailMessage m) {
        openStartedNanos = System.nanoTime();
        measuringOpen = false;
        openedFromLocalBody = m.isBodyLoaded();
        displayedMessageId = m.id();
        openedMessage = null;
        messageOpen.set(false);
        remoteImagesAllowed = context.settingsService().isTrusted(m.from());
        messageSubject.setText(subjectOf(m));
        messageMeta.setText(meta(m));
        showAttachments(m);
        showImagesBar(m);
        render(m.isBodyLoaded() ? HtmlContent.of(m, remoteImagesAllowed) : HtmlContent.info("Завантаження тексту листа…"));

        Account account = currentAccount;
        if (account == null) {
            return;
        }
        boolean wasUnread = !m.isRead();
        Task<OpenedMessage> task = sync.openMessage(account, m);
        task.setOnSucceeded(e -> {
            OpenedMessage opened = task.getValue();
            EmailMessage full = opened.message();
            if (!Objects.equals(displayedMessageId, full.id())) {
                return;
            }
            openedMessage = full;
            messageOpen.set(true);
            messageMeta.setText(meta(full));
            showAttachments(full);
            showImagesBar(full);
            measuringOpen = opened.bodyError() == null;
            render(opened.bodyError() == null ? HtmlContent.of(full, remoteImagesAllowed)
                    : HtmlContent.info(bodyUnavailable(opened.bodyError())));
            replaceInList(full);
            if (wasUnread && full.isRead()) {
                refreshUnreadCounts();
            }
        });
        task.setOnFailed(e -> {
            if (Objects.equals(displayedMessageId, m.id())) {
                render(HtmlContent.info("Не вдалося відкрити лист: " + Dialogs.describe(task.getException())));
            }
        });
    }

    private void clearPreview() {
        displayedMessageId = null;
        openedMessage = null;
        messageOpen.set(false);
        messageSubject.setText("Лист не вибрано");
        messageMeta.setText("");
        attachmentsPane.getChildren().clear();
        setShown(attachmentsPane, false);
        setShown(imagesBar, false);
        render("");
    }

    private void showAttachments(EmailMessage m) {
        attachmentsPane.getChildren().clear();
        for (Attachment a : m.attachments()) {
            Label name = new Label(a.fileName() + " (" + Formats.size(a.size()) + ")");
            Button save = new Button("Зберегти");
            save.setOnAction(e -> saveAttachment(m, a));
            HBox chip = new HBox(6, name, save);
            chip.getStyleClass().add("attachment-chip");
            attachmentsPane.getChildren().add(chip);
        }
        setShown(attachmentsPane, m.hasAttachments());
    }

    private void showImagesBar(EmailMessage m) {
        setShown(imagesBar, !remoteImagesAllowed && m.isBodyLoaded() && HtmlContent.hasRemoteContent(m));
        setShown(trustSenderButton, m.from() != null);
    }

    @FXML
    private void onTrustSender() {
        if (openedMessage == null || openedMessage.from() == null) {
            return;
        }
        context.settingsService().trust(openedMessage.from());
        statusLabel.setText("Зовнішні зображення від " + openedMessage.from().email() + " показуватимуться одразу");
        onShowImages();
    }

    private static void setShown(javafx.scene.Node node, boolean shown) {
        node.setVisible(shown);
        node.setManaged(shown);
    }

    @FXML
    private void onShowImages() {
        if (openedMessage == null) {
            return;
        }
        remoteImagesAllowed = true;
        setShown(imagesBar, false);
        render(HtmlContent.of(openedMessage, true));
    }

    private void saveAttachment(EmailMessage m, Attachment a) {
        Account account = currentAccount;
        EmailMessage source = openedMessage != null && Objects.equals(openedMessage.id(), m.id()) ? openedMessage : m;
        Attachment current = source.attachments().stream()
                .filter(x -> Objects.equals(x.id(), a.id())).findFirst().orElse(a);
        if (account == null) {
            return;
        }
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Зберегти вкладення");
        chooser.setInitialFileName(a.fileName());
        context.settingsService().attachmentsDirectory().ifPresent(dir -> chooser.setInitialDirectory(dir.toFile()));
        File file = chooser.showSaveDialog(window());
        if (file == null) {
            return;
        }
        statusLabel.setText("Збереження вкладення «" + a.fileName() + "»…");
        Task<Path> task = context.attachmentService().saveAs(account, source, current, file.toPath());
        task.setOnSucceeded(e -> statusLabel.setText("Вкладення збережено: " + task.getValue()));
        task.setOnFailed(e -> {
            statusLabel.setText("Вкладення не збережено");
            Dialogs.error(window(), "Не вдалося зберегти вкладення", Dialogs.describe(task.getException()));
        });
    }

    private void render(String html) {
        displayedHtml = html;
        messageView.getEngine().loadContent(html);
    }

    private static String subjectOf(EmailMessage m) {
        return m.subject() == null || m.subject().isBlank() ? "(без теми)" : m.subject();
    }

    private static String meta(EmailMessage m) {
        StringBuilder sb = new StringBuilder();
        if (m.from() != null) {
            sb.append("Від: ").append(m.from());
        }
        if (!m.to().isEmpty()) {
            sb.append("\nКому: ").append(Formats.addresses(m.to()));
        }
        if (!m.cc().isEmpty()) {
            sb.append("\nКопія: ").append(Formats.addresses(m.cc()));
        }
        if (m.sentAt() != null) {
            sb.append("\nДата: ").append(Formats.fullDate(m.sentAt()));
        }
        return sb.toString().strip();
    }

    private static String bodyUnavailable(MailException e) {
        if (e.isNetworkProblem()) {
            return "Текст листа ще не завантажено. Він з'явиться, коли відновиться з'єднання із сервером.";
        }
        return "Не вдалося завантажити текст листа. " + e.getMessage();
    }

    @FXML
    private void onCompose() {
        Account account = currentAccount != null ? currentAccount : firstAccount();
        if (account != null) {
            openCompose(account, new MessageBuilder().buildDraft(), "Новий лист");
        }
    }

    @FXML
    private void onReply() {
        reply(false);
    }

    @FXML
    private void onReplyAll() {
        reply(true);
    }

    private void reply(boolean all) {
        if (openedMessage == null || currentAccount == null) {
            return;
        }
        EmailMessage initial = MessageBuilder.replyTo(openedMessage, all, currentAccount.email()).buildDraft();
        openCompose(currentAccount, initial, initial.subject());
    }

    @FXML
    private void onForward() {
        EmailMessage original = openedMessage;
        Account account = currentAccount;
        if (original == null || account == null) {
            return;
        }
        if (!original.hasAttachments()) {
            EmailMessage initial = MessageBuilder.forward(original).buildDraft();
            openCompose(account, initial, initial.subject());
            return;
        }
        statusLabel.setText("Завантаження вкладень для пересилання…");
        Task<EmailMessage> task = context.attachmentService().downloadAllAsync(account, original);
        task.setOnSucceeded(e -> {
            statusLabel.setText("Готово");
            EmailMessage initial = MessageBuilder.forward(task.getValue()).buildDraft();
            openCompose(account, initial, initial.subject());
        });
        task.setOnFailed(e -> {
            statusLabel.setText("Вкладення не завантажено");
            boolean withoutAttachments = Dialogs.confirm(window(), "Не вдалося завантажити вкладення",
                    Dialogs.describe(task.getException()) + "\n\nПереслати лист без вкладень?", "Переслати без вкладень");
            if (withoutAttachments) {
                EmailMessage initial = MessageBuilder.forward(original).attachments(List.of()).buildDraft();
                openCompose(account, initial, initial.subject());
            }
        });
    }

    private void openDraft(EmailMessage draft) {
        Account account = currentAccount;
        if (account == null) {
            return;
        }
        Task<EmailMessage> task = context.draftService().loadDraft(draft);
        task.setOnSucceeded(e -> {
            EmailMessage initial = context.draftService().edit(task.getValue()).buildDraft();
            openCompose(account, initial, subjectOf(initial));
        });
        task.setOnFailed(e -> Dialogs.error(window(), "Не вдалося відкрити чернетку", Dialogs.describe(task.getException())));
    }

    private void openCompose(Account account, EmailMessage initial, String title) {
        try {
            FXMLLoader loader = new FXMLLoader(
                    Objects.requireNonNull(getClass().getResource("/ua/kpi/mailclient/ui/compose.fxml")));
            loader.setControllerFactory(new ControllerFactory(context));
            Parent root = loader.load();
            ComposeController controller = loader.getController();
            Stage stage = new Stage();
            stage.initOwner(window());
            stage.setTitle(title == null || title.isBlank() ? "Новий лист" : title);
            AppInfo.applyIcon(stage);
            Scene scene = new Scene(root);
            scene.getStylesheets().addAll(folderTree.getScene().getStylesheets());
            stage.setScene(scene);
            controller.install(stage);
            controller.open(account, initial, status -> {
                statusLabel.setText(status);
                reloadAccounts();
            });
            stage.show();
        } catch (IOException e) {
            Dialogs.error(window(), "Не вдалося відкрити вікно", Dialogs.describe(e));
        }
    }

    private Account firstAccount() {
        for (TreeItem<Object> item : folderTree.getRoot().getChildren()) {
            if (item.getValue() instanceof Account a) {
                return a;
            }
        }
        return null;
    }

    private static final String SEARCH_HELP = """
            Під час введення список фільтрується миттєво, Enter – пошук у базі даних
            (у вибраній папці або, якщо вибрано обліковий запис, – у всіх його папках).

            слово або "фраза"   – у темі, імені чи адресі відправника
            from:ivan           – відправник
            subject:звіт        – тема
            has:attachment      – є вкладення
            is:unread           – не прочитано
            is:important        – висока важливість
            category:Робота     – категорія
            category:"Мої справи" – назва з пробілом береться в лапки
            умова1 OR умова2    – хоча б одна умова
            -умова              – умова не виконується
            ( … )               – групування
            Esc – скинути пошук""";

    private void setUpSearch() {
        searchField.setTooltip(new Tooltip(SEARCH_HELP));
        searchField.textProperty().addListener((obs, old, text) -> applyFilter(text));
        searchField.setOnAction(e -> runSearch());
        searchField.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ESCAPE) {
                searchField.clear();
                e.consume();
            }
        });
    }

    @FXML
    private void onFocusSearch() {
        searchField.requestFocus();
        searchField.selectAll();
    }

    private void applyFilter(String text) {
        if (text == null || text.isBlank()) {
            filteredItems.setPredicate(null);
            if (searchResultsShown) {
                searchResultsShown = false;
                if (currentFolder != null) {
                    showFolder(currentFolder, displayedMessageId);
                } else {
                    setMessages(List.of(), null);
                }
            }
            statusLabel.setText("Готово");
            return;
        }
        try {
            SearchExpression expression = context.searchService().parse(text);
            filteredItems.setPredicate(context.searchService().filter(expression));
            statusLabel.setText("Показано " + filteredItems.size() + " "
                    + Formats.plural(filteredItems.size(), "лист", "листи", "листів") + " · Enter – пошук у базі даних");
        } catch (QuerySyntaxException e) {
            statusLabel.setText("Помилка в запиті: " + e.getMessage());
        }
    }

    private void runSearch() {
        String text = searchField.getText();
        if (text == null || text.isBlank()) {
            return;
        }
        SearchExpression expression;
        try {
            expression = context.searchService().parse(text);
        } catch (QuerySyntaxException e) {
            Dialogs.error(window(), "Помилка в пошуковому запиті", e.getMessage());
            return;
        }
        Task<List<EmailMessage>> task;
        String where;
        if (currentFolder != null) {
            task = context.searchService().searchFolder(currentFolder, expression, SortOrder.DATE_DESC);
            where = "у папці «" + currentFolder.displayName() + "»";
        } else if (currentAccount != null) {
            task = context.searchService().searchAccount(currentAccount, expression, SortOrder.DATE_DESC);
            where = "в обліковому записі " + currentAccount.email();
        } else {
            statusLabel.setText("Виберіть папку або обліковий запис для пошуку");
            return;
        }
        statusLabel.setText("Пошук…");
        long started = System.nanoTime();
        task.setOnSucceeded(e -> {
            List<EmailMessage> found = task.getValue();
            searchResultsShown = true;
            setMessages(found, null);
            long ms = (System.nanoTime() - started) / 1_000_000;
            statusLabel.setText("Знайдено " + found.size() + " " + Formats.plural(found.size(), "лист", "листи", "листів")
                    + " " + where + " за " + ms + " мс");
        });
        task.setOnFailed(e -> {
            statusLabel.setText("Помилка пошуку");
            Dialogs.error(window(), "Не вдалося виконати пошук", Dialogs.describe(task.getException()));
        });
    }

    @FXML
    private void onSettings() {
        List<Account> accounts = new ArrayList<>();
        for (TreeItem<Object> item : folderTree.getRoot().getChildren()) {
            if (item.getValue() instanceof Account a) {
                accounts.add(a);
            }
        }
        boolean saved = SettingsDialog.show(window(), context.settingsService(), accounts, currentAccount,
                this::openAccountDialog);
        if (saved) {
            restartAutoSync();
            statusLabel.setText("Параметри збережено");
        }
    }

    private void restartAutoSync() {
        if (autoSync != null) {
            autoSync.stop();
        }
        autoSync = new Timeline(new KeyFrame(Duration.minutes(context.settingsService().syncIntervalMinutes()),
                e -> synchronize(false)));
        autoSync.setCycleCount(Animation.INDEFINITE);
        autoSync.play();
    }

    @FXML
    private void onRefresh() {
        synchronize(true);
    }

    private void synchronize(boolean manual) {
        if (folderTree.getRoot().getChildren().isEmpty()) {
            return;
        }
        if (sync.isSyncing()) {
            if (manual) {
                statusLabel.setText("Отримання пошти вже триває…");
            }
            return;
        }
        statusLabel.setText("Отримання пошти…");
        Task<List<AccountSyncResult>> task = sync.syncAll();
        task.setOnSucceeded(e -> onSyncFinished(task.getValue(), manual));
        task.setOnFailed(e -> {
            statusLabel.setText("Помилка отримання пошти");
            if (manual) {
                Dialogs.error(window(), "Не вдалося отримати пошту", Dialogs.describe(task.getException()));
            }
        });
    }

    private void onSyncFinished(List<AccountSyncResult> results, boolean manual) {
        if (results.isEmpty()) {
            return;
        }
        int added = 0;
        int postponed = 0;
        List<String> problems = new ArrayList<>();
        for (AccountSyncResult r : results) {
            added += r.added();
            postponed += r.postponed();
            if (r.error() != null) {
                problems.add(r.account().email() + ": " + r.error().getMessage());
            }
            for (String w : r.warnings()) {
                problems.add(r.account().email() + ", " + w);
            }
        }
        reloadAccounts();

        String time = LocalTime.now().format(STATUS_TIME);
        StringBuilder status = new StringBuilder();
        if (added > 0) {
            status.append("Отримано ").append(added).append(' ')
                    .append(Formats.plural(added, "новий лист", "нові листи", "нових листів"));
        } else {
            status.append("Нових листів немає");
        }
        status.append(" · оновлено о ").append(time);
        if (postponed > 0) {
            status.append(" · ще ").append(postponed).append(' ')
                    .append(Formats.plural(postponed, "лист", "листи", "листів"))
                    .append(" буде завантажено під час наступної перевірки");
        }
        boolean offline = !results.isEmpty() && results.stream()
                .allMatch(r -> r.error() != null && r.error().isNetworkProblem());
        if (offline) {
            status.setLength(0);
            status.append("Немає з'єднання · показано збережені листи · остання спроба о ").append(time);
        } else if (!problems.isEmpty()) {
            status.append(" · ").append(problems.get(0));
            if (manual) {
                Dialogs.error(window(), "Не всі облікові записи вдалося синхронізувати", String.join("\n\n", problems));
            }
        }
        statusLabel.setText(status.toString());
    }

    @FXML
    private void onAddAccount() {
        openAccountDialog(null);
    }

    private void openAccountDialog(Account toEdit) {
        try {
            FXMLLoader loader = new FXMLLoader(
                    Objects.requireNonNull(getClass().getResource("/ua/kpi/mailclient/ui/account-dialog.fxml")));
            loader.setControllerFactory(new ControllerFactory(context));
            Parent root = loader.load();
            AccountDialogController controller = loader.getController();
            if (toEdit != null) {
                controller.edit(toEdit);
            }
            Stage dialog = new Stage();
            dialog.initOwner(window());
            dialog.initModality(Modality.APPLICATION_MODAL);
            dialog.setTitle(toEdit == null ? "Додати обліковий запис" : "Параметри облікового запису " + toEdit.email());
            AppInfo.applyIcon(dialog);
            Scene scene = new Scene(root);
            scene.getStylesheets().addAll(folderTree.getScene().getStylesheets());
            dialog.setScene(scene);
            dialog.setResizable(false);
            dialog.showAndWait();
            controller.result().ifPresent(account -> {
                if (toEdit != null) {
                    currentAccount = account;
                    reloadAccounts();
                    statusLabel.setText("Параметри облікового запису " + account.email() + " збережено");
                    return;
                }
                reloadAccounts();
                if (currentFolder == null) {
                    selectFirstInbox();
                }
                statusLabel.setText("Додано обліковий запис " + account.email());
                synchronize(false);
            });
        } catch (IOException e) {
            Dialogs.error(window(), "Не вдалося відкрити вікно", Dialogs.describe(e));
        }
    }

    @FXML
    private void onRemoveAccount() {
        TreeItem<Object> item = folderTree.getSelectionModel().getSelectedItem();
        Optional<Account> selected = item == null ? Optional.empty() : accountOf(item);
        if (selected.isEmpty()) {
            return;
        }
        Account account = selected.get();
        boolean confirmed = Dialogs.confirm(window(), "Видалити обліковий запис " + account.email() + "?",
                "З комп'ютера буде видалено локальні копії листів, чернетки й вкладення цього облікового запису "
                        + "та збережений пароль. Листи на поштовому сервері залишаться без змін.", "Видалити");
        if (!confirmed) {
            return;
        }
        try {
            context.accountService().removeAccount(account);
            currentAccount = null;
            currentFolder = null;
            reloadAccounts();
            statusLabel.setText("Обліковий запис " + account.email() + " видалено");
        } catch (RuntimeException e) {
            Dialogs.error(window(), "Не вдалося видалити обліковий запис", Dialogs.describe(e));
        }
    }

    @FXML
    private void onAbout() {
        Runtime rt = Runtime.getRuntime();
        String text = "Поштовий клієнт для протоколів IMAP, POP3 і SMTP.\n"
                + "Курсовий проєкт, КПІ ім. Ігоря Сікорського, група ІА-43, Музиченко.\n\n"
                + "Версія: " + AppInfo.version() + "\n"
                + "Java: " + System.getProperty("java.version") + " (" + System.getProperty("java.vendor") + ")\n"
                + "JavaFX: " + System.getProperty("javafx.runtime.version", "?") + "\n"
                + "ОС: " + System.getProperty("os.name") + " " + System.getProperty("os.version")
                + " (" + System.getProperty("os.arch") + ")\n"
                + "Процесорів (логічних): " + rt.availableProcessors() + ", пам'ять JVM: до " + rt.maxMemory() / (1024 * 1024) + " МБ\n\n"
                + "Дані програми: " + ua.kpi.mailclient.AppPaths.home() + "\n"
                + "Журнал: " + ua.kpi.mailclient.AppPaths.logsDir().resolve("emailclient.log");
        Dialogs.info(window(), "EmailClient " + AppInfo.version(), text);
    }

    @FXML
    private void onExit() {
        if (autoSync != null) {
            autoSync.stop();
        }
        Platform.exit();
    }

    private Window window() {
        return folderTree.getScene().getWindow();
    }

    private final class NavigationCell extends TreeCell<Object> {
        NavigationCell() {
            setOnDragOver(e -> {
                if (acceptsDrop()) {
                    e.acceptTransferModes(TransferMode.MOVE);
                }
                e.consume();
            });
            setOnDragEntered(e -> pseudoClassStateChanged(DROP_TARGET, acceptsDrop()));
            setOnDragExited(e -> pseudoClassStateChanged(DROP_TARGET, false));
            setOnDragDropped(e -> {
                boolean accepted = acceptsDrop();
                if (accepted) {
                    moveMessages(draggedMessages, (Folder) getItem());
                }
                e.setDropCompleted(accepted);
                e.consume();
            });
        }

        private boolean acceptsDrop() {
            if (!(getItem() instanceof Folder f) || draggedMessages.isEmpty() || currentAccount == null) {
                return false;
            }
            return (currentFolder == null || !f.id().equals(currentFolder.id())) && sync.canMoveTo(currentAccount, f);
        }

        @Override
        protected void updateItem(Object item, boolean empty) {
            super.updateItem(item, empty);
            getStyleClass().remove("account-item");
            pseudoClassStateChanged(HAS_UNREAD, false);
            if (empty || item == null) {
                setText(null);
            } else if (item instanceof Account account) {
                setText(account.displayName().isEmpty() ? account.email() : account.displayName() + " (" + account.email() + ")");
                getStyleClass().add("account-item");
            } else if (item instanceof Folder folder) {
                int unread = unreadCounts.getOrDefault(folder.id(), 0);
                setText(unread > 0 ? folder.displayName() + " (" + unread + ")" : folder.displayName());
                pseudoClassStateChanged(HAS_UNREAD, unread > 0);
            } else {
                setText(item.toString());
            }
        }
    }

    private static final class CategoryCell extends TableCell<EmailMessage, List<Category>> {
        @Override
        protected void updateItem(List<Category> value, boolean empty) {
            super.updateItem(value, empty);
            setText(null);
            if (empty || value == null || value.isEmpty()) {
                setGraphic(null);
                return;
            }
            HBox tags = new HBox(3);
            for (Category k : value) {
                Label tag = new Label(k.name());
                tag.getStyleClass().add("category-tag");
                tag.setStyle("-fx-background-color: " + k.color() + "; -fx-text-fill: " + textColorFor(k.color()) + ";");
                tags.getChildren().add(tag);
            }
            setGraphic(tags);
        }

        static String textColorFor(String hex) {
            int r = Integer.parseInt(hex.substring(1, 3), 16);
            int g = Integer.parseInt(hex.substring(3, 5), 16);
            int b = Integer.parseInt(hex.substring(5, 7), 16);
            return 0.299 * r + 0.587 * g + 0.114 * b > 150 ? "#000000" : "#ffffff";
        }
    }

    private static final class ImportanceCell extends TableCell<EmailMessage, Importance> {
        @Override
        protected void updateItem(Importance value, boolean empty) {
            super.updateItem(value, empty);
            getStyleClass().removeAll("importance-high", "importance-low");
            if (empty || value == null || value == Importance.NORMAL) {
                setText(null);
            } else if (value == Importance.HIGH) {
                setText("!");
                getStyleClass().add("importance-high");
            } else {
                setText("↓");
                getStyleClass().add("importance-low");
            }
        }
    }
}
