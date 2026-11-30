package com.zodiakk.timetrackservice.common.tx;

import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.function.Supplier;

public final class ReadTransactions {

    private ReadTransactions() {
    }

    public static <T> T execute(PlatformTransactionManager transactionManager, Supplier<T> action) {
        if (transactionManager == null) {
            return action.get();
        }
        TransactionTemplate template = new TransactionTemplate(transactionManager);
        template.setReadOnly(true);
        return template.execute(status -> action.get());
    }
}
