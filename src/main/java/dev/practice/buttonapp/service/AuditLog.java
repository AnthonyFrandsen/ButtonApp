package dev.practice.buttonapp.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** Audit trail on the "audit" logger. Never receives passwords or tokens. Written after commit when in a transaction. */
@Component
public class AuditLog {

    private static final Logger log = LoggerFactory.getLogger("audit");

    public void record(String action, long actorId, String actorName, Long targetId, String targetName, String detail) {
        String line = "action=" + action
                + " actorId=" + actorId
                + " actor=\"" + sanitize(actorName) + "\""
                + " targetId=" + targetId
                + " target=\"" + sanitize(targetName) + "\""
                + (detail == null ? "" : " detail=\"" + sanitize(detail) + "\"");
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    log.info(line);
                }
            });
        } else {
            log.info(line);
        }
    }

    private static String sanitize(String s) {
        return s == null ? "" : s.replace("\"", "'").replace("\n", " ").replace("\r", " ");
    }
}
