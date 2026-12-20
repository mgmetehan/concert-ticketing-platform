package com.concertticketing.queue.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

@Getter
@Setter
@ConfigurationProperties("app.queue")
public class QueueProperties {

    /** Satış açılışından sonra sıranın çekilişle belirlendiği süre (dev 30 sn, prod 300 sn). */
    private int lotteryWindowSeconds = 30;
    /** queueToken geçerlilik süresi. */
    private int queueTokenMinutes = 240;
    /** served sayacının bellekte tutulma süresi; Redis'e en fazla bu aralıkla gidilir. */
    private long servedCacheMs = 1000;
    private int accessTokenMinutes = 15;
    private int claimWindowSeconds = 180;
    private int activeCap = 200;
    /** Admission controller'ın saniyede en fazla kaç kişiyi çağıracağı. */
    private int admissionStep = 50;
}
