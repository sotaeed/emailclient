package ua.kpi.mailclient.service;

import javafx.concurrent.Task;
import ua.kpi.mailclient.domain.Account;
import ua.kpi.mailclient.domain.Category;
import ua.kpi.mailclient.domain.EmailMessage;
import ua.kpi.mailclient.domain.Importance;
import ua.kpi.mailclient.storage.CategoryRepository;
import ua.kpi.mailclient.storage.MessageRepository;

import java.util.List;
import java.util.Locale;

public class CategoryService {
    private final CategoryRepository categories;
    private final MessageRepository messages;
    private final BackgroundExecutor executor;

    public CategoryService(CategoryRepository categories, MessageRepository messages, BackgroundExecutor executor) {
        this.categories = categories;
        this.messages = messages;
        this.executor = executor;
    }

    public List<Category> categories(Account account) {
        return categories.findByAccount(account.id());
    }

    public Category save(Category category) {
        if (category.name().contains("\"")) {
            throw new IllegalArgumentException("Назва категорії не може містити лапки \"");
        }
        boolean duplicate = categories.findByAccount(category.accountId()).stream()
                .anyMatch(k -> !k.id().equals(category.id())
                        && k.name().toLowerCase(Locale.ROOT).equals(category.name().toLowerCase(Locale.ROOT)));
        if (duplicate) {
            throw new IllegalArgumentException("Категорія «" + category.name() + "» уже існує");
        }
        return categories.save(category);
    }

    public void delete(Category category) {
        categories.delete(category.id());
    }

    public Task<Void> setCategory(List<EmailMessage> list, Category category, boolean assigned) {
        return executor.submit(() -> {
            assign(list, category, assigned);
            return null;
        });
    }

    public Task<Void> setImportance(List<EmailMessage> list, Importance importance) {
        return executor.submit(() -> {
            changeImportance(list, importance);
            return null;
        });
    }

    public void assign(List<EmailMessage> list, Category category, boolean assigned) {
        for (EmailMessage m : list) {
            if (assigned) {
                categories.assign(m.id(), category.id());
            } else {
                categories.unassign(m.id(), category.id());
            }
        }
    }

    public void changeImportance(List<EmailMessage> list, Importance importance) {
        for (EmailMessage m : list) {
            messages.updateFlags(m.toBuilder().importance(importance).restore());
        }
    }
}
