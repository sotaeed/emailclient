package ua.kpi.mailclient.mail.receive;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;

@FunctionalInterface
public interface AttachmentSink {
    Path save(String fileName, InputStream data) throws IOException;
}
