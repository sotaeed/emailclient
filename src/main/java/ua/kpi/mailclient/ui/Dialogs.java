package ua.kpi.mailclient.ui;

import javafx.scene.control.Alert;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Label;
import javafx.stage.Window;

import java.util.Optional;

public final class Dialogs {
    private Dialogs() {
    }

    public static void error(Window owner, String header, String message) {
        Alert alert = new Alert(Alert.AlertType.ERROR);
        alert.initOwner(owner);
        alert.setTitle("EmailClient");
        alert.setHeaderText(header);
        setWrappedContent(alert, message);
        alert.showAndWait();
    }

    public static void info(Window owner, String header, String message) {
        Alert alert = new Alert(Alert.AlertType.INFORMATION);
        alert.initOwner(owner);
        alert.setTitle("EmailClient");
        alert.setHeaderText(header);
        setWrappedContent(alert, message);
        alert.showAndWait();
    }

    public static boolean confirm(Window owner, String header, String message, String yesText) {
        ButtonType yes = new ButtonType(yesText, ButtonBar.ButtonData.OK_DONE);
        ButtonType no = new ButtonType("Скасувати", ButtonBar.ButtonData.CANCEL_CLOSE);
        Alert alert = new Alert(Alert.AlertType.CONFIRMATION, "", yes, no);
        alert.initOwner(owner);
        alert.setTitle("EmailClient");
        alert.setHeaderText(header);
        setWrappedContent(alert, message);
        Optional<ButtonType> answer = alert.showAndWait();
        return answer.isPresent() && answer.get() == yes;
    }

    public static String describe(Throwable e) {
        Throwable t = e;
        while (t.getCause() != null && (t.getMessage() == null || t.getMessage().isBlank())) {
            t = t.getCause();
        }
        return t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
    }

    private static void setWrappedContent(Alert alert, String message) {
        Label label = new Label(message);
        label.setWrapText(true);
        label.setMaxWidth(460);
        alert.getDialogPane().setContent(label);
    }
}
