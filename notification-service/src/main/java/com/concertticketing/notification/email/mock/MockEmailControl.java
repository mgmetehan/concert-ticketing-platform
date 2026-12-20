package com.concertticketing.notification.email.mock;

import com.concertticketing.notification.dto.MockEmailConfigRequest;

/** Mock gönderici ayarlarının çalışma anı kontrolü (yalnızca mock modunda vardır). */
public interface MockEmailControl {

    MockEmailSettings settings();

    MockEmailSettings update(MockEmailConfigRequest patch);
}
