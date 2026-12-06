package ua.kpi.mailclient.domain;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PendingOperationTest {
    @Test
    void moveSourceSurvivesPayloadFormat() {
        PendingOperation op = PendingOperation.move(5, new PendingOperation.MoveSource(12, "4711"));
        assertEquals(OperationType.MOVE, op.type());
        assertEquals("12:4711", op.payload());
        assertEquals(new PendingOperation.MoveSource(12, "4711"), op.moveSource().orElseThrow());
    }

    @Test
    void invalidOrForeignPayloadHasNoSource() {
        assertTrue(PendingOperation.of(1, OperationType.MOVE, "abc").moveSource().isEmpty());
        assertTrue(PendingOperation.of(1, OperationType.MOVE, "12:").moveSource().isEmpty());
        assertTrue(PendingOperation.of(1, OperationType.MOVE, null).moveSource().isEmpty());
        assertTrue(PendingOperation.of(1, OperationType.MARK_READ, "12:5").moveSource().isEmpty());
    }
}
