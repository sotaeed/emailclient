package ua.kpi.mailclient.service;

import javafx.beans.binding.BooleanBinding;
import javafx.beans.property.IntegerProperty;
import javafx.beans.property.SimpleIntegerProperty;
import javafx.concurrent.Task;
import javafx.concurrent.Worker;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

public class BackgroundExecutor implements AutoCloseable {
    private static final Logger log = LoggerFactory.getLogger(BackgroundExecutor.class);

    private final AtomicInteger threadNumber = new AtomicInteger();
    private final ExecutorService pool = Executors.newFixedThreadPool(4, r -> {
        Thread t = new Thread(r, "mail-worker-" + threadNumber.incrementAndGet());
        t.setDaemon(true);
        return t;
    });
    private final IntegerProperty running = new SimpleIntegerProperty(0);
    private final BooleanBinding busy = running.greaterThan(0);

    public <T> Task<T> submit(Callable<T> work) {
        Task<T> task = new Task<>() {
            @Override
            protected T call() throws Exception {
                return work.call();
            }
        };
        running.set(running.get() + 1);
        task.stateProperty().addListener((obs, old, state) -> {
            if (state == Worker.State.SUCCEEDED || state == Worker.State.FAILED || state == Worker.State.CANCELLED) {
                running.set(running.get() - 1);
            }
            if (state == Worker.State.FAILED) {
                log.warn("Фонова операція завершилась помилкою", task.getException());
            }
        });
        pool.execute(task);
        return task;
    }

    public BooleanBinding busyProperty() {
        return busy;
    }

    @Override
    public void close() {
        pool.shutdownNow();
    }
}
