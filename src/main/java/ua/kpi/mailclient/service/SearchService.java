package ua.kpi.mailclient.service;

import javafx.concurrent.Task;
import ua.kpi.mailclient.domain.Account;
import ua.kpi.mailclient.domain.EmailMessage;
import ua.kpi.mailclient.domain.Folder;
import ua.kpi.mailclient.domain.SortOrder;
import ua.kpi.mailclient.domain.search.QueryParser;
import ua.kpi.mailclient.domain.search.SearchExpression;
import ua.kpi.mailclient.storage.MessageRepository;

import java.util.List;
import java.util.function.Predicate;

public class SearchService {
    private final MessageRepository messages;
    private final BackgroundExecutor executor;

    public SearchService(MessageRepository messages, BackgroundExecutor executor) {
        this.messages = messages;
        this.executor = executor;
    }

    public SearchExpression parse(String query) {
        return QueryParser.parse(query);
    }

    public Predicate<EmailMessage> filter(SearchExpression expression) {
        return expression::matches;
    }

    public Task<List<EmailMessage>> searchFolder(Folder folder, SearchExpression expression, SortOrder order) {
        return executor.submit(() -> messages.searchInFolder(folder.id(), expression, order));
    }

    public Task<List<EmailMessage>> searchAccount(Account account, SearchExpression expression, SortOrder order) {
        return executor.submit(() -> messages.searchInAccount(account.id(), expression, order));
    }
}
