# ADR 0008: Fail-closed ve fail-soft sınırları

Durum: kabul edildi

## Bağlam

Bağımlılık çökünce "geç" ya da "kapat" kararı önceden verilmeli; yanlış seçim ya kuyruk atlatır ya da gereksiz yere satışı durdurur.

## Karar

`redis-queue` çökerse waiting room ve gateway rate limit **fail-closed** (503, `Retry-After`): sıra güvencesi olmadan kimse hold alanına geçmez. CAPTCHA sağlayıcısı çökerse **fail-soft** (istek geçer): bot riski kabul edilir, satış durmaz. Reddedilen istek (429 ya da 503) hedef servise iletilmez.

## Sonuçlar

Redis kesintisinde kullanıcılar 503 görür ama veri bozulmaz (chaos senaryosu 05). Soğuk JVM'de gateway'in Redis komutları (500 ms) zaman aşımına uğrarsa rate limit fail-closed davranır; bu yüzden satış öncesi ısınma gerekir (ASSUMPTIONS T32). Yanlışlıkla geçirme riski güvenlik açısından daha kötü sayıldığı için fail-open seçilmedi.
