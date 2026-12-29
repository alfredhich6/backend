package com.aicafe.config;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Serializes read-check-write invariants within this single-process SQLite
 * deployment and holds the lock until the surrounding database transaction
 * has committed or rolled back.
 */
public final class TransactionScopedLock {
    private static final ConcurrentHashMap<String, ReentrantLock> LOCKS = new ConcurrentHashMap<>();

    private TransactionScopedLock() {}

    public static void acquire(String name) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            throw new IllegalStateException("A transaction is required for the SQLite concurrency guard");
        }

        ReentrantLock lock = LOCKS.computeIfAbsent(name, ignored -> new ReentrantLock(true));
        lock.lock();
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                lock.unlock();
            }
        });
    }
}
