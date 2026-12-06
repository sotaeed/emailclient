package ua.kpi.mailclient.ui;

import javafx.scene.image.Image;
import javafx.stage.Stage;

import java.io.InputStream;

public final class AppInfo {
    private static final int[] ICON_SIZES = {16, 32, 48, 64, 128, 256};

    private AppInfo() {
    }

    public static String version() {
        String v = AppInfo.class.getPackage().getImplementationVersion();
        return v == null ? "1.0 (розробка)" : v;
    }

    public static void applyIcon(Stage stage) {
        for (int size : ICON_SIZES) {
            InputStream in = AppInfo.class.getResourceAsStream("/ua/kpi/mailclient/ui/icons/icon-" + size + ".png");
            if (in != null) {
                stage.getIcons().add(new Image(in));
            }
        }
    }
}
