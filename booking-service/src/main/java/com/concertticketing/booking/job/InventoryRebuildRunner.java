package com.concertticketing.booking.job;

import com.concertticketing.booking.service.InventoryReconciler;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/** Açılışta redis-inventory'yi PostgreSQL'den yeniden kurar (Redis kaybı veri kaybı değildir). */
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.inventory.rebuild-on-startup", havingValue = "true")
public class InventoryRebuildRunner implements ApplicationRunner {

    private final InventoryReconciler reconciler;

    @Override
    public void run(ApplicationArguments args) {
        reconciler.rebuild();
    }
}
