package ua.kpi.mailclient.ui;

import javafx.util.Callback;
import ua.kpi.mailclient.AppContext;

public final class ControllerFactory implements Callback<Class<?>, Object> {
    private final AppContext context;

    public ControllerFactory(AppContext context) {
        this.context = context;
    }

    @Override
    public Object call(Class<?> type) {
        try {
            try {
                return type.getDeclaredConstructor(AppContext.class).newInstance(context);
            } catch (NoSuchMethodException e) {
                return type.getDeclaredConstructor().newInstance();
            }
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Не вдалося створити контролер " + type.getName(), e);
        }
    }
}
