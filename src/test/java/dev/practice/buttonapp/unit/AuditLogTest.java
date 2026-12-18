package dev.practice.buttonapp.unit;

import static org.assertj.core.api.Assertions.assertThatCode;

import dev.practice.buttonapp.service.AuditLog;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

class AuditLogTest {

    private final AuditLog audit = new AuditLog();

    @Test
    void logsImmediatelyOutsideATransaction() {
        assertThatCode(() -> audit.record("freeze", 1, "Actor \"A\"", 2L, "Target\nName", "detail"))
                .doesNotThrowAnyException();
        assertThatCode(() -> audit.record("freeze", 1, null, null, null, null)).doesNotThrowAnyException();
    }

    @Test
    void defersUntilCommitInsideATransaction() {
        TransactionSynchronizationManager.initSynchronization();
        try {
            audit.record("freeze", 1, "A", 2L, "B", null);
            var syncs = TransactionSynchronizationManager.getSynchronizations();
            org.assertj.core.api.Assertions.assertThat(syncs).hasSize(1);
            syncs.forEach(TransactionSynchronization::afterCommit);
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }
}
