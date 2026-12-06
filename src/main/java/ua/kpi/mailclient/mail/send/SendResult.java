package ua.kpi.mailclient.mail.send;

import ua.kpi.mailclient.domain.EmailMessage;
import ua.kpi.mailclient.mail.MailException;

public record SendResult(Status status, String serverResponse, MailException error, EmailMessage stored) {
    public enum Status {
        ACCEPTED,
        REJECTED,
        FAILED,
        UNCERTAIN
    }

    public static SendResult accepted(String serverResponse) {
        return new SendResult(Status.ACCEPTED, serverResponse, null, null);
    }

    public static SendResult failure(Status status, String serverResponse, MailException error) {
        return new SendResult(status, serverResponse, error, null);
    }

    public SendResult withStored(EmailMessage message) {
        return new SendResult(status, serverResponse, error, message);
    }

    public boolean isAccepted() {
        return status == Status.ACCEPTED;
    }

    public String describe() {
        return switch (status) {
            case ACCEPTED -> "Лист прийнято сервером для доставки.";
            case REJECTED -> "Сервер відхилив лист. " + reason() + " Лист збережено в «Чернетках».";
            case FAILED -> "Лист не надіслано. " + reason() + " Лист збережено в «Чернетках».";
            case UNCERTAIN -> "З'єднання із сервером розірвалося під час надсилання, тому невідомо, чи прийняв "
                    + "сервер лист. Лист збережено в «Чернетках». Перш ніж надсилати його повторно, перевірте "
                    + "папку «Надіслані» або запитайте одержувача.";
        };
    }

    private String reason() {
        return error == null ? "" : error.getMessage();
    }
}
