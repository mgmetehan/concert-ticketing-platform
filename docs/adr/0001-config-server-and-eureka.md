# ADR 0001: Config Server ve Eureka

Durum: kabul edildi

## Bağlam

Servisler bağımsız konfigüre edilirse ortam farkları ve servis adresleri kopar; 8 uygulama ve gateway aynı değerlere (Kafka, Redis, token süreleri) ihtiyaç duyar.

## Karar

`config-server` (native backend, `config-repo/`) ve tek node `discovery-server` (Eureka) vardır. Açılış sırası: config-server, discovery-server, sonra diğerleri. İstemciler `spring.config.import=configserver:...` ve `fail-fast=true` ile açılır, config yoksa başlamaz. Modülün yerel `application.yml`'i yalnızca ad, import ve retry taşır; ayarlar `config-repo/` içindedir. Servisler `lb://servis-adı` ve `@FeignClient(name = ...)` ile bulunur, statik adres yazılmaz. Gizli değerler config-repo'ya girmez, `${ENV_ADI}` kullanılır.

## Sonuçlar

Config değişince servis yeniden başlatılır (Spring Cloud Bus yok, Git backend yok, Consul/Kubernetes discovery yok). Eureka tek node: dev'de self-preservation kapalı, lease 5/15 sn. config-server düşerse çalışan servisler etkilenmez, yeniden başlayan servis açılmaz (chaos senaryosu 08). discovery-server düşerse istemci cache'i yönlendirmeye devam eder (senaryo 07). Testlerde config client ve Eureka kapalıdır.
