package ua.kpi.mailclient;

import javafx.application.Application;
import javafx.application.Platform;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.stage.Stage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import ua.kpi.mailclient.ui.AppInfo;
import ua.kpi.mailclient.ui.ControllerFactory;
import ua.kpi.mailclient.ui.MainWindowController;

import java.util.Objects;

public class MailClientApp extends Application {
    private static final Logger log = LoggerFactory.getLogger(MailClientApp.class);

    private AppContext context;
    private Throwable startupError;

    public static void main(String[] args) {
        launch(args);
    }

    @Override
    public void init() {
        try {
            context = AppContext.create();
            log.info("Застосунок запущено, дані в {}", AppPaths.home());
        } catch (RuntimeException e) {
            log.error("Помилка ініціалізації бази даних", e);
            startupError = e;
        }
    }

    @Override
    public void start(Stage stage) throws Exception {
        if (startupError != null) {
            Alert alert = new Alert(Alert.AlertType.ERROR);
            alert.setTitle("EmailClient");
            alert.setHeaderText("Не вдалося відкрити локальне сховище");
            alert.setContentText(startupError.getMessage());
            alert.showAndWait();
            Platform.exit();
            return;
        }
        FXMLLoader loader = new FXMLLoader(
                Objects.requireNonNull(getClass().getResource("/ua/kpi/mailclient/ui/main-window.fxml")));
        loader.setControllerFactory(new ControllerFactory(context));
        Parent root = loader.load();
        MainWindowController controller = loader.getController();
        controller.setHostServices(getHostServices());
        Scene scene = new Scene(root, 1200, 750);
        scene.getStylesheets().add(
                Objects.requireNonNull(getClass().getResource("/ua/kpi/mailclient/ui/app.css")).toExternalForm());
        stage.setTitle("EmailClient");
        AppInfo.applyIcon(stage);
        stage.setMinWidth(900);
        stage.setMinHeight(550);
        stage.setScene(scene);
        stage.show();
    }

    @Override
    public void stop() {
        if (context != null) {
            context.close();
        }
        log.info("Застосунок завершено");
    }
}
