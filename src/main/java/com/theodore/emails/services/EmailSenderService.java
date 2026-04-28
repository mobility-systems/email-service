package com.theodore.emails.services;

import com.theodore.queue.common.emails.EmailDto;

public interface EmailSenderService {

    /**
     * Sends an email. Implementations must throw:
     * RetryableEmailException for transient failures or
     * NonRetryableEmailException for permanent failures
     *
     * @param email Contains a list of recipients, a body and a subject
     */
    void send(EmailDto email);
}
