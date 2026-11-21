package com.zodiakk.timetrackservice.integration.client;

import feign.Request;
import feign.RetryableException;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertThrows;

class IdempotentGetRetryerTest {

    @Test
    void retriesGetOnceAndDoesNotRetryPost() {
        IdempotentGetRetryer retryer = new IdempotentGetRetryer();
        RetryableException getFailure = failure(Request.HttpMethod.GET);

        retryer.continueOrPropagate(getFailure);
        assertThrows(RetryableException.class, () -> retryer.continueOrPropagate(getFailure));

        IdempotentGetRetryer cloned = (IdempotentGetRetryer) retryer.clone();
        assertThrows(RetryableException.class, () -> cloned.continueOrPropagate(failure(Request.HttpMethod.POST)));
    }

    private static RetryableException failure(Request.HttpMethod method) {
        Request request = Request.create(method, "/", Map.of(), null, StandardCharsets.UTF_8, null);
        return new RetryableException(503, "down", method, (Long) null, request);
    }
}
